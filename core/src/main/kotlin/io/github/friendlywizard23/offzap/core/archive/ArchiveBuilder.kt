package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.contacts.NameResolver
import io.github.friendlywizard23.offzap.core.media.MediaIndex
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.Jid
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import io.github.friendlywizard23.offzap.core.msgstore.MsgstoreReader
import io.github.friendlywizard23.offzap.core.msgstore.NameLookup
import io.github.friendlywizard23.offzap.core.msgstore.SystemEventFormatter
import io.github.friendlywizard23.offzap.core.msgstore.WaChat
import io.github.friendlywizard23.offzap.core.msgstore.WaMedia
import io.github.friendlywizard23.offzap.core.msgstore.WaMessage

/** Progress of [ArchiveBuilder.build]. */
class BuildProgress(
    /** Message rows read so far, out of [totalRows]. */
    val rows: Long,
    val totalRows: Long,
    val mediaFiles: Int,
    val mediaBytes: Long,
)

/**
 * Turns the content of a WhatsApp database into the rows of an Off-Zap archive: resolves names
 * with the contacts CSV, formats service messages, copies media files and computes what the
 * chat list shows. Everything is resolved once here, so the archive no longer depends on the
 * original database, the contacts file or the media folder.
 *
 * Rows are handed to [sink] in this order: participants, messages (in batches), group
 * pictures, chats.
 */
