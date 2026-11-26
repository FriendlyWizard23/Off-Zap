package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.msgstore.WaMedia
import io.github.friendlywizard23.offzap.core.testing.FolderMedia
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
import java.io.FileInputStream
import java.io.IOException

class MediaArchiverTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var folder: FolderMedia
    private lateinit var archiveDir: File

    @Before
    fun setUp() {
        folder = FolderMedia(temp.newFolder("WhatsApp"))
        archiveDir = File(temp.root, "archive/media")
    }

    private fun media(path: String?, size: Long?, hash: String?, name: String? = null) =
        WaMedia(path, size, "image/jpeg", name, hash, null, null, null, null)

    private fun archiver(opener: MediaOpener = folder.opener) = MediaArchiver(folder.index(), opener, archiveDir)

    @Test
    fun verifiesByHashAndStoresIdenticalFilesOnce() {
        folder.write("Media/WhatsApp Images/IMG-1.jpg", "hello")
        val archiver = archiver()

        val first = archiver.archive(media("Media/WhatsApp Images/IMG-1.jpg", 5, HELLO_B64))
        assertEquals(MediaState.VERIFIED, first.state)
        assertEquals("2c/$HELLO_HEX.jpg", first.path)
        assertEquals("hello", File(archiveDir, first.path!!).readText())

        val forwarded = archiver.archive(media("Media/WhatsApp Images/Sent/IMG-9.jpg", 5, HELLO_B64))
        assertEquals(MediaState.VERIFIED, forwarded.state)
        assertEquals(first.path, forwarded.path)
        assertEquals(1, archiver.storedFiles)
        assertEquals(5L, archiver.bytes)
    }

    @Test
    fun findsRenamedFileByContent() {
        folder.write("Restored/renamed.jpg", "hello")
        folder.write("Restored/other.jpg", "olleh")
        val result = archiver().archive(media("Media/WhatsApp Images/IMG-2.jpg", 5, HELLO_B64))
        assertEquals(MediaState.VERIFIED, result.state)
        assertEquals("2c/$HELLO_HEX.jpg", result.path)
    }

    @Test
    fun keepsSameNameAndSizeFileWithDifferentContentAsMismatched() {
        folder.write("Media/WhatsApp Images/IMG-3.jpg", "HELLO")
        val result = archiver().archive(media("Media/WhatsApp Images/IMG-3.jpg", 5, HELLO_B64))
        assertEquals(MediaState.MISMATCHED, result.state)
        assertEquals("37/$UPPER_HELLO_HEX.jpg", result.path)
        assertEquals("HELLO", File(archiveDir, result.path!!).readText())
    }

    @Test
    fun rejectsFileWithWrongSizeAndContent() {
        folder.write("Media/WhatsApp Images/IMG-4.jpg", "something else")
        val archiver = archiver()
        val result = archiver.archive(media("Media/WhatsApp Images/IMG-4.jpg", 5, HELLO_B64))
        assertEquals(MediaState.MISSING, result.state)
        assertNull(result.path)
        assertEquals(0, archiver.storedFiles)
    }

    @Test
    fun withoutRecordedHashRequiresTheRecordedSize() {
        folder.write("Media/WhatsApp Voice Notes/PTT-1.opus", "abc")
        val archiver = archiver()
        assertEquals(MediaState.MISSING, archiver.archive(media("PTT-1.opus", 4, null)).state)

        val bySize = archiver.archive(media("Media/WhatsApp Voice Notes/PTT-1.opus", 3, null))
        assertEquals(MediaState.UNVERIFIED, bySize.state)
        assertEquals("ba/$ABC_HEX.opus", bySize.path)

        val unknownSize = archiver.archive(media("PTT-1.opus", null, "not base64 at all"))
        assertEquals(MediaState.UNVERIFIED, unknownSize.state)
        assertEquals(bySize.path, unknownSize.path)
        assertEquals(1, archiver.storedFiles)
    }

    @Test
    fun matchesDocumentsByOriginalName() {
        folder.write("Media/WhatsApp Documents/Report (1).pdf", "abc")
        val result = archiver().archive(media(null, 3, ABC_B64, name = "Report (1).pdf"))
        assertEquals(MediaState.VERIFIED, result.state)
        assertEquals("ba/$ABC_HEX.pdf", result.path)
    }

    @Test
    fun skipsUnreadableFiles() {
        folder.write("Media/WhatsApp Images/IMG-5.jpg", "hello")
        val archiver = archiver { throw IOException("permission revoked") }
        val result = archiver.archive(media("Media/WhatsApp Images/IMG-5.jpg", 5, HELLO_B64))
        assertEquals(MediaState.MISSING, result.state)
        assertEquals(1, archiver.unreadableFiles)
    }

    @Test
    fun storageErrorsAbortInsteadOfLosingMedia() {
        folder.write("Media/WhatsApp Images/IMG-6.jpg", "hello")
        val archiver = archiver()
        // A folder in place of the temporary file makes every write fail.
        File(archiveDir, MediaArchiver.TEMP_NAME).mkdirs()
        try {
            archiver.archive(media("Media/WhatsApp Images/IMG-6.jpg", 5, HELLO_B64))
            throw AssertionError("expected a MediaStorageException")
        } catch (expected: MediaStorageException) {
            // The import must stop: the device is out of space or the archive is not writable.
        }
    }

    @Test
    fun cancellingDuringACopyLeavesNoPartialFile() {
        // Large enough for the cancellation check that runs every 64 chunks of 64 KiB.
        folder.write("Media/WhatsApp Video/VID-1.mp4", ByteArray(4 * 1024 * 1024 + 1))
        var checks = 0
        val archiver = MediaArchiver(folder.index(), folder.opener, archiveDir, cancelled = { ++checks > 1 })
        try {
            archiver.archive(media("Media/WhatsApp Video/VID-1.mp4", null, null))
            throw AssertionError("expected an ImportCancelledException")
        } catch (expected: ImportCancelledException) {
            assertEquals("cancelled while copying", 2, checks)
            assertFalse(File(archiveDir, MediaArchiver.TEMP_NAME).exists())
            assertEquals(0, archiver.storedFiles)
        }
    }

    @Test
    fun verifierDetectsMissingAndDamagedFiles() {
        folder.write("a/IMG-1.jpg", "hello")
        folder.write("a/PTT-1.opus", "abc")
        val archiver = archiver()
        val image = archiver.archive(media("IMG-1.jpg", 5, HELLO_B64)).path!!
        val voice = archiver.archive(media("PTT-1.opus", 3, ABC_B64)).path!!
        archiver.finish()
        assertFalse(File(archiveDir, MediaArchiver.TEMP_NAME).exists())

        var progress = 0
        assertTrue(MediaVerifier.verify(archiveDir, listOf(image, voice), progress = { progress = it }).intact)
        assertEquals(2, progress)

        File(archiveDir, image).writeText("jello")
        File(archiveDir, voice).delete()
        val result = MediaVerifier.verify(archiveDir, listOf(image, voice))
        assertEquals(listOf(image), result.damaged)
        assertEquals(listOf(voice), result.missing)
    }

    @Test
    fun originalFolderIsNeverModified() {
        val original = folder.write("Media/WhatsApp Images/IMG-8.jpg", "hello")
        archiver().archive(media("Media/WhatsApp Images/IMG-8.jpg", 5, HELLO_B64))
        assertArrayEquals("hello".toByteArray(), FileInputStream(original).use { it.readBytes() })
    }

    @Test
    fun parsesRecordedHashesAndExtensions() {
        assertEquals(HELLO_HEX, MediaArchiver.expectedHash(HELLO_B64))
        assertNull("too short to be a SHA-256", MediaArchiver.expectedHash("q1w2e3="))
        assertNull(MediaArchiver.expectedHash(null))
        assertEquals(".jpg", MediaArchiver.extension("IMG-1.JPG"))
        assertEquals("", MediaArchiver.extension("README"))
        assertEquals("", MediaArchiver.extension(".nomedia"))
        assertEquals("", MediaArchiver.extension("odd.ext with space"))
        assertEquals(HELLO_HEX, MediaVerifier.hashFromName("2c/$HELLO_HEX.jpg"))
        assertNull(MediaVerifier.hashFromName("2c/IMG-1.jpg"))
    }

    private companion object {
        // SHA-256 test vectors, computed independently with Python's hashlib.
        const val HELLO_HEX = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        const val HELLO_B64 = "LPJNul+wow4m6DsqxbninhsWHlwfp0JecwQzYpOLmCQ="
        const val UPPER_HELLO_HEX = "3733cd977ff8eb18b987357e22ced99f46097f31ecb239e878ae63760e83e4d5"
        const val ABC_HEX = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        const val ABC_B64 = "ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0="
    }
}
