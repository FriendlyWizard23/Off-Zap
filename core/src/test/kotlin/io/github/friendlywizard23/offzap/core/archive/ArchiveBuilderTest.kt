package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.contacts.ContactBook
import io.github.friendlywizard23.offzap.core.contacts.ContactsCsvImporter
import io.github.friendlywizard23.offzap.core.contacts.NameResolver
import io.github.friendlywizard23.offzap.core.contacts.PhoneMatcher
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MsgstoreReader
import io.github.friendlywizard23.offzap.core.testing.FolderMedia
import io.github.friendlywizard23.offzap.core.testing.JdbcSqlSource
import io.github.friendlywizard23.offzap.core.util.Hex
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArchiveBuilderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: JdbcSqlSource

    @Before
    fun setUp() {
        db = JdbcSqlSource.fromResource("/msgstore/modern.sql")
    }

    @After
    fun tearDown() = db.close()

    private class RecordingSink : ArchiveSink {
        val calls = ArrayList<String>()
        val participants = ArrayList<ArchiveParticipant>()
        val messages = LinkedHashMap<Long, ArchiveMessage>()
        val thumbnails = HashMap<Long, ByteArray>()
        val avatars = HashMap<Long, ByteArray>()
        val chats = LinkedHashMap<Long, ArchiveChat>()

        override fun writeParticipants(participants: List<ArchiveParticipant>) {
            calls += "participants"
            this.participants += participants
        }

        override fun writeMessages(messages: List<ArchiveMessage>, thumbnails: Map<Long, ByteArray>) {
            if (calls.lastOrNull() != "messages") calls += "messages"
            for (m in messages) this.messages[m.id] = m
            this.thumbnails += thumbnails
        }

        override fun writeAvatars(avatars: Map<Long, ByteArray>) {
            calls += "avatars"
            this.avatars += avatars
        }

        override fun writeChats(chats: List<ArchiveChat>) {
            calls += "chats"
            for (c in chats) this.chats[c.id] = c
        }
    }

    private fun names(): NameResolver {
        val matcher = PhoneMatcher("IT")
        val csv = ContactsCsvImporter.parse("Name,Phone\nAlice,+1 555 000 1111\nBruno,333 111 2222\n")
        return NameResolver(ContactBook.build(csv.contacts, matcher), matcher)
    }

    private fun builder(media: MediaArchiver?, sink: ArchiveSink): ArchiveBuilder {
        val reader = MsgstoreReader.open(db, MsgstoreReader.Options(prepareWorkingCopy = true))
        return ArchiveBuilder(reader, names(), media, sink, batchSize = 4)
    }

    @Test
    fun buildsSelfContainedArchive() {
        val folder = FolderMedia(temp.newFolder("WhatsApp"))
        val photo = ByteArray(1234) { (it % 251).toByte() }
        folder.write("Media/WhatsApp Images/IMG-20200913-WA0001.jpg", photo)
        // Same name as the document of message 8, but not the 99999 bytes WhatsApp recorded.
        folder.write("Media/WhatsApp Documents/contract.pdf", "%PDF-1.4\n%")
        val mediaDir = File(temp.root, "archive/media")
        val sink = RecordingSink()
        val progress = ArrayList<BuildProgress>()

        val report = builder(MediaArchiver(folder.index(), folder.opener, mediaDir), sink).build({ progress += it })

        assertEquals(listOf("participants", "messages", "avatars", "chats"), sink.calls)
        assertEquals(listOf<Long>(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 17, 18, 22), sink.messages.keys.toList())
        assertTrue(sink.messages.values.all { it.visible })
        assertEquals(19L, progress.last().rows)
        assertEquals(19L, progress.last().totalRows)

        assertEquals(3, report.chats)
        assertEquals(18L, report.messages)
        assertEquals("the orphan message", 1L, report.skippedMessages)
        assertEquals(0L, report.hiddenEvents)
        assertEquals(5, report.people)
        assertEquals(2, report.namedFromContacts)
        assertEquals(1546300800000L, report.firstMessageAt)
        assertEquals(1700000120000L, report.lastMessageAt)
        with(report.media) {
            assertEquals(3, expected)
            assertEquals(0, verified)
            assertEquals(1, unverified)
            assertEquals(0, mismatched)
            assertEquals(2, missing)
            assertEquals(1, files)
            assertEquals(1234L, bytes)
        }

        // One-to-one chat.
        val image = sink.messages.getValue(3)
        assertEquals("WhatsApp recorded no usable hash", MediaState.UNVERIFIED, image.mediaState)
        val stored = File(mediaDir, image.mediaFile!!)
        assertArrayEquals(photo, stored.readBytes())
        assertTrue(MediaVerifier.verify(mediaDir, listOf(image.mediaFile!!)).intact)
        assertEquals("📷 Beach", image.preview)
        assertFalse("the archived photo replaces WhatsApp's preview", image.hasThumbnail)
        assertTrue(sink.thumbnails.isEmpty())

        with(sink.messages.getValue(4)) {
            assertEquals(MediaState.MISSING, mediaState)
            assertNull(mediaFile)
            assertEquals("🎤 Voice message (0:07)", preview)
        }
        with(sink.messages.getValue(8)) {
            assertEquals("a file of another size is not this document", MediaState.MISSING, mediaState)
            assertEquals("contract.pdf", mediaName)
            assertEquals("Contract\ncontract.pdf", searchText)
        }
        with(sink.messages.getValue(5)) {
            assertEquals(MessageKind.DELETED, kind)
            assertEquals(MediaState.NONE, mediaState)
            assertNull(searchText)
        }
        with(sink.messages.getValue(2)) {
            assertEquals("Alice", quoteSender)
            assertEquals("Hello there", quoteText)
            assertNull("no sender names in one-to-one chats", senderName)
        }
        with(FieldCodec.decodeReactions(sink.messages.getValue(1).reactions).single()) {
            assertEquals("❤️", emoji)
            assertTrue(fromMe)
        }
        assertEquals("see https://example.org\nExample\nAn example page", sink.messages.getValue(6).searchText)
        assertEquals("📞 Video call · 2:05", sink.messages.getValue(7).preview)

        // Group chat: service messages are resolved to text, senders to names.
        assertEquals("Bruno created group \"Trip 2019\"", sink.messages.getValue(10).systemText)
        assertEquals("Bruno added +44 7700 900123 and ~Dora", sink.messages.getValue(11).systemText)
        assertEquals("You changed the group name from \"Trip 2019\" to \"Trip 2020\"", sink.messages.getValue(17).systemText)
        assertEquals("Bruno changed this group's icon", sink.messages.getValue(18).systemText)
        assertNull(sink.messages.getValue(10).searchText)
        assertEquals("+44 7700 900123", sink.messages.getValue(12).senderName)
        assertEquals("~Dora", sink.messages.getValue(13).senderName)
        assertNull(sink.messages.getValue(14).senderName)
        assertEquals("Bruno", sink.messages.getValue(15).senderName)
        with(sink.messages.getValue(14)) {
            assertEquals("Where to?\nRome\nParis", searchText)
            assertEquals(listOf("Rome" to 2, "Paris" to 1), FieldCodec.decodePoll(pollOptions).map { it.name to it.votes })
        }
        assertTrue(FieldCodec.decodeVcards(sink.messages.getValue(15).vcards).single().contains("FN:Zed"))
        with(sink.messages.getValue(16)) {
            assertEquals("📍 Colosseum", preview)
            assertEquals("Colosseum\nPiazza del Colosseo, Rome", searchText)
        }
        assertEquals(
            mapOf(
                "393331112222@s.whatsapp.net" to "Bruno",
                "447700900123@s.whatsapp.net" to "+44 7700 900123",
                "88888888888888@lid" to "~Dora",
            ),
            sink.participants.associate { it.jid to it.name },
        )

        with(sink.chats.getValue(1)) {
            assertEquals("Alice", title)
            assertTrue(titleFromContacts)
            assertTrue(phone!!.startsWith("+1"))
            assertEquals(8, messageCount)
            assertEquals(1, mediaCount)
            assertEquals(8L, lastMessageId)
            assertEquals(1600000420000L, lastMessageAt)
            assertEquals("📄 Contract", lastMessagePreview)
            assertFalse(lastMessageFromMe)
            assertTrue(listed)
        }
        with(sink.chats.getValue(2)) {
            assertEquals(ChatKind.GROUP, kind)
            assertEquals("Trip 2020", title)
            assertTrue(archived)
            assertTrue(hasAvatar)
            assertEquals(1546300800000L, createdAt)
            assertEquals(9, messageCount)
            assertEquals(18L, lastMessageId)
            assertEquals("Bruno changed this group's icon", lastMessagePreview)
            assertNull("service messages have no author prefix", lastMessageSender)
        }
        with(sink.chats.getValue(3)) {
            assertFalse(titleFromContacts)
            assertEquals("unknown numbers are shown formatted", phone, title)
            assertEquals(1, messageCount)
            assertEquals(22L, lastMessageId)
        }
        assertEquals(setOf(2L), sink.avatars.keys)
    }

    @Test
    fun withoutMediaFolderKeepsWhatsAppPreviews() {
        val sink = RecordingSink()
        val report = builder(null, sink).build()

        assertEquals(3, report.media.expected)
        assertEquals(3, report.media.missing)
        assertEquals(0, report.media.files)
        with(sink.messages.getValue(3)) {
            assertEquals(MediaState.MISSING, mediaState)
            assertTrue(hasThumbnail)
        }
        assertEquals(setOf(3L), sink.thumbnails.keys)
        assertEquals("ffd8ffe000104a464946", Hex.encode(sink.thumbnails.getValue(3)))
        assertEquals(0, sink.chats.getValue(1).mediaCount)
    }

    @Test
    fun hidesUnknownEventsAndChatsWithOnlyServiceNotices() {
        db.runScript(
            """
            INSERT INTO jid (_id, user, server, type) VALUES (8, '120363000000000002', 'g.us', 1);
            INSERT INTO chat (_id, jid_row_id, subject, archived, hidden) VALUES (4, 8, 'Never used', 0, 1);
            INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, sort_id) VALUES (40, 4, 0, 'H40', 0, 1700000200000, 7, 40);
            INSERT INTO message_system (message_row_id, action_type) VALUES (40, 18);
            INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, sort_id) VALUES (41, 4, 0, 'H41', 0, 1700000260000, 7, 41);
            INSERT INTO message_system (message_row_id, action_type) VALUES (41, 99999);
            """.trimIndent(),
        )
        val sink = RecordingSink()
        val report = builder(null, sink).build()

        assertTrue(sink.messages.getValue(40).visible)
        assertFalse("an event Off-Zap cannot describe is kept but not shown", sink.messages.getValue(41).visible)
        assertEquals(1L, report.hiddenEvents)
        assertEquals(19L, report.messages)
        with(sink.chats.getValue(4)) {
            assertEquals(1, messageCount)
            assertFalse("WhatsApp hid this chat and it holds no real messages", listed)
        }
        assertEquals(3, report.chats)
    }

    @Test(expected = ImportCancelledException::class)
    fun cancellationStopsTheBuild() {
        builder(null, RecordingSink()).build(cancelled = { true })
    }
}
