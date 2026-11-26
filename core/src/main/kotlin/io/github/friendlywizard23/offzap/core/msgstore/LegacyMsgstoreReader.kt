package io.github.friendlywizard23.offzap.core.msgstore

import io.github.friendlywizard23.offzap.core.crypto.FileSignatures
import io.github.friendlywizard23.offzap.core.db.SqlRow
import io.github.friendlywizard23.offzap.core.db.SqlSchema
import io.github.friendlywizard23.offzap.core.db.SqlSource
import io.github.friendlywizard23.offzap.core.db.queryLong

/**
 * Best-effort reader for databases written before WhatsApp moved to the `message` table
 * (roughly 2021 and older). These keep messages in `messages`, keyed to chats by the raw
 * JID string in `key_remote_jid`. Every optional table and column is checked first, because
 * this schema changed many times. See docs/FORMAT_NOTES.md for what is and is not supported.
 */
internal class LegacyMsgstoreReader(
    private val db: SqlSource,
    private val schema: SqlSchema,
) : MsgstoreReader {

    private class Extras {
        val vcards = HashMap<Long, MutableList<String>>()
        val participants = HashMap<Long, MutableList<Long>>()
    }

    private val jids = HashMap<Long, Jid>()
    private val chatIdByRaw = HashMap<String, Long>()
    private val chatList: List<WaChat>
    private val chatsById: Map<Long, WaChat>
    private val messageSql: String
    override val info: MsgstoreInfo

    init {
        loadJids()
        chatList = loadChats()
        chatsById = chatList.associateBy { it.id }
        messageSql = buildMessageSql()
        val total = db.queryLong("SELECT COUNT(*) AS n FROM messages WHERE key_remote_jid <> '-1'", column = "n") ?: 0L
        info = MsgstoreInfo(MsgstoreInfo.Schema.LEGACY, chatList.size, total, 0L)
    }

    override fun chats(): List<WaChat> = chatList

    override fun phoneJids(): List<Jid> {
        val result = LinkedHashSet<Jid>()
        chatList.mapNotNullTo(result) { chat -> chat.jid?.takeIf { it.phoneDigits != null } }
        if (schema.hasColumn("messages", "remote_resource")) {
            db.query("SELECT DISTINCT remote_resource AS r FROM messages WHERE remote_resource IS NOT NULL") { row ->
                Jid.parse(row.string("r"))?.takeIf { it.phoneDigits != null }?.let { result += it }
            }
        }
        return result.toList()
    }

    override fun participants(): List<WaParticipant> {
        val result = ArrayList<WaParticipant>()
        val seen = HashSet<String>()
        fun add(chatId: Long?, jid: Jid?) {
            if (chatId == null || jid == null || jid.user.isEmpty()) return
            if (seen.add("$chatId|${jid.raw}")) result += WaParticipant(chatId, jid, null)
        }
        if (schema.hasColumn("group_participant_user", "group_jid_row_id") &&
            schema.hasColumn("group_participant_user", "user_jid_row_id") && jids.isNotEmpty()
        ) {
            db.query("SELECT group_jid_row_id AS g, user_jid_row_id AS u FROM group_participant_user") { row ->
                val group = row.long("g")?.let { jids[it] } ?: return@query
                add(chatIdByRaw[group.raw], row.long("u")?.let { jids[it] })
            }
        } else if (schema.hasColumn("group_participants", "gjid") && schema.hasColumn("group_participants", "jid")) {
            db.query("SELECT gjid AS g, jid AS u FROM group_participants") { row ->
                val group = row.string("g") ?: return@query
                add(chatIdByRaw[group], Jid.parse(row.string("u")))
            }
        }
        return result
    }

    override fun messageBatch(afterId: Long, limit: Int): MessageBatch? {
        val lastId = db.queryLong(
            "SELECT MAX(id) AS n FROM (SELECT _id AS id FROM messages WHERE _id > ? ORDER BY _id LIMIT ?)",
            listOf(afterId, limit.toLong()),
            "n",
        ) ?: return null
        val extras = loadExtras(afterId + 1, lastId)
        val messages = ArrayList<WaMessage>(limit)
        var skipped = 0
        db.query(messageSql, listOf(afterId, lastId)) { row ->
            val message = buildMessage(row, extras)
            if (message != null) messages += message else skipped++
        }
        return MessageBatch(messages, lastId, skipped)
    }

    override fun thumbnail(messageId: Long): ByteArray? {
        // Different versions kept previews in different places; use the first one present.
        for (sql in thumbnailQueries) {
            var result: ByteArray? = null
            db.query(sql, listOf(messageId)) { row -> if (result == null) result = row.blob("t") }
            result?.takeIf { FileSignatures.isImage(it) }?.let { return it }
        }
        return null
    }

    private val thumbnailQueries: List<String> by lazy {
        val queries = ArrayList<String>(3)
        if (schema.hasColumn("message_thumbnail", "message_row_id") && schema.hasColumn("message_thumbnail", "thumbnail")) {
            queries += "SELECT thumbnail AS t FROM message_thumbnail WHERE message_row_id = ?"
        }
        if (schema.hasColumn("message_thumbnails", "thumbnail") && schema.hasColumn("message_thumbnails", "key_id") &&
            schema.hasColumn("message_thumbnails", "key_remote_jid") && schema.hasColumn("message_thumbnails", "key_from_me")
        ) {
            queries += "SELECT t.thumbnail AS t FROM messages m JOIN message_thumbnails t " +
                "ON t.key_remote_jid = m.key_remote_jid AND t.key_from_me = m.key_from_me AND t.key_id = m.key_id " +
                "WHERE m._id = ?"
        }
        if (schema.hasColumn("messages", "raw_data")) {
            queries += "SELECT raw_data AS t FROM messages WHERE _id = ?"
        }
        queries
    }

    override fun groupPhotos(): Map<Long, ByteArray> {
        val table = "message_system_photo_change"
        if (!schema.hasColumn(table, "new_photo") || !schema.hasColumn(table, "message_row_id")) return emptyMap()
        val latest = HashMap<Long, ByteArray>()
        db.query(
            "SELECT m.key_remote_jid AS chat_raw, p.new_photo AS photo FROM $table p " +
                "JOIN messages m ON m._id = p.message_row_id WHERE p.new_photo IS NOT NULL ORDER BY m._id",
        ) { row ->
            val chatId = row.string("chat_raw")?.let { chatIdByRaw[it] } ?: return@query
            val photo = row.blob("photo") ?: return@query
            if (FileSignatures.isImage(photo)) latest[chatId] = photo
        }
        return latest
    }

    // ---------------------------------------------------------------- loading

    private fun loadJids() {
        if (!schema.hasColumn("jid", "_id")) return
        val split = schema.hasColumn("jid", "user") && schema.hasColumn("jid", "server")
        val raw = schema.hasColumn("jid", "raw_string")
        if (!split && !raw) return
        val sql = "SELECT _id AS id, " +
            (if (split) "user AS user, server AS server" else "NULL AS user, NULL AS server") + ", " +
            (if (raw) "raw_string AS raw" else "NULL AS raw") + " FROM jid"
        db.query(sql) { row ->
            val id = row.long("id") ?: return@query
            val jid = (if (split) Jid.of(row.string("user"), row.string("server")) else null) ?: Jid.parse(row.string("raw"))
            if (jid != null) jids[id] = jid
        }
    }

    private fun loadChats(): List<WaChat> {
        val result = ArrayList<WaChat>()
        fun add(id: Long, raw: String?, subject: String?, created: Long?, archived: Boolean, hidden: Boolean) {
            if (raw.isNullOrBlank() || raw == "-1" || raw in chatIdByRaw) return
            val jid = Jid.parse(raw)
            chatIdByRaw[raw] = id
            result += WaChat(
                id = id,
                jid = jid,
                phoneJid = null,
                lidDisplayName = null,
                kind = ChatKind.of(jid),
                subject = subject?.takeIf { it.isNotBlank() },
                createdTimestamp = created?.takeIf { it > 0L },
                archived = archived,
                hidden = hidden,
            )
        }
        if (schema.hasColumn("chat", "_id") && schema.hasColumn("chat", "jid_row_id") && schema.hasColumn("jid", "raw_string")) {
            val b = SelectBuilder(schema, "chat m")
            b.expr("m._id", "id")
            b.leftJoin("jid", "j", "j._id = m.jid_row_id", listOf("_id", "raw_string"))
            b.column("jid", "j", "raw_string", "raw")
            b.column("chat", "m", "subject", "subject")
            b.column("chat", "m", "created_timestamp", "created")
            b.column("chat", "m", "archived", "archived")
            b.column("chat", "m", "hidden", "hidden")
            db.query(b.build(where = "1", orderBy = "m._id")) { row ->
                val id = row.long("id") ?: return@query
                add(id, row.string("raw"), row.string("subject"), row.long("created"), row.bool("archived"), row.bool("hidden"))
            }
        } else if (schema.hasColumn("chat_list", "_id") && schema.hasColumn("chat_list", "key_remote_jid")) {
            val b = SelectBuilder(schema, "chat_list m")
            b.expr("m._id", "id")
            b.expr("m.key_remote_jid", "raw")
            b.column("chat_list", "m", "subject", "subject")
            b.column("chat_list", "m", "creation", "created")
            b.column("chat_list", "m", "archived", "archived")
            b.column("chat_list", "m", "hidden", "hidden")
            db.query(b.build(where = "1", orderBy = "m._id")) { row ->
                val id = row.long("id") ?: return@query
                add(id, row.string("raw"), row.string("subject"), row.long("created"), row.bool("archived"), row.bool("hidden"))
            }
        }
        // Conversations that only exist in the messages table get ids after the real ones.
        var nextId = (result.maxOfOrNull { it.id } ?: 0L) + 1L
        db.query("SELECT DISTINCT key_remote_jid AS raw FROM messages WHERE key_remote_jid <> '-1' ORDER BY key_remote_jid") { row ->
            val raw = row.string("raw") ?: return@query
            if (raw !in chatIdByRaw) add(nextId++, raw, null, null, archived = false, hidden = false)
        }
        return result
    }

    private fun loadExtras(fromId: Long, toId: Long): Extras {
        val extras = Extras()
        val range = listOf(fromId, toId)
        if (schema.hasColumn("messages_vcards", "message_row_id") && schema.hasColumn("messages_vcards", "vcard")) {
            val order = if (schema.hasColumn("messages_vcards", "_id")) " ORDER BY _id" else ""
            db.query(
                "SELECT message_row_id AS mid, vcard AS vcard FROM messages_vcards WHERE message_row_id BETWEEN ? AND ?$order",
                range,
            ) { row ->
                val mid = row.long("mid") ?: return@query
                val vcard = row.string("vcard") ?: return@query
                extras.vcards.getOrPut(mid) { ArrayList() } += vcard
            }
        }
        val participantTable = "message_system_chat_participant"
        if (jids.isNotEmpty() && schema.hasColumn(participantTable, "message_row_id") &&
            schema.hasColumn(participantTable, "user_jid_row_id")
        ) {
            db.query(
                "SELECT message_row_id AS mid, user_jid_row_id AS jid FROM $participantTable WHERE message_row_id BETWEEN ? AND ?",
                range,
            ) { row ->
                val mid = row.long("mid") ?: return@query
                val jid = row.long("jid") ?: return@query
                extras.participants.getOrPut(mid) { ArrayList() } += jid
            }
        }
        return extras
    }

    private fun buildMessageSql(): String {
        val t = "messages"
        val b = SelectBuilder(schema, "messages m")
        b.expr("m._id", "id")
        b.expr("m.key_remote_jid", "chat_raw")
        b.column(t, "m", "key_from_me", "from_me")
        b.column(t, "m", "key_id", "key_id")
        b.column(t, "m", "remote_resource", "sender_raw")
        b.column(t, "m", "status", "status")
        b.column(t, "m", "origin", "origin")
        b.column(t, "m", "timestamp", "ts")
        b.column(t, "m", "received_timestamp", "received_ts")
        // Older versions declared media_wa_type as TEXT.
        b.expr(if (schema.hasColumn(t, "media_wa_type")) "CAST(m.media_wa_type AS INTEGER)" else "NULL", "mtype")
        b.column(t, "m", "data", "text")
        b.column(t, "m", "starred", "starred")
        b.column(t, "m", "forwarded", "forwarded")
        b.column(t, "m", "edit_version", "edit_version")
        b.column(t, "m", "sort_id", "sort_id")
        b.column(t, "m", "media_size", "media_size")
        b.column(t, "m", "media_name", "media_name")
        b.column(t, "m", "media_caption", "media_caption")
        b.column(t, "m", "media_hash", "media_hash")
        b.column(t, "m", "media_duration", "media_duration")
        b.column(t, "m", "media_mime_type", "media_mime")
        b.column(t, "m", "latitude", "loc_lat")
        b.column(t, "m", "longitude", "loc_lon")

        val rowId = listOf("message_row_id")
        b.leftJoin("message_media", "mm", "mm.message_row_id = m._id", rowId)
        b.column("message_media", "mm", "file_path", "mm_path")
        b.column("message_media", "mm", "file_size", "mm_size")
        b.column("message_media", "mm", "mime_type", "mm_mime")
        b.column("message_media", "mm", "file_hash", "mm_hash")
        b.column("message_media", "mm", "width", "mm_width")
        b.column("message_media", "mm", "height", "mm_height")
        b.column("message_media", "mm", "gif_attribution", "gif_attribution")

        if (schema.hasColumn(t, "quoted_row_id")) {
            b.leftJoin("messages_quotes", "mq", "mq._id = m.quoted_row_id", listOf("_id"))
        }
        b.column("messages_quotes", "mq", "_id", "has_quote")
        b.column("messages_quotes", "mq", "key_id", "q_key")
        b.column("messages_quotes", "mq", "key_from_me", "q_from_me")
        b.column("messages_quotes", "mq", "remote_resource", "q_sender_raw")
        b.column("messages_quotes", "mq", "media_wa_type", "q_type")
        b.column("messages_quotes", "mq", "data", "q_text")
        b.column("messages_quotes", "mq", "media_caption", "q_caption")
        b.column("messages_quotes", "mq", "media_name", "q_media_name")

        b.leftJoin("message_system", "ms", "ms.message_row_id = m._id", rowId)
        b.column("message_system", "ms", "message_row_id", "has_system")
        b.column("message_system", "ms", "action_type", "sys_action")
        b.leftJoin("message_system_number_change", "msn", "msn.message_row_id = m._id", rowId)
        b.column("message_system_number_change", "msn", "old_jid_row_id", "sys_old_jid")
        b.column("message_system_number_change", "msn", "new_jid_row_id", "sys_new_jid")

        b.leftJoin("message_location", "ml", "ml.message_row_id = m._id", rowId)
        b.column("message_location", "ml", "place_name", "loc_name")
        b.column("message_location", "ml", "place_address", "loc_address")
        b.column("message_location", "ml", "live_location_share_duration", "loc_live")

        b.leftJoin("missed_call_logs", "mcl", "mcl.message_row_id = m._id", rowId)
        b.column("missed_call_logs", "mcl", "message_row_id", "has_call")
        b.column("missed_call_logs", "mcl", "video_call", "call_video")

        return b.build(where = "m._id > ? AND m._id <= ? AND m.key_remote_jid <> '-1'", orderBy = "m._id")
    }

    // ---------------------------------------------------------------- mapping

    private fun buildMessage(row: SqlRow, extras: Extras): WaMessage? {
        val id = row.long("id") ?: return null
        val chat = row.string("chat_raw")?.let { chatIdByRaw[it] }?.let { chatsById[it] } ?: return null
        val isGroup = chat.kind == ChatKind.GROUP
        val fromMe = row.bool("from_me")
        val rawType = row.int("mtype")
        val status = row.int("status")
        val text = row.string("text")
        val path = row.string("mm_path")?.takeIf { it.isNotBlank() }
        val mediaName = row.string("media_name")?.takeIf { it.isNotBlank() }
        val hasCall = row.long("has_call") != null
        val deletedLegacy = row.int("edit_version") == EDIT_VERSION_DELETED &&
            ((fromMe && status == STATUS_DELETED_OUTGOING) || (!fromMe && status == STATUS_DELETED_INCOMING))
        val kind = when {
            deletedLegacy -> MessageKind.DELETED
            hasCall -> MessageKind.CALL
            status == STATUS_SYSTEM -> MessageKind.SYSTEM
            else -> MessageClassifier.classify(
                MessageClassifier.Input(
                    rawType = rawType,
                    isGroupChat = isGroup,
                    systemAction = row.int("sys_action"),
                    hasSystemRow = row.long("has_system") != null,
                    revoked = false,
                    hasCallLog = false,
                    origin = row.int("origin"),
                    filePath = path,
                    mediaName = mediaName,
                    gifAttribution = row.int("gif_attribution"),
                    liveLocationDuration = row.long("loc_live"),
                    text = text,
                ),
            )
        }
        val deleted = kind == MessageKind.DELETED
        val sender = if (fromMe || !isGroup) null else Jid.parse(row.string("sender_raw"))

        val media = if (kind.hasMediaFile) {
            WaMedia(
                filePath = path,
                fileSize = positive(row.long("mm_size")) ?: positive(row.long("media_size")),
                mimeType = (row.string("mm_mime") ?: row.string("media_mime"))?.takeIf { it.isNotBlank() },
                mediaName = mediaName,
                fileHash = (row.string("mm_hash") ?: row.string("media_hash"))?.takeIf { it.isNotBlank() },
                durationSeconds = row.int("media_duration")?.takeIf { it > 0 },
                width = row.int("mm_width")?.takeIf { it > 0 },
                height = row.int("mm_height")?.takeIf { it > 0 },
                pageCount = null,
            )
        } else {
            null
        }

        var vcards: List<String> = emptyList()
        val body: String? = when {
            deleted || kind == MessageKind.SYSTEM -> null
            kind.hasMediaFile -> row.string("media_caption")?.takeIf { it.isNotBlank() } ?: text?.takeIf { it.isNotBlank() }
            kind == MessageKind.CONTACT -> {
                // Old versions stored the vCard itself in `data` and the display name in `media_name`.
                val dataIsVcard = text != null && text.trimStart().startsWith("BEGIN:VCARD", ignoreCase = true)
                vcards = extras.vcards[id].orEmpty().ifEmpty { if (dataIsVcard) listOfNotNull(text) else emptyList() }
                if (dataIsVcard) mediaName else text ?: mediaName
            }
            else -> text
        }

        val quote = if (!deleted && row.long("has_quote") != null) {
            val quotedFromMe = row.bool("q_from_me")
            val quotedText = row.string("q_text")?.takeIf { it.isNotBlank() }
                ?: row.string("q_caption")?.takeIf { it.isNotBlank() }
            val quotedName = row.string("q_media_name")?.takeIf { it.isNotBlank() }
            WaQuote(
                keyId = row.string("q_key"),
                fromMe = quotedFromMe,
                sender = if (quotedFromMe || !isGroup) null else Jid.parse(row.string("q_sender_raw")),
                senderLidName = null,
                kind = MessageClassifier.classify(
                    MessageClassifier.Input(
                        rawType = row.int("q_type"),
                        isGroupChat = isGroup,
                        systemAction = null,
                        hasSystemRow = false,
                        revoked = false,
                        hasCallLog = false,
                        origin = null,
                        filePath = quotedName,
                        mediaName = null,
                        gifAttribution = null,
                        liveLocationDuration = null,
                        text = quotedText,
                    ),
                ),
                text = quotedText ?: quotedName,
            )
        } else {
            null
        }

        val system = if (kind == MessageKind.SYSTEM) {
            val participants = extras.participants[id].orEmpty().mapNotNull { jids[it] }
            WaSystemEvent(
                action = if (row.long("has_system") != null) row.int("sys_action") else null,
                actor = if (fromMe) null else Jid.parse(row.string("sender_raw")),
                actorLidName = null,
                actorIsMe = fromMe,
                participants = participants,
                participantLidNames = participants.map { null },
                text = text,
                oldValue = null,
                ephemeralSeconds = null,
                blocked = null,
                numberChangeOld = row.long("sys_old_jid")?.let { jids[it] },
                numberChangeNew = row.long("sys_new_jid")?.let { jids[it] },
                deviceChange = false,
                verifiedBusinessName = null,
            )
        } else {
            null
        }

        val location = if (kind == MessageKind.LOCATION || kind == MessageKind.LIVE_LOCATION) {
            WaLocation(row.double("loc_lat"), row.double("loc_lon"), row.string("loc_name"), row.string("loc_address"))
        } else {
            null
        }

        // Only missed calls were linked to messages in this schema.
        val call = if (kind == MessageKind.CALL) WaCall(video = row.bool("call_video"), durationSeconds = 0, fromMe = false) else null

        return WaMessage(
            id = id,
            chatId = chat.id,
            sortKey = positive(row.long("sort_id")) ?: id,
            keyId = row.string("key_id"),
            fromMe = fromMe,
            sender = sender,
            senderLidName = null,
            timestamp = positive(row.long("ts")) ?: positive(row.long("received_ts")) ?: 0L,
            rawType = rawType,
            kind = kind,
            status = status,
            text = body,
            starred = row.bool("starred"),
            forwarded = row.bool("forwarded"),
            edited = false,
            viewOnce = MessageClassifier.isViewOnce(rawType, false),
            deletedByAdmin = rawType == MessageClassifier.TYPE_ADMIN_REVOKED,
            media = media,
            quote = quote,
            location = location,
            link = null,
            call = call,
            system = system,
            vcards = vcards,
            pollOptions = emptyList(),
            reactions = emptyList(),
        )
    }

    private companion object {
        /** `status` of service messages (group changes, security notices…). */
        private const val STATUS_SYSTEM = 6

        /** `edit_version` WhatsApp used for "This message was deleted". */
        private const val EDIT_VERSION_DELETED = 7
        private const val STATUS_DELETED_OUTGOING = 5
        private const val STATUS_DELETED_INCOMING = 0

        private fun positive(value: Long?): Long? = value?.takeIf { it > 0L }
    }
}
