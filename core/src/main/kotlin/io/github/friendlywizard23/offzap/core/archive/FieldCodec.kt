package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.msgstore.WaPollOption
import io.github.friendlywizard23.offzap.core.msgstore.WaReaction

/** A reaction as stored in an archive. */
class StoredReaction(val emoji: String, val sender: String?, val fromMe: Boolean)

/**
 * Encodes small lists (vCards, poll options, reactions) into one text column. Records are
 * separated by U+001E and fields by U+001F, ASCII's record and unit separators, which do not
 * occur in WhatsApp text; if they ever do, they are replaced by spaces.
 */
object FieldCodec {
    private const val RECORD = '\u001E'
    private const val FIELD = '\u001F'

    fun encode(records: List<List<String>>): String? {
        if (records.isEmpty()) return null
        return records.joinToString(RECORD.toString()) { fields ->
            fields.joinToString(FIELD.toString()) { it.replace(RECORD, ' ').replace(FIELD, ' ') }
        }
    }

    fun decode(value: String?): List<List<String>> {
        if (value.isNullOrEmpty()) return emptyList()
        return value.split(RECORD).map { it.split(FIELD) }
    }

    fun encodeVcards(vcards: List<String>): String? = encode(vcards.filter { it.isNotBlank() }.map { listOf(it) })

    fun decodeVcards(value: String?): List<String> = decode(value).map { it[0] }

    fun encodePoll(options: List<WaPollOption>): String? = encode(options.map { listOf(it.name, it.votes.toString()) })

    fun decodePoll(value: String?): List<WaPollOption> =
        decode(value).map { WaPollOption(it[0], it.getOrNull(1)?.toIntOrNull() ?: 0) }

    /** [senderName] resolves the name of each reaction's author. */
    fun encodeReactions(reactions: List<WaReaction>, senderName: (WaReaction) -> String?): String? =
        encode(
            reactions.map { r ->
                listOf(r.emoji, if (r.fromMe) "" else senderName(r).orEmpty(), if (r.fromMe) "1" else "0")
            },
        )

    fun decodeReactions(value: String?): List<StoredReaction> =
        decode(value).map { f ->
            StoredReaction(f[0], f.getOrNull(1)?.takeIf { it.isNotEmpty() }, f.getOrNull(2) == "1")
        }
}
