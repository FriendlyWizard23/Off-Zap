package io.github.friendlywizard23.offzap.core.msgstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageClassifierTest {

    private fun classify(
        type: Int?,
        group: Boolean = false,
        action: Int? = null,
        hasSystemRow: Boolean = action != null,
        revoked: Boolean = false,
        callLog: Boolean = false,
        origin: Int? = null,
        path: String? = null,
        gifAttribution: Int? = null,
        liveLocationDuration: Long? = null,
        text: String? = null,
    ): MessageKind = MessageClassifier.classify(
        MessageClassifier.Input(
            rawType = type,
            isGroupChat = group,
            systemAction = action,
            hasSystemRow = hasSystemRow,
            revoked = revoked,
            hasCallLog = callLog,
            origin = origin,
            filePath = path,
            mediaName = null,
            gifAttribution = gifAttribution,
            liveLocationDuration = liveLocationDuration,
            text = text,
        ),
    )

    @Test
    fun mapsKnownTypes() {
        assertEquals(MessageKind.TEXT, classify(0, text = "hi"))
        assertEquals(MessageKind.IMAGE, classify(1))
        assertEquals(MessageKind.IMAGE, classify(42))
        assertEquals(MessageKind.VIDEO, classify(3))
        assertEquals(MessageKind.VIDEO_NOTE, classify(28))
        assertEquals(MessageKind.VIDEO_NOTE, classify(81))
        assertEquals(MessageKind.GIF, classify(13))
        assertEquals(MessageKind.DOCUMENT, classify(9))
        assertEquals(MessageKind.STICKER, classify(20))
        assertEquals(MessageKind.CONTACT, classify(4))
        assertEquals(MessageKind.CONTACT, classify(14))
        assertEquals(MessageKind.POLL, classify(66))
        assertEquals(MessageKind.LOCATION, classify(5))
        assertEquals(MessageKind.LIVE_LOCATION, classify(5, liveLocationDuration = 900))
        assertEquals(MessageKind.LIVE_LOCATION, classify(16))
    }

    @Test
    fun recognisesGifsAndVoiceNotes() {
        assertEquals(MessageKind.GIF, classify(3, gifAttribution = 1))
        assertEquals(MessageKind.GIF, classify(3, path = "Media/WhatsApp Animated Gifs/VID-20200101-WA0001.mp4"))
        assertEquals(MessageKind.VOICE, classify(2, origin = 1))
        assertEquals(MessageKind.VOICE, classify(2, path = "Media/WhatsApp Voice Notes/202001/PTT-20200101-WA0001.opus"))
        assertEquals(MessageKind.AUDIO, classify(2, path = "Media/WhatsApp Audio/AUD-20200101-WA0001.mp3"))
    }

    @Test
    fun deletedCallsAndServiceMessages() {
        assertEquals(MessageKind.DELETED, classify(15))
        assertEquals(MessageKind.DELETED, classify(64))
        assertEquals(MessageKind.DELETED, classify(0, revoked = true))
        assertEquals(MessageKind.CALL, classify(0, callLog = true))
        assertEquals(MessageKind.SYSTEM, classify(7, group = true))
        assertEquals(MessageKind.SYSTEM, classify(7, action = 67))
        // One-to-one service rows without a real action are how WhatsApp stored some deletions.
        assertEquals(MessageKind.DELETED, classify(7))
        assertEquals(MessageKind.DELETED, classify(7, action = 1))
    }

    @Test
    fun unknownTypesFallBackToTheFileOrText() {
        assertEquals(MessageKind.IMAGE, classify(999, path = "Media/WhatsApp Images/IMG-1.JPG"))
        assertEquals(MessageKind.TEXT, classify(999, text = "hello"))
        assertEquals(MessageKind.UNSUPPORTED, classify(999))
        assertEquals(MessageKind.STICKER, MessageClassifier.byExtension("STK-20200101-WA0001.webp"))
        assertEquals(MessageKind.CONTACT, MessageClassifier.byExtension("Zed.vcf"))
        assertEquals(MessageKind.VIDEO, MessageClassifier.byExtension("clip.MOV"))
        assertEquals(MessageKind.VOICE, MessageClassifier.byExtension("Media\\WhatsApp Voice Notes\\x.ogg"))
        assertEquals(MessageKind.DOCUMENT, MessageClassifier.byExtension("report.pdf"))
    }

    @Test
    fun viewOnceAndMimeTypes() {
        assertTrue(MessageClassifier.isViewOnce(42, false))
        assertTrue(MessageClassifier.isViewOnce(1, true))
        assertFalse(MessageClassifier.isViewOnce(1, false))
        assertEquals("image/jpeg", MessageClassifier.guessMimeType("a/IMG.JPG", MessageKind.IMAGE))
        assertEquals("audio/ogg", MessageClassifier.guessMimeType(null, MessageKind.VOICE))
        assertNull(MessageClassifier.guessMimeType("file.xyz", MessageKind.DOCUMENT))
    }
}
