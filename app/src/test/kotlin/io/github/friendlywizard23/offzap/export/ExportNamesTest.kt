package io.github.friendlywizard23.offzap.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ExportNamesTest {
    @Test
    fun chatFoldersAreSafeOnEveryFileSystem() {
        assertEquals("Family_ _Best_ _3 (42)", ExportNames.chatFolder("Family: \"Best\" <3", 42))
        assertEquals("Chat (7)", ExportNames.chatFolder("  ", 7))
        assertEquals("Chat (3)", ExportNames.chatFolder("...", 3))
        assertEquals("_CON (1)", ExportNames.chatFolder("CON", 1))
        assertEquals("a_b (5)", ExportNames.chatFolder("a\nb", 5))
    }

    @Test
    fun longFileNamesKeepTheirExtension() {
        assertEquals("a".repeat(96) + ".jpg", ExportNames.fileName("a".repeat(150) + ".jpg", "file"))
        assertEquals("report_.pdf", ExportNames.fileName("report?.pdf", "file"))
        assertEquals("file", ExportNames.fileName("", "file"))
    }

    @Test
    fun shorteningNeverSplitsSurrogatePairs() {
        val name = "a".repeat(95) + "😀" + "bbbb.txt"
        assertEquals("a".repeat(95) + ".txt", ExportNames.fileName(name, "file"))
    }

    @Test
    fun uniqueNamesIgnoreCase() {
        val taken = HashSet<String>()
        assertEquals("IMG.jpg", ExportNames.unique("IMG.jpg", taken))
        assertEquals("img (2).JPG", ExportNames.unique("img.JPG", taken))
        assertEquals("IMG (3).jpg", ExportNames.unique("IMG.jpg", taken))
        assertEquals("notes", ExportNames.unique("notes", taken))
        assertEquals("Notes (2)", ExportNames.unique("Notes", taken))
    }
}

class ZipWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun writesReadableEntries() {
        val media = ByteArray(200_000) { (it % 251).toByte() }
        val photo = temp.newFile("photo.jpg").apply { writeBytes(media) }
        val out = ByteArrayOutputStream()
        var copied = 0L
        ZipWriter(out).use { zip ->
            zip.text("Chat (1)/chat.txt", "Hello ✓\n", time = 0L)
            zip.file("Chat (1)/media/photo.jpg", photo, compress = false, time = 1_600_000_000_000L, cancelled = { false }) {
                copied += it
            }
            zip.entry("raw.bin", compress = true, time = 1_600_000_000_000L) { stream ->
                stream.write(byteArrayOf(1, 2, 3))
                stream.close() // must not end the ZIP file
            }
            zip.text("last.txt", "end", time = 1_600_000_000_000L)
            zip.finish()
        }
        assertEquals(media.size.toLong(), copied)

        val entries = LinkedHashMap<String, ByteArray>()
        var chatTime = 0L
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "Chat (1)/chat.txt") chatTime = entry.time
                entries[entry.name] = zip.readBytes()
            }
        }
        assertEquals(listOf("Chat (1)/chat.txt", "Chat (1)/media/photo.jpg", "raw.bin", "last.txt"), entries.keys.toList())
        assertEquals("Hello ✓\n", String(entries.getValue("Chat (1)/chat.txt"), Charsets.UTF_8))
        assertTrue(media.contentEquals(entries.getValue("Chat (1)/media/photo.jpg")))
        assertTrue(byteArrayOf(1, 2, 3).contentEquals(entries.getValue("raw.bin")))
        assertEquals("end", String(entries.getValue("last.txt"), Charsets.UTF_8))
        // Times before 1980 cannot be stored in a ZIP file; they are moved to 1980-01-02.
        assertEquals(315_619_200_000L, chatTime)
    }

    @Test(expected = ExportCancelledException::class)
    fun stopsWhenCancelled() {
        val file = temp.newFile("video.mp4").apply { writeBytes(ByteArray(1000)) }
        ZipWriter(ByteArrayOutputStream()).use { zip ->
            zip.file("video.mp4", file, compress = false, time = 0L, cancelled = { true })
        }
    }
}
