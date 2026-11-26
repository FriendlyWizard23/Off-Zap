package io.github.friendlywizard23.offzap.ui.chat

import io.github.friendlywizard23.offzap.core.archive.FieldCodec
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import java.util.Locale

/**
 * WhatsApp's inline formatting: *bold*, _italic_, ~strikethrough~ and ```monospace```. The
 * markers are removed and returned as style ranges. Plain Kotlin, unit-tested.
 *
 * A marker opens a span at the start of the text or after a space or punctuation, when it is
 * followed by a non-space; the same marker closes it on the same line when it follows a
 * non-space and is followed by the end of the text, a space or punctuation. So "2*3*4",
 * "snake_case" and "* item" stay unchanged.
 */
object WaFormatting {

    enum class Style { BOLD, ITALIC, STRIKETHROUGH, MONOSPACE }

    class Span(val start: Int, val end: Int, val style: Style)

    class Formatted(val text: String, val spans: List<Span>)

    private const val FENCE = "```"

    fun parse(input: String): Formatted {
        if (input.none { it == '*' || it == '_' || it == '~' || it == '`' }) return Formatted(input, emptyList())
        val out = StringBuilder(input.length)
        val spans = ArrayList<Span>()
        format(input, 0, input.length, out, spans)
        return Formatted(out.toString(), spans)
    }

    private fun format(s: String, from: Int, to: Int, out: StringBuilder, spans: MutableList<Span>) {
        var i = from
        while (i < to) {
            val c = s[i]
            if (c == '`' && s.startsWith(FENCE, i)) {
                val close = s.indexOf(FENCE, i + FENCE.length)
                if (close > i + FENCE.length && close + FENCE.length <= to) {
                    val start = out.length
                    out.append(s, i + FENCE.length, close)
                    spans += Span(start, out.length, Style.MONOSPACE)
                    i = close + FENCE.length
                    continue
                }
            } else {
                val style = styleOf(c)
                if (style != null && opens(s, i, from, to)) {
                    val close = findClose(s, i, to)
                    if (close > 0) {
                        val start = out.length
                        format(s, i + 1, close, out, spans)
                        spans += Span(start, out.length, style)
                        i = close + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
    }

    private fun styleOf(c: Char): Style? = when (c) {
        '*' -> Style.BOLD
        '_' -> Style.ITALIC
        '~' -> Style.STRIKETHROUGH
        else -> null
    }

    private fun opens(s: String, i: Int, from: Int, to: Int): Boolean {
        if (i + 1 >= to) return false
        val next = s[i + 1]
        if (next.isWhitespace() || next == s[i]) return false
        return i == from || isBoundary(s[i - 1])
    }

    private fun findClose(s: String, open: Int, to: Int): Int {
        val marker = s[open]
        var j = open + 2
        while (j < to) {
            val c = s[j]
            if (c == '\n') return -1
            if (c == marker && !s[j - 1].isWhitespace() && (j + 1 == to || isBoundary(s[j + 1]))) return j
            j++
        }
        return -1
    }

    private fun isBoundary(c: Char): Boolean = c.isWhitespace() || !c.isLetterOrDigit()
}

/** The name and phone numbers of a shared contact. */
class ContactCard(val name: String?, val phones: List<String>)

/** Reads the few vCard properties a contact message shows (RFC 6350 / vCard 3.0). */
object VCards {

    fun parse(vcard: String): ContactCard {
        var name: String? = null
        val phones = ArrayList<String>()
        for (line in unfold(vcard)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            // "item1.TEL;waid=15551234567" → "TEL"
            val property = line.substring(0, colon).substringBefore(';').substringAfterLast('.').uppercase(Locale.ROOT)
            val value = unescape(line.substring(colon + 1).trim())
            if (value.isEmpty()) continue
            if (property == "FN" && name == null) name = value
            if (property == "TEL") phones += value
        }
        return ContactCard(name, phones)
    }

    /** Joins folded lines: a line that starts with a space or tab continues the previous one. */
    private fun unfold(vcard: String): List<String> {
        val lines = ArrayList<String>()
        for (raw in vcard.split("\r\n", "\n")) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && lines.isNotEmpty()) {
                lines[lines.size - 1] = lines[lines.size - 1] + raw.substring(1)
            } else {
                lines += raw
            }
        }
        return lines
    }

    private fun unescape(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                val next = value[i + 1]
                out.append(if (next == 'n' || next == 'N') ' ' else next)
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}

/** Text of messages for the clipboard and the chat screen. */
object MessageTexts {

    /** "48.858370, 2.294481", or null without coordinates. */
    fun coordinates(message: MessageEntity): String? {
        val lat = message.latitude ?: return null
        val lon = message.longitude ?: return null
        return String.format(Locale.ROOT, "%.6f, %.6f", lat, lon)
    }

    /** What a long press copies, or null when the message has no text. */
    fun copyable(message: MessageEntity, kind: MessageKind): String? = when (kind) {
        MessageKind.DELETED -> null
        MessageKind.SYSTEM -> message.systemText
        MessageKind.LOCATION, MessageKind.LIVE_LOCATION ->
            listOfNotNull(message.placeName, message.placeAddress, coordinates(message))
                .filter { it.isNotBlank() }
                .joinToString("\n")
                .ifEmpty { null }
        MessageKind.CONTACT ->
            FieldCodec.decodeVcards(message.vcards)
                .map { VCards.parse(it) }
                .map { card -> listOfNotNull(card.name).plus(card.phones).joinToString("\n") }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
                .ifEmpty { message.text?.takeIf { it.isNotBlank() } }
        else -> message.text?.takeIf { it.isNotBlank() }
    }
}
