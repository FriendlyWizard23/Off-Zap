package io.github.friendlywizard23.offzap.core.msgstore

/** What a message is, as far as the viewer is concerned. Persisted by name: only append. */
enum class MessageKind {
    TEXT,
    IMAGE,
    VIDEO,
    VIDEO_NOTE,
    GIF,
    AUDIO,
    VOICE,
    DOCUMENT,
    STICKER,
    CONTACT,
    LOCATION,
    LIVE_LOCATION,
    POLL,
    CALL,
    SYSTEM,
    DELETED,
    UNSUPPORTED,
    ;

    /** True for kinds that normally come with a media file. */
    val hasMediaFile: Boolean
        get() = this == IMAGE || this == VIDEO || this == VIDEO_NOTE || this == GIF || this == AUDIO ||
            this == VOICE || this == DOCUMENT || this == STICKER
}

/** A conversation from the `chat` table. */
class WaChat(
    val id: Long,
    val jid: Jid?,
    /** For chats addressed by a LID: the phone-number JID WhatsApp mapped it to, if known. */
    val phoneJid: Jid?,
    /** Display name WhatsApp stored for a LID (shown with a "~" like WhatsApp does). */
    val lidDisplayName: String?,
    val kind: ChatKind,
    val subject: String?,
    val createdTimestamp: Long?,
    val archived: Boolean,
    val hidden: Boolean,
)

class WaMedia(
    /** Path as stored by WhatsApp: relative ("Media/WhatsApp Images/…") or absolute. */
    val filePath: String?,
    val fileSize: Long?,
    val mimeType: String?,
    /** Original file name (documents). */
    val mediaName: String?,
    /** Base64 SHA-256 of the decrypted media file, used to verify matched files. */
    val fileHash: String?,
    val durationSeconds: Int?,
    val width: Int?,
    val height: Int?,
    val pageCount: Int?,
)

class WaQuote(
    /** WhatsApp key of the quoted message, used to link to it within the same chat. */
    val keyId: String?,
    val fromMe: Boolean,
    val sender: Jid?,
    val senderLidName: String?,
    val kind: MessageKind,
    val text: String?,
)

class WaLocation(
    val latitude: Double?,
    val longitude: Double?,
    val name: String?,
    val address: String?,
)

class WaLinkPreview(val title: String?, val description: String?, val url: String?)

class WaPollOption(val name: String, val votes: Int)

class WaCall(val video: Boolean, val durationSeconds: Int, val fromMe: Boolean)

class WaReaction(
    val fromMe: Boolean,
    val sender: Jid?,
    val emoji: String,
    val timestamp: Long?,
)

/** Structured data of a system ("service") message; turned into text by [SystemEventFormatter]. */
class WaSystemEvent(
    val action: Int?,
    val actor: Jid?,
    val actorLidName: String?,
    val actorIsMe: Boolean,
    val participants: List<Jid>,
    val participantLidNames: List<String?>,
    /** `message.text_data` of the event: new subject, description, flags… */
    val text: String?,
    val oldValue: String?,
    val ephemeralSeconds: Long?,
    val blocked: Boolean?,
    val numberChangeOld: Jid?,
    val numberChangeNew: Jid?,
    val deviceChange: Boolean,
    val verifiedBusinessName: String?,
)

/** A fully joined message, ready to be stored in an archive. */
class WaMessage(
    val id: Long,
    val chatId: Long,
    /** Order of the message inside its chat. */
    val sortKey: Long,
    val keyId: String?,
    val fromMe: Boolean,
    /** Sender in groups (phone JID when a LID could be mapped). Null for 1:1 chats. */
    val sender: Jid?,
    val senderLidName: String?,
    /** Milliseconds since the epoch. */
    val timestamp: Long,
    val rawType: Int?,
    val kind: MessageKind,
    /** Delivery status code as stored by WhatsApp (outgoing messages). */
    val status: Int?,
    /** Text body, media caption, poll question or vCard display name. */
    val text: String?,
    val starred: Boolean,
    val forwarded: Boolean,
    val edited: Boolean,
    val viewOnce: Boolean,
    val deletedByAdmin: Boolean,
    val media: WaMedia?,
    val quote: WaQuote?,
    val location: WaLocation?,
    val link: WaLinkPreview?,
    val call: WaCall?,
    val system: WaSystemEvent?,
    val vcards: List<String>,
    val pollOptions: List<WaPollOption>,
    val reactions: List<WaReaction>,
)

/** A member of a group, from `group_participant_user`. */
class WaParticipant(val chatId: Long, val jid: Jid, val lidName: String?)

/** Summary of what the reader found, shown in the import report. */
class MsgstoreInfo(
    val schema: Schema,
    val chatCount: Int,
    val messageCount: Long,
    val hiddenMessageCount: Long,
) {
    enum class Schema { MODERN, LEGACY }
}
