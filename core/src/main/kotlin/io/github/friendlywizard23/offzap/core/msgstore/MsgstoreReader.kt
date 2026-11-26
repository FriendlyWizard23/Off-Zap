package io.github.friendlywizard23.offzap.core.msgstore

import io.github.friendlywizard23.offzap.core.db.SqlSchema
import io.github.friendlywizard23.offzap.core.db.SqlSource
import io.github.friendlywizard23.offzap.core.db.queryLong

/**
 * Reads conversations out of a decrypted WhatsApp `msgstore.db`.
 *
 * Implementations never write to the database, with one exception: when
 * [Options.prepareWorkingCopy] is set they may add helper indexes and a helper table to
 * speed up reading. Only pass that flag for a private, disposable copy.
 */
interface MsgstoreReader {
    val info: MsgstoreInfo

    fun chats(): List<WaChat>

    fun participants(): List<WaParticipant>

    /**
     * Returns the messages among the next [limit] message rows after row id [afterId], in
     * ascending row-id order, or null when there are no more rows. Continue with
     * [MessageBatch.lastId]: a batch can be empty when every row in it was skipped.
     */
    fun messageBatch(afterId: Long, limit: Int): MessageBatch?

    /** The small preview image WhatsApp stored for a media message, if any. */
    fun thumbnail(messageId: Long): ByteArray?

    /** Latest group picture per chat id, taken from "group icon changed" events. */
    fun groupPhotos(): Map<Long, ByteArray>

    /** Every phone-number JID in the database, used to guess the default country. */
    fun phoneJids(): List<Jid>

    class Options(
        /** Also return messages that the user cleared or deleted in WhatsApp but that are still stored. */
        val includeCleared: Boolean = false,
        /** Allows creating helper indexes; only for a private working copy. */
        val prepareWorkingCopy: Boolean = false,
    )

    companion object {
        /**
         * Detects the schema and returns a suitable reader.
         * @throws UnsupportedDatabaseException when this is not a WhatsApp message database.
         */
        fun open(source: SqlSource, options: Options = Options()): MsgstoreReader {
            val schema = SqlSchema(source)
            val modern = schema.hasTable("message") && schema.hasColumn("message", "chat_row_id") &&
                schema.hasTable("chat") && schema.hasTable("jid")
            val legacy = schema.hasTable("messages") && schema.hasColumn("messages", "key_remote_jid")
            if (modern) {
                val modernHasRows = source.queryLong("SELECT EXISTS(SELECT 1 FROM message) AS n", column = "n") == 1L
                val legacyHasRows = legacy &&
                    source.queryLong(
                        "SELECT EXISTS(SELECT 1 FROM messages WHERE key_remote_jid <> '-1') AS n",
                        column = "n",
                    ) == 1L
                if (modernHasRows || !legacyHasRows) return ModernMsgstoreReader(source, schema, options)
            }
            if (legacy) return LegacyMsgstoreReader(source, schema)
            throw UnsupportedDatabaseException(
                if (schema.hasTable("wa_contacts")) {
                    "This is WhatsApp's contacts database (wa.db), not the message database (msgstore.db)"
                } else {
                    "This database does not contain WhatsApp messages"
                },
            )
        }
    }
}

class UnsupportedDatabaseException(message: String) : Exception(message)

/**
 * A slice of messages. [lastId] is the highest row id that was examined; [skipped] counts rows
 * that could not be attributed to a chat (orphans) and were left out.
 */
class MessageBatch(val messages: List<WaMessage>, val lastId: Long, val skipped: Int)

/** Builds a SELECT that only references tables and columns which exist in this database. */
internal class SelectBuilder(private val schema: SqlSchema, private val from: String) {
    private val columns = ArrayList<String>()
    private val joins = ArrayList<String>()
    private val joined = HashSet<String>()

    fun expr(expression: String, alias: String): SelectBuilder {
        columns += "$expression AS $alias"
        return this
    }

    /** Selects `tableAlias.column`, or NULL when the table was not joined or lacks the column. */
    fun column(table: String, tableAlias: String, column: String, alias: String): SelectBuilder {
        val available = (tableAlias == FROM_ALIAS || tableAlias in joined) && schema.hasColumn(table, column)
        columns += if (available) "$tableAlias.$column AS $alias" else "NULL AS $alias"
        return this
    }

    /** LEFT JOINs [table] when it exists and has every column used in the join condition. */
    fun leftJoin(table: String, alias: String, on: String, requiredColumns: List<String>): Boolean {
        if (!schema.hasTable(table) || requiredColumns.any { !schema.hasColumn(table, it) }) return false
        joins += "LEFT JOIN $table $alias ON $on"
        joined += alias
        return true
    }

    fun isJoined(alias: String): Boolean = alias in joined

    fun build(where: String, orderBy: String? = null, limit: String? = null): String = buildString {
        append("SELECT ").append(columns.joinToString(", "))
        append(" FROM ").append(from)
        for (join in joins) append(' ').append(join)
        append(" WHERE ").append(where)
        if (orderBy != null) append(" ORDER BY ").append(orderBy)
        if (limit != null) append(" LIMIT ").append(limit)
    }

    companion object {
        /** Alias every reader uses for the main table in [from]. */
        const val FROM_ALIAS = "m"
    }
}

/** Keeps one reaction per person (their latest one) and drops removed reactions. */
internal fun latestReactions(all: List<WaReaction>): List<WaReaction> {
    if (all.isEmpty()) return all
    val bySender = LinkedHashMap<String, WaReaction>()
    for (reaction in all) {
        val key = if (reaction.fromMe) "\u0000me" else reaction.sender?.raw ?: "\u0000unknown"
        bySender.remove(key)
        bySender[key] = reaction
    }
    return bySender.values.filter { it.emoji.isNotBlank() }
}
