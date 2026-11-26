package io.github.friendlywizard23.offzap.core.msgstore

import io.github.friendlywizard23.offzap.core.crypto.FileSignatures
import io.github.friendlywizard23.offzap.core.testing.JdbcSqlSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class LegacyMsgstoreReaderTest {
    private lateinit var db: JdbcSqlSource

    @Before
    fun setUp() {
        db = JdbcSqlSource.fromResource("/msgstore/legacy.sql")
    }

    @After
    fun tearDown() = db.close()

    private fun readAll(reader: MsgstoreReader): Map<Long, WaMessage> {
        val messages = LinkedHashMap<Long, WaMessage>()
        var after = 0L
        while (true) {
            val batch = reader.messageBatch(after, 5) ?: break
            assertTrue(batch.lastId > after)
            assertEquals(0, batch.skipped)
            batch.messages.forEach { messages[it.id] = it }
            after = batch.lastId
        }
        return messages
    }

    @Test
    fun readsChatsIncludingOnesMissingFromChatList() {
        val reader = MsgstoreReader.open(db)
        assertEquals(MsgstoreInfo.Schema.LEGACY, reader.info.schema)
        assertEquals(3, reader.info.chatCount)
        assertEquals("the -1 placeholder row is not a message", 12L, reader.info.messageCount)

        val chats = reader.chats().associateBy { it.id }
        assertEquals(ChatKind.INDIVIDUAL, chats.getValue(1).kind)
        with(chats.getValue(2)) {
            assertEquals(ChatKind.GROUP, kind)
            assertEquals("Old friends", subject)
            assertEquals(1400000000000L, createdTimestamp)
            assertTrue(archived)
        }
        assertEquals("15550007777@s.whatsapp.net", chats.getValue(3).jid?.raw)

        assertEquals(
            setOf("15550005555@s.whatsapp.net", "15550006666@s.whatsapp.net"),
            reader.participants().filter { it.chatId == 2L }.map { it.jid.raw }.toSet(),
        )
        assertEquals(
            setOf("15550004444", "15550005555", "15550006666", "15550007777"),
            reader.phoneJids().mapNotNull { it.phoneDigits }.toSet(),
        )
        assertTrue(reader.groupPhotos().isEmpty())
    }

    @Test
    fun mapsMessages() {
        val reader = MsgstoreReader.open(db)
        val m = readAll(reader)
        assertEquals((2L..13L).toList(), m.keys.toList())

        with(m.getValue(2)) {
            assertEquals(MessageKind.TEXT, kind)
            assertEquals("Old hello", text)
            assertNull(sender)
            assertEquals(1420000000000L, timestamp)
        }
        with(m.getValue(3)) {
            assertTrue(fromMe)
            assertTrue(starred)
            assertTrue(forwarded)
            assertEquals("L2", quote?.keyId)
            assertEquals(MessageKind.TEXT, quote?.kind)
            assertEquals("Old hello", quote?.text)
        }
        with(m.getValue(4)) {
            assertEquals(MessageKind.IMAGE, kind)
            assertEquals("Sunset", text)
            assertEquals(2048L, media?.fileSize)
            assertEquals("aGFzaA==", media?.fileHash)
            assertNull(media?.filePath)
        }
        val preview = reader.thumbnail(4)
        assertNotNull("falls back to raw_data when message_thumbnails has no row", preview)
        assertTrue(FileSignatures.isImage(preview!!))
        assertNull(reader.thumbnail(2))

        with(m.getValue(5)) {
            assertEquals(MessageKind.VOICE, kind)
            assertEquals(12, media?.durationSeconds)
        }
        with(m.getValue(6)) {
            assertEquals(MessageKind.CALL, kind)
            assertEquals(true, call?.video)
        }
        with(m.getValue(7)) {
            assertEquals(MessageKind.DELETED, kind)
            assertNull(text)
        }
        with(m.getValue(8)) {
            assertEquals(MessageKind.SYSTEM, kind)
            assertNull(text)
            assertEquals(SystemEventFormatter.GROUP_CREATED, system?.action)
            assertEquals("15550005555@s.whatsapp.net", system?.actor?.raw)
            assertEquals("Old friends", system?.text)
        }
        assertEquals("15550006666@s.whatsapp.net", m.getValue(9).sender?.raw)
        with(m.getValue(10)) {
            assertEquals(MessageKind.CONTACT, kind)
            assertEquals("Old Zed", text)
            assertTrue(vcards.single().contains("FN:Old Zed"))
        }
        with(m.getValue(11)) {
            assertEquals(MessageKind.LOCATION, kind)
            assertEquals(45.4642, location?.latitude ?: 0.0, 1e-9)
            assertNull(sender)
        }
        with(m.getValue(12)) {
            assertEquals(MessageKind.DOCUMENT, kind)
            assertEquals("notes.txt", media?.mediaName)
            assertNull(text)
        }
        assertEquals(3L, m.getValue(13).chatId)
    }

    @Test
    fun prefersLegacyTablesWhenTheModernOnesAreEmpty() {
        db.execute("CREATE TABLE message (_id INTEGER PRIMARY KEY, chat_row_id INTEGER)")
        db.execute("CREATE TABLE chat (_id INTEGER PRIMARY KEY)")
        db.execute("CREATE TABLE jid (_id INTEGER PRIMARY KEY, user TEXT, server TEXT)")
        assertEquals(MsgstoreInfo.Schema.LEGACY, MsgstoreReader.open(db).info.schema)
    }

    @Test
    fun rejectsDatabasesWithoutMessages() {
        JdbcSqlSource.inMemory().use { other ->
            other.execute("CREATE TABLE wa_contacts (_id INTEGER PRIMARY KEY, jid TEXT)")
            try {
                MsgstoreReader.open(other)
                fail("wa.db must be rejected")
            } catch (e: UnsupportedDatabaseException) {
                assertTrue(e.message.orEmpty().contains("wa.db"))
            }
        }
        JdbcSqlSource.inMemory().use { empty ->
            try {
                MsgstoreReader.open(empty)
                fail("an empty database must be rejected")
            } catch (e: UnsupportedDatabaseException) {
                assertFalse(e.message.orEmpty().contains("wa.db"))
            }
        }
    }
}
