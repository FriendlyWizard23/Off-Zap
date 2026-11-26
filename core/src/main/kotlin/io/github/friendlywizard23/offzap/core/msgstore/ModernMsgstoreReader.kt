package io.github.friendlywizard23.offzap.core.msgstore

import io.github.friendlywizard23.offzap.core.crypto.FileSignatures
import io.github.friendlywizard23.offzap.core.db.SqlRow
import io.github.friendlywizard23.offzap.core.db.SqlSchema
import io.github.friendlywizard23.offzap.core.db.SqlSource
import io.github.friendlywizard23.offzap.core.db.queryLong

/**
 * Reader for the schema WhatsApp has used since 2021–2022: `message`, `chat`, `jid` and the
 * `message_*` side tables keyed by `message_row_id`. See docs/FORMAT_NOTES.md.
 */
internal class ModernMsgstoreReader(
    private val db: SqlSource,
    schemaAtOpen: SqlSchema,
    options: MsgstoreReader.Options,
) : MsgstoreReader {

    private class Resolved(val jid: Jid?, val lidName: String?)

    private class Extras {
        val vcards = HashMap<Long, MutableList<String>>()
        val pollOptions = HashMap<Long, MutableList<WaPollOption>>()
        val participants = HashMap<Long, MutableList<Long>>()
        val reactions = HashMap<Long, MutableList<WaReaction>>()
    }

    private val jids = HashMap<Long, Jid>()
    private val lidToPhone = HashMap<Long, Long>()
    private val lidNames = HashMap<Long, String>()
    private val chatIdByJidRow = HashMap<Long, Long>()
    private val schema: SqlSchema
    private val hiddenTableReady: Boolean
    private val chatList: List<WaChat>
    private val chatsById: Map<Long, WaChat>
    private val rangeSql: String
    private val messageSql: String
    override val info: MsgstoreInfo

    init {
        var hidden = false
        if (options.prepareWorkingCopy) {
            createHelperIndexes(schemaAtOpen)
            if (!options.includeCleared) hidden = createHiddenTable(schemaAtOpen)
        }
        schema = if (options.prepareWorkingCopy) schemaAtOpen.refresh() else schemaAtOpen
        hiddenTableReady = hidden
        loadJids()
        chatList = loadChats()
        chatsById = chatList.associateBy { it.id }
        rangeSql = buildRangeSql()
        messageSql = buildMessageSql()
        val total = db.queryLong("SELECT COUNT(*) AS n FROM message", column = "n") ?: 0L
        val hiddenCount = if (hidden) db.queryLong("SELECT COUNT(*) AS n FROM $HIDDEN_TABLE", column = "n") ?: 0L else 0L
        info = MsgstoreInfo(MsgstoreInfo.Schema.MODERN, chatList.size, total - hiddenCount, hiddenCount)
    }

    override fun chats(): List<WaChat> = chatList

    override fun phoneJids(): List<Jid> = jids.values.filter { it.phoneDigits != null }

    override fun participants(): List<WaParticipant> {
        val table = "group_participant_user"
        if (!schema.hasColumn(table, "group_jid_row_id") || !schema.hasColumn(table, "user_jid_row_id")) return emptyList()
        val result = ArrayList<WaParticipant>()
        val seen = HashSet<String>()
        db.query("SELECT group_jid_row_id AS g, user_jid_row_id AS u FROM $table") { row ->
            val chatId = row.long("g")?.let { chatIdByJidRow[it] } ?: return@query
            val resolved = resolve(row.long("u"))
            val jid = resolved.jid ?: return@query
            if (jid.user.isEmpty()) return@query
            if (seen.add("$chatId|${jid.raw}")) result += WaParticipant(chatId, jid, resolved.lidName)
        }
        return result
    }

    override fun messageBatch(afterId: Long, limit: Int): MessageBatch? {
        val lastId = db.queryLong(rangeSql, listOf(afterId, limit.toLong()), "n") ?: return null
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
        if (!schema.hasColumn("message_thumbnail", "thumbnail")) return null
        var result: ByteArray? = null
        db.query("SELECT thumbnail AS t FROM message_thumbnail WHERE message_row_id = ?", listOf(messageId)) { row ->
            result = row.blob("t")
        }
        return result?.takeIf { it.isNotEmpty() }
    }

    override fun groupPhotos(): Map<Long, ByteArray> {
        val table = "message_system_photo_change"
        if (!schema.hasColumn(table, "new_photo") || !schema.hasColumn(table, "message_row_id")) return emptyMap()
        val latest = HashMap<Long, Pair<Long, ByteArray>>()
        db.query(
            "SELECT m.chat_row_id AS chat_id, m._id AS mid, p.new_photo AS photo FROM $table p " +
                "JOIN message m ON m._id = p.message_row_id WHERE p.new_photo IS NOT NULL ORDER BY m._id",
        ) { row ->
            val chatId = row.long("chat_id") ?: return@query
            val photo = row.blob("photo") ?: return@query
            if (!FileSignatures.isImage(photo)) return@query
            latest[chatId] = (row.long("mid") ?: 0L) to photo
        }
        if (latest.isNotEmpty() && schema.hasColumn("message_system", "action_type")) {
            // A later "group icon deleted" event means the group had no picture afterwards.
            db.query(
                "SELECT m.chat_row_id AS chat_id, MAX(m._id) AS mid FROM message m " +
                    "JOIN message_system s ON s.message_row_id = m._id " +
                    "WHERE s.action_type = $ACTION_ICON_DELETED GROUP BY m.chat_row_id",
            ) { row ->
                val chatId = row.long("chat_id") ?: return@query
                val deletedAt = row.long("mid") ?: return@query
                val current = latest[chatId] ?: return@query
                if (deletedAt > current.first) latest.remove(chatId)
            }
        }
        return latest.mapValues { it.value.second }
    }

    // ---------------------------------------------------------------- loading

    private fun loadJids() {
        db.query("SELECT _id AS id, user AS user, server AS server FROM jid") { row ->
            val id = row.long("id") ?: return@query
            Jid.of(row.string("user"), row.string("server"))?.let { jids[id] = it }
        }
        if (schema.hasColumn("jid_map", "lid_row_id") && schema.hasColumn("jid_map", "jid_row_id")) {
            db.query("SELECT lid_row_id AS lid, jid_row_id AS jid FROM jid_map") { row ->
                val lid = row.long("lid") ?: return@query
                val jid = row.long("jid") ?: return@query
                lidToPhone[lid] = jid
            }
        }
        if (schema.hasColumn("lid_display_name", "lid_row_id") && schema.hasColumn("lid_display_name", "display_name")) {
            db.query("SELECT lid_row_id AS lid, display_name AS name FROM lid_display_name") { row ->
                val lid = row.long("lid") ?: return@query
                val name = row.string("name")?.trim()
                if (!name.isNullOrEmpty()) lidNames[lid] = name
            }
        }
    }

    private fun resolve(rowId: Long?): Resolved {
        if (rowId == null || rowId <= 0L) return UNRESOLVED
        val jid = jids[rowId] ?: return UNRESOLVED
        if (!jid.isLid) return Resolved(jid, null)
        val phone = lidToPhone[rowId]?.let { jids[it] }
        return Resolved(phone ?: jid, lidNames[rowId])
    }

    private fun loadChats(): List<WaChat> {
        val b = SelectBuilder(schema, "chat m")
        b.expr("m._id", "id")
        // Same rule as WhatsApp's own chat_view.
        val jidExpr = if (schema.hasColumn("chat", "account_jid_row_id")) {
            "COALESCE(m.account_jid_row_id, m.jid_row_id)"
        } else {
            "m.jid_row_id"
        }
        b.expr(jidExpr, "jid_row")
        b.column("chat", "m", "jid_row_id", "original_jid_row")
        b.column("chat", "m", "subject", "subject")
        b.column("chat", "m", "created_timestamp", "created")
        b.column("chat", "m", "archived", "archived")
        b.column("chat", "m", "hidden", "hidden")
        val result = ArrayList<WaChat>()
        db.query(b.build(where = "1", orderBy = "m._id")) { row ->
            val id = row.long("id") ?: return@query
            val jidRow = row.long("jid_row")
            val raw = jidRow?.let { jids[it] }
            val resolved = resolve(jidRow)
            jidRow?.let { chatIdByJidRow[it] = id }
            row.long("original_jid_row")?.let { if (it !in chatIdByJidRow) chatIdByJidRow[it] = id }
            result += WaChat(
                id = id,
                jid = raw,
                phoneJid = if (raw?.isLid == true) resolved.jid?.takeIf { !it.isLid } else null,
                lidDisplayName = resolved.lidName,
                kind = ChatKind.of(raw),
                subject = row.string("subject")?.takeIf { it.isNotBlank() },
                createdTimestamp = row.long("created")?.takeIf { it > 0L },
                archived = row.bool("archived"),
                hidden = row.bool("hidden"),
            )
        }
        return result
    }

    private fun loadExtras(fromId: Long, toId: Long): Extras {
        val extras = Extras()
        val range = listOf(fromId, toId)
        if (schema.hasColumn("message_vcard", "message_row_id") && schema.hasColumn("message_vcard", "vcard")) {
            db.query(
                "SELECT message_row_id AS mid, vcard AS vcard FROM message_vcard " +
                    "WHERE message_row_id BETWEEN ? AND ?${orderByRowId("message_vcard")}",
                range,
            ) { row ->
                val mid = row.long("mid") ?: return@query
                val vcard = row.string("vcard") ?: return@query
                extras.vcards.getOrPut(mid) { ArrayList() } += vcard
            }
        }
        if (schema.hasColumn("message_poll_option", "message_row_id") && schema.hasColumn("message_poll_option", "option_name")) {
            val votes = if (schema.hasColumn("message_poll_option", "vote_total")) "vote_total" else "0"
            db.query(
                "SELECT message_row_id AS mid, option_name AS name, $votes AS votes FROM message_poll_option " +
                    "WHERE message_row_id BETWEEN ? AND ?${orderByRowId("message_poll_option")}",
                range,
            ) { row ->
                val mid = row.long("mid") ?: return@query
                val name = row.string("name") ?: return@query
                extras.pollOptions.getOrPut(mid) { ArrayList() } += WaPollOption(name, row.int("votes") ?: 0)
            }
        }
        val participantTable = "message_system_chat_participant"
        if (schema.hasColumn(participantTable, "message_row_id") && schema.hasColumn(participantTable, "user_jid_row_id")) {
            db.query(
                "SELECT message_row_id AS mid, user_jid_row_id AS jid FROM $participantTable " +
                    "WHERE message_row_id BETWEEN ? AND ?",
                range,
            ) { row ->
                val mid = row.long("mid") ?: return@query
                val jid = row.long("jid") ?: return@query
                extras.participants.getOrPut(mid) { ArrayList() } += jid
            }
        }
        if (schema.hasColumn("message_add_on", "parent_message_row_id") && schema.hasColumn("message_add_on", "_id") &&
            schema.hasColumn("message_add_on_reaction", "message_add_on_row_id") &&
            schema.hasColumn("message_add_on_reaction", "reaction")
        ) {
            val ts = when {
                schema.hasColumn("message_add_on_reaction", "sender_timestamp") -> "r.sender_timestamp"
                schema.hasColumn("message_add_on", "timestamp") -> "a.timestamp"
                else -> "NULL"
            }
            val fromMe = if (schema.hasColumn("message_add_on", "from_me")) "a.from_me" else "0"
            val sender = if (schema.hasColumn("message_add_on", "sender_jid_row_id")) "a.sender_jid_row_id" else "NULL"
            db.query(
                "SELECT a.parent_message_row_id AS mid, $fromMe AS from_me, $sender AS sender, " +
                    "r.reaction AS emoji, $ts AS ts FROM message_add_on a " +
                    "JOIN message_add_on_reaction r ON r.message_add_on_row_id = a._id " +
                    "WHERE a.parent_message_row_id BETWEEN ? AND ? ORDER BY a._id",
                range,
            ) { row ->
                val mid = row.long("mid") ?: return@query
                val fromMeReaction = row.bool("from_me")
                val resolved = if (fromMeReaction) UNRESOLVED else resolve(row.long("sender"))
                extras.reactions.getOrPut(mid) { ArrayList() } +=
                    WaReaction(fromMeReaction, resolved.jid, row.string("emoji").orEmpty(), row.long("ts"))
            }
        }
        return extras
    }

    private fun orderByRowId(table: String): String =
        if (schema.hasColumn(table, "_id")) " ORDER BY _id" else ""

    // ---------------------------------------------------------------- SQL

    private fun hiddenJoin(): String =
        if (hiddenTableReady) " LEFT JOIN $HIDDEN_TABLE hid ON hid._id = m._id" else ""

    private fun hiddenWhere(): String = if (hiddenTableReady) " AND hid._id IS NULL" else ""

    private fun buildRangeSql(): String =
        "SELECT MAX(id) AS n FROM (SELECT m._id AS id FROM message m${hiddenJoin()} " +
            "WHERE m._id > ?${hiddenWhere()} ORDER BY m._id LIMIT ?)"

    private fun buildMessageSql(): String {
        val b = SelectBuilder(schema, "message m")
        b.expr("m._id", "id")
        b.expr("m.chat_row_id", "chat_id")
        b.column("message", "m", "from_me", "from_me")
        b.column("message", "m", "key_id", "key_id")
        b.column("message", "m", "sender_jid_row_id", "sender_row")
        b.column("message", "m", "status", "status")
        b.column("message", "m", "origin", "origin")
        b.column("message", "m", "timestamp", "ts")
        b.column("message", "m", "received_timestamp", "received_ts")
        b.column("message", "m", "message_type", "mtype")
        b.column("message", "m", "text_data", "text")
        b.column("message", "m", "starred", "starred")
        b.column("message", "m", "sort_id", "sort_id")

        val rowId = listOf("message_row_id")
        b.leftJoin("message_media", "mm", "mm.message_row_id = m._id", rowId)
        b.column("message_media", "mm", "message_row_id", "has_media")
        b.column("message_media", "mm", "file_path", "media_path")
        b.column("message_media", "mm", "file_size", "media_size")
        b.column("message_media", "mm", "file_length", "media_length")
        b.column("message_media", "mm", "mime_type", "media_mime")
        b.column("message_media", "mm", "media_name", "media_name")
        b.column("message_media", "mm", "file_hash", "media_hash")
        b.column("message_media", "mm", "media_duration", "media_duration")
        b.column("message_media", "mm", "width", "media_width")
        b.column("message_media", "mm", "height", "media_height")
        b.column("message_media", "mm", "page_count", "media_pages")
        b.column("message_media", "mm", "media_caption", "media_caption")
        b.column("message_media", "mm", "gif_attribution", "gif_attribution")

        b.leftJoin("message_quoted", "mq", "mq.message_row_id = m._id", rowId)
        b.column("message_quoted", "mq", "message_row_id", "has_quote")
        b.column("message_quoted", "mq", "key_id", "q_key")
        b.column("message_quoted", "mq", "from_me", "q_from_me")
        b.column("message_quoted", "mq", "sender_jid_row_id", "q_sender")
        b.column("message_quoted", "mq", "message_type", "q_type")
        b.column("message_quoted", "mq", "text_data", "q_text")
        b.leftJoin("message_quoted_media", "mqm", "mqm.message_row_id = m._id", rowId)
        b.column("message_quoted_media", "mqm", "media_name", "q_media_name")
        b.column("message_quoted_media", "mqm", "media_caption", "q_caption")

        b.leftJoin("message_system", "ms", "ms.message_row_id = m._id", rowId)
        b.column("message_system", "ms", "message_row_id", "has_system")
        b.column("message_system", "ms", "action_type", "sys_action")
        b.leftJoin("message_system_value_change", "msv", "msv.message_row_id = m._id", rowId)
        b.column("message_system_value_change", "msv", "old_data", "sys_old")
        b.leftJoin("message_system_number_change", "msn", "msn.message_row_id = m._id", rowId)
        b.column("message_system_number_change", "msn", "old_jid_row_id", "sys_old_jid")
        b.column("message_system_number_change", "msn", "new_jid_row_id", "sys_new_jid")
        b.leftJoin("message_system_block_contact", "msb", "msb.message_row_id = m._id", rowId)
        b.column("message_system_block_contact", "msb", "is_blocked", "sys_blocked")
        b.leftJoin("message_system_device_change", "msd", "msd.message_row_id = m._id", rowId)
        b.column("message_system_device_change", "msd", "message_row_id", "sys_device")
        b.leftJoin("message_system_initial_privacy_provider", "msp", "msp.message_row_id = m._id", rowId)
        b.column("message_system_initial_privacy_provider", "msp", "verified_biz_name", "sys_biz")
        b.leftJoin("message_ephemeral_setting", "mes", "mes.message_row_id = m._id", rowId)
        b.column("message_ephemeral_setting", "mes", "setting_duration", "sys_ephemeral")

        b.leftJoin("message_location", "ml", "ml.message_row_id = m._id", rowId)
        b.column("message_location", "ml", "latitude", "loc_lat")
        b.column("message_location", "ml", "longitude", "loc_lon")
        b.column("message_location", "ml", "place_name", "loc_name")
        b.column("message_location", "ml", "place_address", "loc_address")
        b.column("message_location", "ml", "live_location_share_duration", "loc_live")

        b.leftJoin("message_text", "mt", "mt.message_row_id = m._id", rowId)
        b.column("message_text", "mt", "page_title", "link_title")
        b.column("message_text", "mt", "description", "link_desc")
        b.column("message_text", "mt", "url", "link_url")

        b.leftJoin("message_revoked", "mr", "mr.message_row_id = m._id", rowId)
        b.column("message_revoked", "mr", "message_row_id", "has_revoked")
        b.leftJoin("message_forwarded", "mf", "mf.message_row_id = m._id", rowId)
        b.column("message_forwarded", "mf", "message_row_id", "has_forwarded")
        b.leftJoin("message_edit_info", "mei", "mei.message_row_id = m._id", rowId)
        b.column("message_edit_info", "mei", "message_row_id", "has_edit")
        b.leftJoin("message_view_once_media", "mvo", "mvo.message_row_id = m._id", rowId)
        b.column("message_view_once_media", "mvo", "message_row_id", "has_view_once")

        b.leftJoin("message_call_log", "mcl", "mcl.message_row_id = m._id", listOf("message_row_id", "call_log_row_id"))
        b.column("message_call_log", "mcl", "message_row_id", "has_call")
        if (b.isJoined("mcl")) b.leftJoin("call_log", "cl", "cl._id = mcl.call_log_row_id", listOf("_id"))
        b.column("call_log", "cl", "video_call", "call_video")
        b.column("call_log", "cl", "duration", "call_duration")
        b.column("call_log", "cl", "from_me", "call_from_me")

        if (hiddenTableReady) b.leftJoin(HIDDEN_TABLE, "hid", "hid._id = m._id", listOf("_id"))
        return b.build(where = "m._id > ? AND m._id <= ?${hiddenWhere()}", orderBy = "m._id")
    }

    // ---------------------------------------------------------------- mapping

    private fun buildMessage(row: SqlRow, extras: Extras): WaMessage? {
        val id = row.long("id") ?: return null
        val chat = row.long("chat_id")?.let { chatsById[it] } ?: return null
        val isGroup = chat.kind == ChatKind.GROUP
        val fromMe = row.bool("from_me")
        val rawType = row.int("mtype")
        val text = row.string("text")
        val mediaPath = row.string("media_path")?.takeIf { it.isNotBlank() }
        val mediaName = row.string("media_name")?.takeIf { it.isNotBlank() }
        val hasSystemRow = row.long("has_system") != null
        val systemAction = row.int("sys_action")
        val kind = MessageClassifier.classify(
            MessageClassifier.Input(
                rawType = rawType,
                isGroupChat = isGroup,
                systemAction = systemAction,
                hasSystemRow = hasSystemRow,
                revoked = row.long("has_revoked") != null,
                hasCallLog = row.long("has_call") != null,
                origin = row.int("origin"),
                filePath = mediaPath,
                mediaName = mediaName,
                gifAttribution = row.int("gif_attribution"),
                liveLocationDuration = row.long("loc_live"),
                text = text,
            ),
        )
        val sender = if (fromMe) UNRESOLVED else resolve(row.long("sender_row"))
        val deleted = kind == MessageKind.DELETED

        val media = if (!deleted && row.long("has_media") != null) {
            WaMedia(
                filePath = mediaPath,
                fileSize = positive(row.long("media_size")) ?: positive(row.long("media_length")),
                mimeType = row.string("media_mime")?.takeIf { it.isNotBlank() },
                mediaName = mediaName,
                fileHash = row.string("media_hash")?.takeIf { it.isNotBlank() },
                durationSeconds = row.int("media_duration")?.takeIf { it > 0 },
                width = row.int("media_width")?.takeIf { it > 0 },
                height = row.int("media_height")?.takeIf { it > 0 },
                pageCount = row.int("media_pages")?.takeIf { it > 0 },
            )
        } else {
            null
        }

        val body = when {
            deleted || kind == MessageKind.SYSTEM -> null
            kind.hasMediaFile -> text?.takeIf { it.isNotBlank() } ?: row.string("media_caption")?.takeIf { it.isNotBlank() }
            else -> text
        }

        val quote = if (!deleted && row.long("has_quote") != null) {
            val quotedFromMe = row.bool("q_from_me")
            val quotedSender = if (quotedFromMe) UNRESOLVED else resolve(row.long("q_sender"))
            val quotedMediaName = row.string("q_media_name")?.takeIf { it.isNotBlank() }
            val quotedText = row.string("q_text")?.takeIf { it.isNotBlank() }
                ?: row.string("q_caption")?.takeIf { it.isNotBlank() }
            WaQuote(
                keyId = row.string("q_key"),
                fromMe = quotedFromMe,
                sender = quotedSender.jid,
                senderLidName = quotedSender.lidName,
                kind = MessageClassifier.classify(
                    MessageClassifier.Input(
                        rawType = row.int("q_type"),
                        isGroupChat = isGroup,
                        systemAction = null,
                        hasSystemRow = false,
                        revoked = false,
                        hasCallLog = false,
                        origin = null,
                        filePath = quotedMediaName,
                        mediaName = null,
                        gifAttribution = null,
                        liveLocationDuration = null,
                        text = quotedText,
                    ),
                ),
                text = quotedText ?: quotedMediaName,
            )
        } else {
            null
        }

        val system = if (kind == MessageKind.SYSTEM) {
            val actor = if (fromMe) UNRESOLVED else sender
            val participants = extras.participants[id].orEmpty().map { resolve(it) }.filter { it.jid != null }
            WaSystemEvent(
                action = if (hasSystemRow) systemAction else null,
                actor = actor.jid,
                actorLidName = actor.lidName,
                actorIsMe = fromMe,
                participants = participants.map { it.jid!! },
                participantLidNames = participants.map { it.lidName },
                text = text,
                oldValue = row.string("sys_old"),
                ephemeralSeconds = row.long("sys_ephemeral"),
                blocked = row.long("sys_blocked")?.let { it != 0L },
                numberChangeOld = resolve(row.long("sys_old_jid")).jid,
                numberChangeNew = resolve(row.long("sys_new_jid")).jid,
                deviceChange = row.long("sys_device") != null,
                verifiedBusinessName = row.string("sys_biz")?.takeIf { it.isNotBlank() },
            )
        } else {
            null
        }

        val location = if (kind == MessageKind.LOCATION || kind == MessageKind.LIVE_LOCATION) {
            WaLocation(row.double("loc_lat"), row.double("loc_lon"), row.string("loc_name"), row.string("loc_address"))
        } else {
            null
        }

        val link = if (kind == MessageKind.TEXT) {
            val title = row.string("link_title")?.takeIf { it.isNotBlank() }
            val description = row.string("link_desc")?.takeIf { it.isNotBlank() }
            val url = row.string("link_url")?.takeIf { it.isNotBlank() }
            if (title != null || description != null || url != null) WaLinkPreview(title, description, url) else null
        } else {
            null
        }

        val call = if (kind == MessageKind.CALL) {
            WaCall(
                video = row.bool("call_video"),
                durationSeconds = row.int("call_duration")?.coerceAtLeast(0) ?: 0,
                fromMe = row.long("call_from_me")?.let { it != 0L } ?: fromMe,
            )
        } else {
            null
        }

        val timestamp = positive(row.long("ts")) ?: positive(row.long("received_ts")) ?: 0L
        return WaMessage(
            id = id,
            chatId = chat.id,
            sortKey = positive(row.long("sort_id")) ?: id,
            keyId = row.string("key_id"),
            fromMe = fromMe,
            sender = sender.jid,
            senderLidName = sender.lidName,
            timestamp = timestamp,
            rawType = rawType,
            kind = kind,
            status = row.int("status"),
            text = body,
            starred = row.bool("starred"),
            forwarded = row.long("has_forwarded") != null,
            edited = row.long("has_edit") != null,
            viewOnce = MessageClassifier.isViewOnce(rawType, row.long("has_view_once") != null),
            deletedByAdmin = rawType == MessageClassifier.TYPE_ADMIN_REVOKED,
            media = media,
            quote = quote,
            location = location,
            link = link,
            call = call,
            system = system,
            vcards = if (deleted) emptyList() else extras.vcards[id].orEmpty(),
            pollOptions = if (deleted) emptyList() else extras.pollOptions[id].orEmpty(),
            reactions = latestReactions(extras.reactions[id].orEmpty()),
        )
    }

    // ---------------------------------------------------------------- working copy

    private fun createHelperIndexes(schema: SqlSchema) {
        val wanted = listOf(
            "message_system_chat_participant" to "message_row_id",
            "message_vcard" to "message_row_id",
            "message_poll_option" to "message_row_id",
            "message_add_on" to "parent_message_row_id",
        )
        for ((table, column) in wanted) {
            if (!schema.hasColumn(table, column)) continue
            runCatching { db.execute("CREATE INDEX IF NOT EXISTS offzap_${table}_$column ON $table($column)") }
        }
    }

    /**
     * Messages of chats the user cleared or deleted can linger in the database until WhatsApp
     * finishes a background job. WhatsApp hides them through `available_message_view`; the
     * same view is used here so the archive shows what WhatsApp showed.
     */
    private fun createHiddenTable(schema: SqlSchema): Boolean {
        if (!schema.hasView("available_message_view") || !schema.hasTable("deleted_chat_job")) return false
        val jobs = db.queryLong("SELECT COUNT(*) AS n FROM deleted_chat_job", column = "n") ?: 0L
        if (jobs == 0L) return false
        return try {
            db.execute("DROP TABLE IF EXISTS $HIDDEN_TABLE")
            db.execute("CREATE TABLE $HIDDEN_TABLE (_id INTEGER PRIMARY KEY)")
            db.execute(
                "INSERT INTO $HIDDEN_TABLE (_id) SELECT m._id FROM message m " +
                    "WHERE m._id NOT IN (SELECT v._id FROM available_message_view v)",
            )
            true
        } catch (e: Exception) {
            runCatching { db.execute("DROP TABLE IF EXISTS $HIDDEN_TABLE") }
            false
        }
    }

    private companion object {
        private const val HIDDEN_TABLE = "offzap_hidden_message"
        private const val ACTION_ICON_DELETED = 7
        private val UNRESOLVED = Resolved(null, null)

        private fun positive(value: Long?): Long? = value?.takeIf { it > 0L }
    }
}
