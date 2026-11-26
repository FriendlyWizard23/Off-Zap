package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import java.util.concurrent.CancellationException

/*
 * The rows of an Off-Zap archive. They are flat on purpose: everything the viewer needs is
 * resolved once at import time (names, service-message text, previews, media files), so a
 * chat can be shown without the original database or the contacts file.
 *
 * Enum values are stored by name. Never rename them: archives must stay readable.
 */

/** What happened to the file of a media message during import. */
enum class MediaState {
    /** The message has no file. */
    NONE,

    /** Copied into the archive; its SHA-256 matches the hash WhatsApp recorded. */
    VERIFIED,

    /** Copied into the archive; WhatsApp recorded no hash, so it was matched by name and size. */
    UNVERIFIED,

    /**
     * Copied into the archive although its SHA-256 differs from the hash WhatsApp recorded: the
     * file has the expected name and size, but its content changed or it is a different file.
     */
    MISMATCHED,

    /** Not found in the media folder, or no media folder was provided. */
    MISSING,
    ;

    val isArchived: Boolean get() = this == VERIFIED || this == UNVERIFIED || this == MISMATCHED

    companion object {
        fun parse(name: String?): MediaState = entries.firstOrNull { it.name == name } ?: NONE
    }
}

object StoredNames {
    fun messageKind(name: String?): MessageKind =
        MessageKind.entries.firstOrNull { it.name == name } ?: MessageKind.UNSUPPORTED

    fun chatKind(name: String?): ChatKind = ChatKind.entries.firstOrNull { it.name == name } ?: ChatKind.OTHER
}

class ArchiveChat(
    /** Row id of the chat in the original database. */
    val id: Long,
    val jid: String?,
    val kind: ChatKind,
    /** Name shown in the chat list: contact name, group subject or phone number. */
    val title: String,
    /** True when [title] came from the contacts CSV. */
    val titleFromContacts: Boolean,
    /** Formatted phone number of one-to-one chats. */
    val phone: String?,
    val archived: Boolean,
    val createdAt: Long?,
    /** Visible messages. */
    val messageCount: Int,
    /** Messages whose file is part of the archive. */
    val mediaCount: Int,
    val lastMessageId: Long?,
    val lastMessageAt: Long?,
    val lastMessagePreview: String?,
    val lastMessageFromMe: Boolean,
    val lastMessageSender: String?,
    val hasAvatar: Boolean,
    /**
     * Shown in the chat list. Like WhatsApp, chats it hid (opened but never used) are left out
     * unless they contain real messages rather than only service notices.
     */
    val listed: Boolean,
)

class ArchiveParticipant(
    val chatId: Long,
    val jid: String,
    val name: String,
    val phone: String?,
)

class ArchiveMessage(
    /** Row id of the message in the original database. */
    val id: Long,
    val chatId: Long,
    /** Order inside the chat. */
    val sortKey: Long,
    val keyId: String?,
    val fromMe: Boolean,
    val senderJid: String?,
    /** Resolved sender name in groups; null for one-to-one chats and own messages. */
    val senderName: String?,
    /** Milliseconds since the epoch. */
    val timestamp: Long,
    val kind: MessageKind,
    /** WhatsApp's own `message_type`, kept for future versions of the viewer. */
    val rawType: Int?,
    val status: Int?,
    /** Text, caption, poll question or contact name. */
    val text: String?,
    val starred: Boolean,
    val forwarded: Boolean,
    val edited: Boolean,
    val viewOnce: Boolean,
    val deletedByAdmin: Boolean,
    val mediaState: MediaState,
    /** Path of the archived file, relative to the archive's media folder. */
    val mediaFile: String?,
    val mediaMime: String?,
    val mediaSize: Long?,
    /** File name shown to the user (the original document name when known). */
    val mediaName: String?,
    val mediaDuration: Int?,
    val mediaWidth: Int?,
    val mediaHeight: Int?,
    val mediaPages: Int?,
    /** Path WhatsApp recorded for the file. */
    val mediaOriginalPath: String?,
    val hasThumbnail: Boolean,
    val quoteKeyId: String?,
    val quoteFromMe: Boolean,
    val quoteSender: String?,
    val quoteKind: MessageKind?,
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
    /** Formatted text of a service message. */
    val systemText: String?,
    /** vCards of contact messages, encoded with [FieldCodec]. */
    val vcards: String?,
    /** Poll options and votes, encoded with [FieldCodec]. */
    val pollOptions: String?,
    /** Reactions, encoded with [FieldCodec]. */
    val reactions: String?,
    /** One-line summary for the chat list and search results. */
    val preview: String,
    /** Text indexed for full-text search. */
    val searchText: String?,
    /** False for service messages Off-Zap cannot describe: kept in the archive, not shown. */
    val visible: Boolean,
)

/** Receives the rows of a new archive. Implemented by the app on top of Room. */
interface ArchiveSink {
    fun writeParticipants(participants: List<ArchiveParticipant>)

    /** [thumbnails] maps message ids to the preview images WhatsApp stored. */
    fun writeMessages(messages: List<ArchiveMessage>, thumbnails: Map<Long, ByteArray>)

    /** Group pictures by chat id. */
    fun writeAvatars(avatars: Map<Long, ByteArray>)

    fun writeChats(chats: List<ArchiveChat>)
}

/** Media counts of an import; see [MediaState] for the meaning of each state. */
class MediaStats(
    /** Messages that should have a file. */
    val expected: Int,
    val verified: Int,
    val unverified: Int,
    val mismatched: Int,
    val missing: Int,
    /** Files of the media folder that could not be read. */
    val unreadable: Int,
    /** Distinct files stored (identical files are stored once). */
    val files: Int,
    val bytes: Long,
) {
    val archived: Int get() = verified + unverified + mismatched
}

class ImportReport(
    val chats: Int,
    val messages: Long,
    /** Rows that could not be attributed to a chat. */
    val skippedMessages: Long,
    /** Service messages kept in the archive but not shown, because their meaning is unknown. */
    val hiddenEvents: Long,
    val media: MediaStats,
    /** Distinct people (phone numbers or LIDs) in the archive. */
    val people: Int,
    /** People whose name was found in the contacts CSV. */
    val namedFromContacts: Int,
    val firstMessageAt: Long?,
    val lastMessageAt: Long?,
)

/** Thrown when the user cancels; a [CancellationException] so coroutines treat it as cancellation. */
class ImportCancelledException : CancellationException("Import cancelled")