class ArchiveBuilder(
    private val reader: MsgstoreReader,
    private val names: NameResolver,
    /** Null when no media folder was provided: every media file is then reported missing. */
    private val media: MediaArchiver?,
    private val sink: ArchiveSink,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
) {
    private class ChatTitle(val title: String, val fromContacts: Boolean, val phone: String?)

    private class ChatStats {
        var messages = 0
        var content = 0
        var media = 0
        var last: ArchiveMessage? = null
    }

    private val nameCache = HashMap<String, String>()
    private val lookup = NameLookup { jid, lidName -> name(jid, lidName) }
    private val people = HashMap<String, Jid>()
    private val stats = HashMap<Long, ChatStats>()
    private var mediaExpected = 0
    private var mediaVerified = 0
    private var mediaUnverified = 0
    private var mediaMismatched = 0
    private var mediaMissing = 0
    private var visibleMessages = 0L
    private var hiddenEvents = 0L
    private var skipped = 0L
    private var firstAt: Long? = null
    private var lastAt: Long? = null

    /**
     * Builds the archive. Call once.
     * @throws ImportCancelledException when [cancelled] returns true
     * @throws MediaStorageException when a media file cannot be written into the archive
     */
    fun build(progress: (BuildProgress) -> Unit = {}, cancelled: () -> Boolean = { false }): ImportReport {
        val chats = reader.chats()
        val chatsById = HashMap<Long, WaChat>()
        val titles = HashMap<Long, ChatTitle>()
        for (chat in chats) {
            chatsById[chat.id] = chat
            titles[chat.id] = title(chat)
            if (chat.kind == ChatKind.INDIVIDUAL) (chat.phoneJid ?: chat.jid)?.let { notePerson(it) }
        }

        val participants = ArrayList<ArchiveParticipant>()
        for (p in reader.participants()) {
            if (p.chatId !in chatsById) continue
            notePerson(p.jid)
            participants += ArchiveParticipant(p.chatId, p.jid.raw, name(p.jid, p.lidName), names.phoneLabel(p.jid))
        }
        sink.writeParticipants(participants)

        val total = reader.info.messageCount
        var rows = 0L
        var afterId = Long.MIN_VALUE
        while (true) {
            if (cancelled()) throw ImportCancelledException()
            val batch = reader.messageBatch(afterId, batchSize) ?: break
            afterId = batch.lastId
            rows += batch.messages.size + batch.skipped
            skipped += batch.skipped
            val converted = ArrayList<ArchiveMessage>(batch.messages.size)
            val thumbnails = HashMap<Long, ByteArray>()
            for (message in batch.messages) {
                val chat = chatsById[message.chatId]
                if (chat == null) {
                    skipped++
                    continue
                }
                val row = convert(message, chat, titles.getValue(chat.id), thumbnails)
                record(row)
                converted += row
            }
            sink.writeMessages(converted, thumbnails)
            progress(BuildProgress(rows, total, media?.storedFiles ?: 0, media?.bytes ?: 0L))
        }
        media?.finish()

        val avatars = reader.groupPhotos().filterKeys { it in chatsById }
        sink.writeAvatars(avatars)

        val archiveChats = chats.map { chat ->
            toArchiveChat(chat, titles.getValue(chat.id), stats[chat.id], hasAvatar = chat.id in avatars)
        }
        sink.writeChats(archiveChats)

        return ImportReport(
            chats = archiveChats.count { it.listed },
            messages = visibleMessages,
            skippedMessages = skipped,
            hiddenEvents = hiddenEvents,
            media = MediaStats(
                expected = mediaExpected,
                verified = mediaVerified,
                unverified = mediaUnverified,
                mismatched = mediaMismatched,
                missing = mediaMissing,
                unreadable = media?.unreadableFiles ?: 0,
                files = media?.storedFiles ?: 0,
                bytes = media?.bytes ?: 0L,
            ),
            people = people.size,
            namedFromContacts = people.values.count { names.contactName(it) != null },
            firstMessageAt = firstAt,
            lastMessageAt = lastAt,
        )
    }

    private fun convert(
        m: WaMessage,
        chat: WaChat,
        title: ChatTitle,
        thumbnails: MutableMap<Long, ByteArray>,
    ): ArchiveMessage {
        val sender = m.sender
        val showsSender = !m.fromMe && chat.kind != ChatKind.INDIVIDUAL && chat.kind != ChatKind.CHANNEL
        val senderName = if (showsSender && sender != null) {
            notePerson(sender)
            name(sender, m.senderLidName)
        } else {
            null
        }

        val systemText = if (m.kind == MessageKind.SYSTEM) m.system?.let { SystemEventFormatter.format(it, lookup) } else null
        val visible = m.kind != MessageKind.SYSTEM || systemText != null

        val wa = m.media
        val fileName = wa?.mediaName?.trim()?.takeIf { it.isNotEmpty() }
            ?: wa?.filePath?.let { MediaIndex.splitPath(it).lastOrNull() }
        val archiver = media
        val archived = if (!m.kind.hasMediaFile) {
            ArchivedMedia.NONE
        } else if (wa == null || archiver == null) {
            ArchivedMedia.MISSING
        } else {
            archiver.archive(wa)
        }

        val thumbnail = if (wantsThumbnail(m, archived.state)) reader.thumbnail(m.id) else null
        if (thumbnail != null) thumbnails[m.id] = thumbnail

        val text = m.text?.takeIf { it.isNotBlank() }
        val location = m.location
        val isLocation = m.kind == MessageKind.LOCATION || m.kind == MessageKind.LIVE_LOCATION
        val preview = MessagePreview.summary(
            kind = m.kind,
            text = text ?: location?.name?.takeIf { isLocation && it.isNotBlank() },
            fileName = fileName,
            durationSeconds = wa?.durationSeconds,
            call = m.call,
            systemText = systemText,
        )

        val quote = m.quote
        val quoteSender = if (quote == null || quote.fromMe) {
            null
        } else {
            val author = quote.sender
            if (author != null) {
                name(author, quote.senderLidName)
            } else if (chat.kind == ChatKind.INDIVIDUAL) {
                title.title
            } else {
                null
            }
        }
        val reactions = FieldCodec.encodeReactions(m.reactions) { reaction ->
            reaction.sender?.let { name(it, null) } ?: title.title.takeIf { chat.kind == ChatKind.INDIVIDUAL }
        }

        return ArchiveMessage(
            id = m.id,
            chatId = m.chatId,
            sortKey = m.sortKey,
            keyId = m.keyId,
            fromMe = m.fromMe,
            senderJid = sender?.raw,
            senderName = senderName,
            timestamp = m.timestamp,
            kind = m.kind,
            rawType = m.rawType,
            status = m.status,
            text = m.text,
            starred = m.starred,
            forwarded = m.forwarded,
            edited = m.edited,
            viewOnce = m.viewOnce,
            deletedByAdmin = m.deletedByAdmin,
            mediaState = archived.state,
            mediaFile = archived.path,
            mediaMime = wa?.mimeType,
            mediaSize = wa?.fileSize,
            mediaName = fileName,
            mediaDuration = wa?.durationSeconds,
            mediaWidth = wa?.width,
            mediaHeight = wa?.height,
            mediaPages = wa?.pageCount,
            mediaOriginalPath = wa?.filePath,
            hasThumbnail = thumbnail != null,
            quoteKeyId = quote?.keyId,
            quoteFromMe = quote?.fromMe ?: false,
            quoteSender = quoteSender,
            quoteKind = quote?.kind,
            quoteText = quote?.text,
            latitude = location?.latitude,
            longitude = location?.longitude,
            placeName = location?.name,
            placeAddress = location?.address,
            linkTitle = m.link?.title,
            linkDescription = m.link?.description,
            linkUrl = m.link?.url,
            callVideo = m.call?.video ?: false,
            callDuration = m.call?.durationSeconds,
            systemText = systemText,
            vcards = FieldCodec.encodeVcards(m.vcards),
            pollOptions = FieldCodec.encodePoll(m.pollOptions),
            reactions = reactions,
            preview = preview,
            searchText = searchText(m, text, wa),
            visible = visible,
        )
    }

    /**
     * WhatsApp's preview images are kept for media that is not archived, and for videos,
     * documents, locations and links, where the viewer cannot easily make its own.
     */
    private fun wantsThumbnail(m: WaMessage, state: MediaState): Boolean = when (m.kind) {
        MessageKind.IMAGE, MessageKind.STICKER -> state != MediaState.VERIFIED && state != MediaState.UNVERIFIED
        MessageKind.VIDEO, MessageKind.VIDEO_NOTE, MessageKind.GIF, MessageKind.DOCUMENT,
        MessageKind.LOCATION, MessageKind.LIVE_LOCATION,
        -> true
        else -> m.link != null
    }

    /** What full-text search finds a message by; service messages and deleted messages are not indexed. */
    private fun searchText(m: WaMessage, text: String?, wa: WaMedia?): String? {
        if (m.kind == MessageKind.SYSTEM || m.kind == MessageKind.DELETED) return null
        val parts = ArrayList<String>()
        text?.let { parts += it }
        if (m.kind == MessageKind.DOCUMENT || m.kind == MessageKind.AUDIO) wa?.mediaName?.let { parts += it }
        m.location?.let { loc ->
            loc.name?.let { parts += it }
            loc.address?.let { parts += it }
        }
        m.link?.let { link ->
            link.title?.let { parts += it }
            link.description?.let { parts += it }
        }
        for (option in m.pollOptions) parts += option.name
        return parts.filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null }
    }

    private fun record(row: ArchiveMessage) {
        if (row.kind.hasMediaFile) {
            mediaExpected++
            when (row.mediaState) {
                MediaState.VERIFIED -> mediaVerified++
                MediaState.UNVERIFIED -> mediaUnverified++
                MediaState.MISMATCHED -> mediaMismatched++
                MediaState.MISSING, MediaState.NONE -> mediaMissing++
            }
        }
        if (!row.visible) {
            hiddenEvents++
            return
        }
        visibleMessages++
        if (row.timestamp > 0L) {
            val first = firstAt
            val last = lastAt
            if (first == null || row.timestamp < first) firstAt = row.timestamp
            if (last == null || row.timestamp > last) lastAt = row.timestamp
        }
        val s = stats.getOrPut(row.chatId) { ChatStats() }
        s.messages++
        if (row.kind != MessageKind.SYSTEM) s.content++
        if (row.mediaState.isArchived) s.media++
        val current = s.last
        if (current == null || row.sortKey > current.sortKey || (row.sortKey == current.sortKey && row.id > current.id)) {
            s.last = row
        }
    }

    private fun title(chat: WaChat): ChatTitle {
        val subject = chat.subject?.trim()?.takeIf { it.isNotEmpty() }
        return when (chat.kind) {
            ChatKind.INDIVIDUAL -> {
                val address = chat.phoneJid ?: chat.jid
                val contact = address?.let { names.contactName(it) }
                ChatTitle(
                    title = contact ?: address?.let { name(it, chat.lidDisplayName) } ?: UNKNOWN_CHAT,
                    fromContacts = contact != null,
                    phone = address?.let { names.phoneLabel(it) },
                )
            }
            ChatKind.GROUP -> ChatTitle(subject ?: "Unnamed group", false, null)
            ChatKind.CHANNEL -> ChatTitle(subject ?: "Channel", false, null)
            ChatKind.STATUS -> ChatTitle("Status updates", false, null)
            ChatKind.BROADCAST -> ChatTitle(subject ?: "Broadcast list", false, null)
            ChatKind.OTHER -> ChatTitle(subject ?: chat.jid?.raw ?: UNKNOWN_CHAT, false, null)
        }
    }

    private fun toArchiveChat(chat: WaChat, title: ChatTitle, s: ChatStats?, hasAvatar: Boolean): ArchiveChat {
        val last = s?.last
        val messages = s?.messages ?: 0
        // Service messages read as sentences ("Bruno added Dora"): no author prefix, no ticks.
        val lastIsEvent = last?.kind == MessageKind.SYSTEM
        return ArchiveChat(
            id = chat.id,
            jid = chat.jid?.raw,
            kind = chat.kind,
            title = title.title,
            titleFromContacts = title.fromContacts,
            phone = title.phone,
            archived = chat.archived,
            createdAt = chat.createdTimestamp,
            messageCount = messages,
            mediaCount = s?.media ?: 0,
            lastMessageId = last?.id,
            lastMessageAt = last?.timestamp,
            lastMessagePreview = last?.preview,
            lastMessageFromMe = last != null && last.fromMe && !lastIsEvent,
            lastMessageSender = if (lastIsEvent) null else last?.senderName,
            hasAvatar = hasAvatar,
            listed = (s?.content ?: 0) > 0 || (!chat.hidden && messages > 0),
        )
    }

    private fun name(jid: Jid, lidName: String?): String {
        val key = if (lidName.isNullOrEmpty()) jid.raw else jid.raw + "\u0000" + lidName
        return nameCache.getOrPut(key) { names.displayName(jid, lidName) }
    }

    private fun notePerson(jid: Jid) {
        if ((jid.isUser || jid.isLid) && jid.user.isNotEmpty() && jid.raw !in people) people[jid.raw] = jid
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 250
        const val UNKNOWN_CHAT = "Unknown chat"
    }
}
