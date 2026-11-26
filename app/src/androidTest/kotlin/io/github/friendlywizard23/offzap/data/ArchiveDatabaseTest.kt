package io.github.friendlywizard23.offzap.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.friendlywizard23.offzap.core.archive.MediaState
import io.github.friendlywizard23.offzap.core.archive.SearchQuery
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.data.db.ArchiveDatabase
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.data.sql.SqlCipher
import io.github.friendlywizard23.offzap.data.sql.quickCheck
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The archive database on a real device: SQLCipher, Room, FTS4 and [DatabaseGuard]. */
@RunWith(AndroidJUnit4::class)
class ArchiveDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var files: ArchiveFiles

    @Before
    fun setUp() {
        SqlCipher.ensureLoaded()
        files = ArchiveFiles("test", File(context.cacheDir, "archive-test-${System.nanoTime()}"))
        assertTrue(files.databaseDirectory.mkdirs())
    }

    @After
    fun tearDown() {
        DatabaseGuard.deleteTree(files.directory)
    }

    @Test
    fun archiveIsEncryptedAndSearchableAfterReopening() {
        val passphrase = passphrase(0x11)
        createArchive(passphrase)

        val header = ByteArray(16)
        files.database.inputStream().use { assertEquals(16, it.read(header)) }
        assertFalse(String(header, Charsets.US_ASCII).startsWith("SQLite format 3"))

        val database = DatabaseGuard.open(files) { path -> ArchiveDatabase.build(context, path, passphrase) }
        try {
            val dao = database.dao()
            runBlocking {
                assertEquals(listOf("Alice"), dao.chats().map { it.title })
                // unicode61 ignores accents: "zurich" finds "Zürich".
                val query = SearchQuery.parse("zurich") as SearchQuery.FullText
                assertEquals(listOf(2L), dao.searchFullText(query.match, null, 10).map { it.id })
            }
        } finally {
            database.close()
        }
        assertTrue(DatabaseGuard.isIntact(files))
    }

    @Test
    fun wrongKeyNeverDeletesTheArchive() {
        createArchive(passphrase(0x22))
        val before = files.database.readBytes()

        assertThrows(ArchiveUnavailableException::class.java) {
            DatabaseGuard.open(files) { path -> ArchiveDatabase.build(context, path, passphrase(0x33)) }
        }

        assertArrayEquals(before, files.database.readBytes())
        assertTrue(DatabaseGuard.isIntact(files))
        DatabaseGuard.open(files) { path -> ArchiveDatabase.build(context, path, passphrase(0x22)) }.close()
    }

    private fun passphrase(fill: Int) = SqlCipher.rawKeyPassphrase(ByteArray(SqlCipher.KEY_BYTES) { fill.toByte() })

    /** Builds a small archive the way ArchiveImporter does. */
    private fun createArchive(passphrase: ByteArray) {
        val database = ArchiveDatabase.build(context, files.database, passphrase)
        try {
            database.writer().insertChats(listOf(chat()))
            database.writer().insertBatch(listOf(message(1, "Hello"), message(2, "See you in Zürich!")), emptyList())
            val db = database.openHelper.writableDatabase
            db.execSQL("INSERT INTO messages_fts(messages_fts) VALUES('optimize')")
            assertEquals(emptyList<String>(), db.quickCheck())
        } finally {
            database.close()
        }
        DatabaseGuard.createLink(files)
        DatabaseGuard.lock(files.databaseDirectory)
    }

    private fun chat() = ChatEntity(
        id = 1,
        jid = "15551234567@s.whatsapp.net",
        kind = ChatKind.INDIVIDUAL.name,
        title = "Alice",
        titleFromContacts = true,
        phone = "+1 555-123-4567",
        archived = false,
        createdAt = null,
        messageCount = 2,
        mediaCount = 0,
        lastMessageId = 2,
        lastMessageAt = 2_000,
        lastMessagePreview = "See you in Zürich!",
        lastMessageFromMe = true,
        lastMessageSender = null,
        hasAvatar = false,
        listed = true,
    )

    private fun message(id: Long, text: String) = MessageEntity(
        id = id,
        chatId = 1,
        sortKey = id,
        keyId = "KEY$id",
        fromMe = id == 2L,
        senderJid = null,
        senderName = null,
        timestamp = id * 1_000,
        kind = MessageKind.TEXT.name,
        rawType = 0,
        status = null,
        text = text,
        starred = false,
        forwarded = false,
        edited = false,
        viewOnce = false,
        deletedByAdmin = false,
        mediaState = MediaState.NONE.name,
        mediaFile = null,
        mediaMime = null,
        mediaSize = null,
        mediaName = null,
        mediaDuration = null,
        mediaWidth = null,
        mediaHeight = null,
        mediaPages = null,
        mediaOriginalPath = null,
        hasThumbnail = false,
        quoteKeyId = null,
        quoteFromMe = false,
        quoteSender = null,
        quoteKind = null,
        quoteText = null,
        latitude = null,
        longitude = null,
        placeName = null,
        placeAddress = null,
        linkTitle = null,
        linkDescription = null,
        linkUrl = null,
        callVideo = false,
        callDuration = null,
        systemText = null,
        vcards = null,
        pollOptions = null,
        reactions = null,
        preview = text,
        searchText = text,
        visible = true,
    )
}
