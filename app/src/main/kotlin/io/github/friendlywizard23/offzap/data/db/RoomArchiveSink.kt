package io.github.friendlywizard23.offzap.data.db

import io.github.friendlywizard23.offzap.core.archive.ArchiveChat
import io.github.friendlywizard23.offzap.core.archive.ArchiveMessage
import io.github.friendlywizard23.offzap.core.archive.ArchiveParticipant
import io.github.friendlywizard23.offzap.core.archive.ArchiveSink

/** Writes the rows produced by the core ArchiveBuilder into a new archive database. */
class RoomArchiveSink(database: ArchiveDatabase) : ArchiveSink {
    private val writer = database.writer()

    override fun writeParticipants(participants: List<ArchiveParticipant>) {
        if (participants.isEmpty()) return
        writer.insertParticipants(participants.map { ParticipantEntity(it.chatId, it.jid, it.name, it.phone) })
    }

    override fun writeMessages(messages: List<ArchiveMessage>, thumbnails: Map<Long, ByteArray>) {
        if (messages.isEmpty()) return
        val previews = ArrayList<ThumbnailEntity>(thumbnails.size)
        for (entry in thumbnails.entries) previews += ThumbnailEntity(entry.key, entry.value)
        writer.insertBatch(messages.map { it.toEntity() }, previews)
    }

    override fun writeAvatars(avatars: Map<Long, ByteArray>) {
        if (avatars.isEmpty()) return
        val rows = ArrayList<AvatarEntity>(avatars.size)
        for (entry in avatars.entries) rows += AvatarEntity(entry.key, entry.value)
        writer.insertAvatars(rows)
    }

    override fun writeChats(chats: List<ArchiveChat>) {
        if (chats.isEmpty()) return
        writer.insertChats(chats.map { it.toEntity() })
    }
}

internal fun ArchiveChat.toEntity() = ChatEntity(
    id = id,
    jid = jid,
    kind = kind.name,
    title = title,
    titleFromContacts = titleFromContacts,
    phone = phone,
    archived = archived,
    createdAt = createdAt,
    messageCount = messageCount,
    mediaCount = mediaCount,
    lastMessageId = lastMessageId,
    lastMessageAt = lastMessageAt,
    lastMessagePreview = lastMessagePreview,
    lastMessageFromMe = lastMessageFromMe,
    lastMessageSender = lastMessageSender,
    hasAvatar = hasAvatar,
    listed = listed,
)

internal fun ArchiveMessage.toEntity() = MessageEntity(
    id = id,
    chatId = chatId,
    sortKey = sortKey,
    keyId = keyId,
    fromMe = fromMe,
    senderJid = senderJid,
    senderName = senderName,
    timestamp = timestamp,
    kind = kind.name,
    rawType = rawType,
    status = status,
    text = text,
    starred = starred,
    forwarded = forwarded,
    edited = edited,
    viewOnce = viewOnce,
    deletedByAdmin = deletedByAdmin,
    mediaState = mediaState.name,
    mediaFile = mediaFile,
    mediaMime = mediaMime,
    mediaSize = mediaSize,
    mediaName = mediaName,
    mediaDuration = mediaDuration,
    mediaWidth = mediaWidth,
    mediaHeight = mediaHeight,
    mediaPages = mediaPages,
    mediaOriginalPath = mediaOriginalPath,
    hasThumbnail = hasThumbnail,
    quoteKeyId = quoteKeyId,
    quoteFromMe = quoteFromMe,
    quoteSender = quoteSender,
    quoteKind = quoteKind?.name,
    quoteText = quoteText,
    latitude = latitude,
    longitude = longitude,
    placeName = placeName,
    placeAddress = placeAddress,
    linkTitle = linkTitle,
    linkDescription = linkDescription,
    linkUrl = linkUrl,
    callVideo = callVideo,
    callDuration = callDuration,
    systemText = systemText,
    vcards = vcards,
    pollOptions = pollOptions,
    reactions = reactions,
    preview = preview,
    searchText = searchText,
    visible = visible,
)
