package io.github.friendlywizard23.offzap.core.msgstore

import io.github.friendlywizard23.offzap.core.contacts.ContactBook
import io.github.friendlywizard23.offzap.core.contacts.ContactsCsvImporter
import io.github.friendlywizard23.offzap.core.contacts.NameResolver
import io.github.friendlywizard23.offzap.core.contacts.PhoneMatcher
import io.github.friendlywizard23.offzap.core.crypto.FileSignatures
import io.github.friendlywizard23.offzap.core.testing.JdbcSqlSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ModernMsgstoreReaderTest {
    private lateinit var db: JdbcSqlSource

    @Before
    fun setUp() {
        db = JdbcSqlSource.fromResource("/msgstore/modern.sql")
    }

    @After
    fun tearDown() = db.close()

    private fun readAll(reader: MsgstoreReader, batchSize: Int): Pair<Map<Long, WaMessage>, Int> {
        val messages = LinkedHashMap<Long, WaMessage>()
        var skipped = 0
        var after = 0L
        while (true) {
            val batch = reader.messageBatch(after, batchSize) ?: break
            assertTrue("batches must advance", batch.lastId > after)
            batch.messages.forEach { messages[it.id] = it }
            skipped += batch.skipped
            after = batch.lastId
        }
        return messages to skipped
    }

    private fun workingCopyReader() =
        MsgstoreReader.open(db, MsgstoreReader.Options(includeCleared = false, prepareWorkingCopy = true))

    @Test
    fun detectsModernSchemaAndHidesClearedMessages() {
        val reader = workingCopyReader()
        assertEquals(MsgstoreInfo.Schema.MODERN, reader.info.schema)
        assertEquals(3, reader.info.chatCount)
        assertEquals(2L, reader.info.hiddenMessageCount)
        assertEquals(19L, reader.info.messageCount)

        val (messages, skipped) = readAll(reader, batchSize = 4)
        assertEquals(listOf<Long>(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 17, 18, 22), messages.keys.toList())
        assertEquals("the orphan message is skipped", 1, skipped)
    }

    @Test
    fun includeClearedKeepsEveryStoredMessage() {
        val reader = MsgstoreReader.open(db, MsgstoreReader.Options(includeCleared = true, prepareWorkingCopy = true))
        assertEquals(0L, reader.info.hiddenMessageCount)
        val (messages, _) = readAll(reader, batchSize = 100)
        assertTrue(messages.containsKey(20L) && messages.containsKey(21L))
    }

    @Test
    fun readsChatsAndParticipants() {
        val reader = workingCopyReader()
        val chats = reader.chats().associateBy { it.id }
        assertEquals(ChatKind.INDIVIDUAL, chats.getValue(1).kind)
        assertEquals("15550001111@s.whatsapp.net", chats.getValue(1).jid?.raw)
        val group = chats.getValue(2)
        assertEquals(ChatKind.GROUP, group.kind)
        assertEquals("Trip 2020", group.subject)
        assertEquals(1546300800000L, group.createdTimestamp)
        assertTrue(group.archived)

        val members = reader.participants().filter { it.chatId == 2L }
        assertEquals(
            setOf("393331112222@s.whatsapp.net", "447700900123@s.whatsapp.net", "88888888888888@lid"),
            members.map { it.jid.raw }.toSet(),
        )
        assertEquals("Dora", members.single { it.jid.isLid }.lidName)
        assertEquals(
            setOf("15550001111", "393331112222", "447700900123", "15550003333"),
            reader.phoneJids().mapNotNull { it.phoneDigits }.toSet(),
        )
    }

    @Test
    fun mapsOneToOneMessages() {
        val reader = workingCopyReader()
        val m = readAll(reader, 50).first

        with(m.getValue(1)) {
            assertEquals(MessageKind.TEXT, kind)
            assertEquals("Hello there", text)
            assertFalse(fromMe)
            assertNull("1:1 messages carry no sender", sender)
            assertEquals(1600000000000L, timestamp)
            assertEquals("only my latest reaction remains", listOf("❤️"), reactions.map { it.emoji })
            assertTrue(reactions.single().fromMe)
        }
        with(m.getValue(2)) {
            assertTrue(fromMe)
            assertTrue(starred)
            assertEquals(13, status)
            val q = assertNotNullAndGet(quote)
            assertEquals("A1", q.keyId)
            assertFalse(q.fromMe)
            assertEquals("15550001111@s.whatsapp.net", q.sender?.raw)
            assertEquals(MessageKind.TEXT, q.kind)
            assertEquals("Hello there", q.text)
        }
        with(m.getValue(3)) {
            assertEquals(MessageKind.IMAGE, kind)
            assertEquals("caption comes from message_media", "Beach", text)
            val file = assertNotNullAndGet(media)
            assertEquals("Media/WhatsApp Images/IMG-20200913-WA0001.jpg", file.filePath)
            assertEquals(1234L, file.fileSize)
            assertEquals("q1w2e3=", file.fileHash)
            assertEquals(800, file.width)
            assertTrue("a removed reaction is not shown", reactions.isEmpty())
        }
        assertTrue(FileSignatures.isImage(assertNotNullAndGet(reader.thumbnail(3))))
        assertNull(reader.thumbnail(1))

        with(m.getValue(4)) {
            assertEquals(MessageKind.VOICE, kind)
            assertEquals(7, media?.durationSeconds)
        }
        with(m.getValue(5)) {
            assertEquals(MessageKind.DELETED, kind)
            assertNull(text)
            assertNull(media)
        }
        with(m.getValue(6)) {
            assertEquals(MessageKind.TEXT, kind)
            assertEquals("Example", link?.title)
            assertEquals("https://example.org", link?.url)
            assertTrue(forwarded)
            assertTrue(edited)
        }
        with(m.getValue(7)) {
            assertEquals(MessageKind.CALL, kind)
            val log = assertNotNullAndGet(call)
            assertTrue(log.video)
            assertEquals(125, log.durationSeconds)
            assertTrue(log.fromMe)
        }
        with(m.getValue(8)) {
            assertEquals(MessageKind.DOCUMENT, kind)
            assertEquals("falls back to the received time", 1600000420000L, timestamp)
            assertEquals("contract.pdf", media?.mediaName)
            assertEquals(3, media?.pageCount)
            assertEquals("Contract", text)
        }
    }

    @Test
    fun mapsGroupMessagesAndLidSenders() {
        val reader = workingCopyReader()
        val m = readAll(reader, 50).first

        with(m.getValue(10)) {
            assertEquals(MessageKind.SYSTEM, kind)
            assertEquals(SystemEventFormatter.GROUP_CREATED, system?.action)
            assertEquals("393331112222@s.whatsapp.net", system?.actor?.raw)
            assertEquals("Trip 2019", system?.text)
        }
        with(assertNotNullAndGet(m.getValue(11).system)) {
            assertEquals(SystemEventFormatter.ADDED, action)
            assertEquals(listOf("447700900123@s.whatsapp.net", "88888888888888@lid"), participants.map { it.raw })
            assertEquals(listOf(null, "Dora"), participantLidNames)
        }
        assertEquals("a mapped LID resolves to the phone number", "447700900123@s.whatsapp.net", m.getValue(12).sender?.raw)
        with(m.getValue(13)) {
            assertEquals("88888888888888@lid", sender?.raw)
            assertEquals("Dora", senderLidName)
        }
        with(m.getValue(14)) {
            assertEquals(MessageKind.POLL, kind)
            assertEquals("Where to?", text)
            assertEquals(listOf("Rome" to 2, "Paris" to 1), pollOptions.map { it.name to it.votes })
        }
        with(m.getValue(15)) {
            assertEquals(MessageKind.CONTACT, kind)
            assertTrue(vcards.single().contains("FN:Zed"))
        }
        with(m.getValue(16)) {
            assertEquals(MessageKind.LOCATION, kind)
            assertEquals(41.8902, location?.latitude ?: 0.0, 1e-9)
            assertEquals("Colosseum", location?.name)
        }
        with(assertNotNullAndGet(m.getValue(17).system)) {
            assertEquals(SystemEventFormatter.SUBJECT_CHANGED, action)
            assertTrue(actorIsMe)
            assertEquals("Trip 2019", oldValue)
        }
        val photo = reader.groupPhotos()[2L]
        assertTrue(photo != null && FileSignatures.isImage(photo))
    }

    @Test
    fun formatsEventsWithContactNames() {
        val reader = workingCopyReader()
        val m = readAll(reader, 50).first
        val matcher = PhoneMatcher("IT")
        val book = ContactBook.build(ContactsCsvImporter.parse("Name,Phone\nBruno,333 111 2222\n").contacts, matcher)
        val names = NameResolver(book, matcher)

        assertEquals(
            "Bruno added +44 7700 900123 and ~Dora",
            SystemEventFormatter.format(assertNotNullAndGet(m.getValue(11).system), names),
        )
        assertEquals(
            "You changed the group name from \"Trip 2019\" to \"Trip 2020\"",
            SystemEventFormatter.format(assertNotNullAndGet(m.getValue(17).system), names),
        )
        assertEquals(
            "Bruno created group \"Trip 2019\"",
            SystemEventFormatter.format(assertNotNullAndGet(m.getValue(10).system), names),
        )
    }

    @Test
    fun readerWithoutWorkingCopyNeverWrites() {
        val reader = MsgstoreReader.open(db)
        assertEquals(0L, reader.info.hiddenMessageCount)
        var helperTables = 0
        db.query("SELECT name AS name FROM sqlite_master WHERE name LIKE 'offzap_%'") { helperTables++ }
        assertEquals(0, helperTables)
    }

    private fun <T : Any> assertNotNullAndGet(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
