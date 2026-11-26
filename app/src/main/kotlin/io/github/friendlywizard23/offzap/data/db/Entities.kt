package io.github.friendlywizard23.offzap.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Tables of an archive database. Columns mirror the records in
 * io.github.friendlywizard23.offzap.core.archive.ArchiveRecords; enums are stored by name.
 *
 * The schema is part of the archive format: every change needs a Room migration (see
 * app/schemas and docs/ARCHITECTURE.md). Never use destructive migrations.
 */

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val id: Long,
    val jid: String?,
    val kind: String,
    val title: String,
    val titleFromContacts: Boolean,
    val phone: String?,
    val archived: Boolean,
    val createdAt: Long?,
    val messageCount: Int,
    val mediaCount: Int,
    val lastMessageId: Long?,
    val lastMessageAt: Long?,
    val lastMessagePreview: String?,
    val lastMessageFromMe: Boolean,
    val lastMessageSender: String?,
    val hasAvatar: Boolean,
    val listed: Boolean,
)

@Entity(
    tableName = "messages",
    indices = [
        // Chat pages: newest first, skipping hidden rows inside the index.
        Index(value = ["chatId", "visible", "sortKey", "id"]),
        // Jumping to a quoted message.
        Index(value = ["chatId", "keyId", "visible"]),
    ],
)
data class MessageEntity(
    @PrimaryKey val id: Long,
    val chatId: Long,
    val sortKey: Long,
    val keyId: String?,
    val fromMe: Boolean,
    val senderJid: String?,
    val senderName: String?,
    val timestamp: Long,
    val kind: String,
    val rawType: Int?,
    val status: Int?,
    val text: String?,
    val starred: Boolean,
    val forwarded: Boolean,
    val edited: Boolean,
    val viewOnce: Boolean,
    val deletedByAdmin: Boolean,
    val mediaState: String,
    val mediaFile: String?,
    val mediaMime: String?,
    val mediaSize: Long?,
    val mediaName: String?,
    val mediaDuration: Int?,
    val mediaWidth: Int?,
    val mediaHeight: Int?,
    val mediaPages: Int?,
    val mediaOriginalPath: String?,
    val hasThumbnail: Boolean,
    val quoteKeyId: String?,
    val quoteFromMe: Boolean,
    val quoteSender: String?,
    val quoteKind: String?,
    val quoteText: String?,
    val latitude: Double?,
    val longitude: Double?,
    val placeName: String?,
    val placeAddress: String?,
    val linkTitle: String?,
    val linkDescription: String?,
    val linkUrl: String?,
    val callVideo: Boolean,
    val callDuration: Int?,
    val systemText: String?,
    val vcards: String?,
    val pollOptions: String?,
    val reactions: String?,
    val preview: String,
    val searchText: String?,
    val visible: Boolean,
)

/**
 * Full-text index over [MessageEntity.searchText]. It stores no text of its own (an
 * external-content FTS4 table); Room keeps it in sync with triggers. `docid` is the message id.
 * The unicode61 tokenizer folds case and diacritics, so "cafe" also finds "Café".
 */
@Fts4(contentEntity = MessageEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "messages_fts")
class MessageFtsEntity(
    val searchText: String?,
)

/** The small preview images WhatsApp stored for media messages. */
@Entity(tableName = "thumbnails")
class ThumbnailEntity(
    @PrimaryKey val messageId: Long,
    val data: ByteArray,
)

/** Group pictures, by chat. */
@Entity(tableName = "avatars")
class AvatarEntity(
    @PrimaryKey val chatId: Long,
    val data: ByteArray,
)

@Entity(tableName = "participants", primaryKeys = ["chatId", "jid"])
data class ParticipantEntity(
    val chatId: Long,
    val jid: String,
    val name: String,
    val phone: String?,
)

/** A search result row (the message without its large columns). */
data class SearchHit(
    val id: Long,
    val chatId: Long,
    val sortKey: Long,
    val timestamp: Long,
    val fromMe: Boolean,
    val senderName: String?,
    val kind: String,
    val preview: String,
)

/** Highlighted excerpt of a full-text match: matches are wrapped in \u0002 … \u0003. */
data class SearchSnippet(
    val id: Long,
    val snippet: String?,
)
