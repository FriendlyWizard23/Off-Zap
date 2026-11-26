package io.github.friendlywizard23.offzap.core.export

import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class TranscriptFormatterTest {
    private val utc = ZoneId.of("UTC")
    private val time = 1_700_000_000_000L

    private fun line(author: String?, kind: MessageKind, text: String?, attachment: String? = null, detail: String? = null) =
        TranscriptFormatter.format(TranscriptEntry(time, author, kind, text, attachment, detail), utc)

    @Test
    fun formatsEntries() {
        assertEquals("Chat: Trip\nTimes: UTC\nExported by Off-Zap (read-only archive)\n\n", TranscriptFormatter.header("Trip", utc))
        assertEquals("[2023-11-14 22:13:20] Alice: Hello\nworld", line("Alice", MessageKind.TEXT, "Hello\nworld"))
        assertEquals("[2023-11-14 22:13:20] Alice left", line(null, MessageKind.SYSTEM, "Alice left"))
        assertEquals(
            "[2023-11-14 22:13:20] Alice: <attached: media/IMG-1.jpg> Beach",
            line("Alice", MessageKind.IMAGE, "Beach", attachment = "media/IMG-1.jpg"),
        )
        assertEquals("[2023-11-14 22:13:20] Bob: <Photo not available>", line("Bob", MessageKind.IMAGE, null))
        assertEquals("[2023-11-14 22:13:20] Bob: This message was deleted", line("Bob", MessageKind.DELETED, "secret"))
        assertEquals("[2023-11-14 22:13:20] Bob: Missed voice call", line("Bob", MessageKind.CALL, null, detail = "Missed voice call"))
        assertEquals("[2023-11-14 22:13:20] Bob: Message", line("Bob", MessageKind.TEXT, " "))
    }
}
