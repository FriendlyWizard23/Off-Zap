package io.github.friendlywizard23.offzap.core.export

import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A message prepared for a plain-text transcript. */
class TranscriptEntry(
    /** Milliseconds since the epoch. */
    val timestamp: Long,
    /** Display name of the author, or null for service messages. */
    val author: String?,
    val kind: MessageKind,
    /** Message text or caption; for service messages, the formatted event. */
    val text: String?,
    /** Path of the attached file inside the export, when the file is part of the archive. */
    val attachment: String?,
    /** Extra description such as "Missed voice call", a location or poll options. */
    val detail: String?,
)

/**
 * Writes chats as UTF-8 text, one message per entry:
 * `[2023-11-14 10:23:45] Alice: Hello`. Multi-line messages keep their line breaks.
 */
object TranscriptFormatter {
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    fun header(title: String, zone: ZoneId): String =
        "Chat: $title\nTimes: ${zone.id}\nExported by Off-Zap (read-only archive)\n\n"

    fun format(entry: TranscriptEntry, zone: ZoneId): String {
        val time = TIME.format(Instant.ofEpochMilli(entry.timestamp).atZone(zone))
        val body = body(entry)
        return if (entry.author == null) "[$time] $body" else "[$time] ${entry.author}: $body"
    }

    private fun body(entry: TranscriptEntry): String {
        val text = entry.text?.takeIf { it.isNotBlank() }
        return when {
            entry.kind == MessageKind.DELETED -> MessagePreview.DELETED
            entry.kind == MessageKind.SYSTEM -> text ?: entry.detail ?: "[event]"
            entry.kind.hasMediaFile -> {
                val file = entry.attachment?.let { "<attached: $it>" }
                    ?: "<${MessagePreview.label(entry.kind)} not available>"
                listOfNotNull(file, text).joinToString(" ")
            }
            else -> listOfNotNull(text, entry.detail).joinToString("\n").ifEmpty { MessagePreview.label(entry.kind) }
        }
    }
}
