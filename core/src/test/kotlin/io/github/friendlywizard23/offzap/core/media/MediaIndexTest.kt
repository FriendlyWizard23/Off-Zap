package io.github.friendlywizard23.offzap.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaIndexTest {
    private val index = MediaIndex(
        listOf(
            MediaFile("WhatsApp Images/IMG-20200101-WA0001.jpg", 100, "received"),
            MediaFile("WhatsApp Images/Sent/IMG-20200101-WA0001.jpg", 100, "sent"),
            MediaFile("Backup copy/IMG-20200101-WA0001.jpg", 50, "resized"),
            MediaFile("WhatsApp Documents/Report.PDF", 10, "report"),
            MediaFile("WhatsApp Video/VID-20200101-WA0001.mp4", 100, "video"),
        ),
    )

    private fun handles(files: List<MediaFile>) = files.map { it.handle }

    @Test
    fun ranksByFolderAndSize() {
        assertEquals(5, index.fileCount)
        assertEquals(
            listOf("sent", "received", "resized"),
            handles(index.candidates("Media/WhatsApp Images/Sent/IMG-20200101-WA0001.jpg", null, 100)),
        )
        assertEquals(
            listOf("received", "sent", "resized"),
            handles(index.candidates("/storage/emulated/0/WhatsApp/Media/WhatsApp Images/IMG-20200101-WA0001.jpg", null, 100)),
        )
        assertEquals(
            "Windows separators and a missing size",
            listOf("received", "resized", "sent"),
            handles(index.candidates("Media\\WhatsApp Images\\IMG-20200101-WA0001.jpg", null, null)),
        )
    }

    @Test
    fun matchesDocumentsByOriginalName() {
        assertEquals(listOf("report"), handles(index.candidates(null, "report.pdf", null)))
        assertTrue(index.candidates("Media/WhatsApp Images/IMG-missing.jpg", null, 5).isEmpty())
    }

    @Test
    fun boundsLookupsBySize() {
        assertEquals(setOf("received", "sent", "video"), handles(index.sameSize(100, 3)).toSet())
        assertTrue(index.sameSize(100, 2).isEmpty())
        assertTrue(index.sameSize(null, 10).isEmpty())
        assertEquals(listOf("sdcard", "WhatsApp", "Media"), MediaIndex.splitPath("file:///sdcard/./WhatsApp//Media/"))
    }
}
