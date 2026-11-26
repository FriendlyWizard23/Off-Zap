package io.github.friendlywizard23.offzap.core.msgstore

/**
 * Maps WhatsApp's `message_type` codes (plus a few hints) to a [MessageKind].
 *
 * The codes come from observed databases and community tooling, not from an official
 * specification; see docs/FORMAT_NOTES.md. Unknown codes fall back to the attached file's
 * extension, then to plain text when there is a body.
 */
object MessageClassifier {
    const val TYPE_TEXT = 0
    const val TYPE_IMAGE = 1
    const val TYPE_AUDIO = 2
    const val TYPE_VIDEO = 3
    const val TYPE_CONTACT = 4
    const val TYPE_LOCATION = 5
    const val TYPE_SYSTEM = 7
    const val TYPE_DOCUMENT = 9
    const val TYPE_GIF = 13
    const val TYPE_CONTACT_ARRAY = 14
    const val TYPE_REVOKED = 15
    const val TYPE_LIVE_LOCATION = 16
    const val TYPE_STICKER = 20
    const val TYPE_VIDEO_NOTE = 28
    const val TYPE_VIEW_ONCE_IMAGE = 42
    const val TYPE_VIEW_ONCE_VIDEO = 43
    const val TYPE_ADMIN_REVOKED = 64
    const val TYPE_POLL = 66
    const val TYPE_VIEW_ONCE_VIDEO_NOTE = 81
    const val TYPE_VIEW_ONCE_AUDIO = 82

    /** `message_system.action_type` used for subject changes. */
    private const val ACTION_SUBJECT_CHANGE = 1

    /** `message.origin` value WhatsApp uses for push-to-talk voice notes. */
    private const val ORIGIN_VOICE_NOTE = 1

    class Input(
        val rawType: Int?,
        val isGroupChat: Boolean,
        val systemAction: Int?,
        val hasSystemRow: Boolean,
        val revoked: Boolean,
        val hasCallLog: Boolean,
        val origin: Int?,
        val filePath: String?,
        val mediaName: String?,
        val gifAttribution: Int?,
        val liveLocationDuration: Long?,
        val text: String?,
    )

    fun classify(input: Input): MessageKind {
        val type = input.rawType
        if (type == TYPE_REVOKED || type == TYPE_ADMIN_REVOKED || input.revoked) return MessageKind.DELETED
        if (input.hasCallLog) return MessageKind.CALL
        if (type == TYPE_SYSTEM) {
            // In one-to-one chats WhatsApp has stored deleted messages as service messages
            // without an action (or with the "subject" action, which has no meaning there).
            val action = if (input.hasSystemRow) input.systemAction else null
            return if (!input.isGroupChat && (action == null || action == ACTION_SUBJECT_CHANGE)) {
                MessageKind.DELETED
            } else {
                MessageKind.SYSTEM
            }
        }
        val path = input.filePath ?: input.mediaName
        return when {
            type == TYPE_CONTACT || type == TYPE_CONTACT_ARRAY -> MessageKind.CONTACT
            type == TYPE_STICKER -> MessageKind.STICKER
            type == TYPE_GIF -> MessageKind.GIF
            // WhatsApp sends GIFs as short MP4 videos flagged with a GIF attribution.
            type == TYPE_VIDEO && ((input.gifAttribution ?: 0) > 0 || looksLikeGif(path)) -> MessageKind.GIF
            type == TYPE_IMAGE || type == TYPE_VIEW_ONCE_IMAGE -> MessageKind.IMAGE
            type == TYPE_VIDEO_NOTE || type == TYPE_VIEW_ONCE_VIDEO_NOTE -> MessageKind.VIDEO_NOTE
            type == TYPE_VIDEO || type == TYPE_VIEW_ONCE_VIDEO -> MessageKind.VIDEO
            type == TYPE_AUDIO || type == TYPE_VIEW_ONCE_AUDIO ->
                if (isVoiceNote(input.origin, path)) MessageKind.VOICE else MessageKind.AUDIO
            type == TYPE_DOCUMENT -> MessageKind.DOCUMENT
            type == TYPE_POLL -> MessageKind.POLL
            type == TYPE_LIVE_LOCATION -> MessageKind.LIVE_LOCATION
            type == TYPE_LOCATION ->
                if ((input.liveLocationDuration ?: 0L) > 0L) MessageKind.LIVE_LOCATION else MessageKind.LOCATION
            type == null || type == TYPE_TEXT -> MessageKind.TEXT
            path != null -> byExtension(path)
            !input.text.isNullOrEmpty() -> MessageKind.TEXT
            else -> MessageKind.UNSUPPORTED
        }
    }

    fun isViewOnce(rawType: Int?, hasViewOnceRow: Boolean): Boolean =
        hasViewOnceRow || rawType == TYPE_VIEW_ONCE_IMAGE || rawType == TYPE_VIEW_ONCE_VIDEO ||
            rawType == TYPE_VIEW_ONCE_VIDEO_NOTE || rawType == TYPE_VIEW_ONCE_AUDIO

    fun isVoiceNote(origin: Int?, path: String?): Boolean {
        if (origin == ORIGIN_VOICE_NOTE) return true
        if (path == null) return false
        return path.contains("Voice Notes", ignoreCase = true) || path.endsWith(".opus", ignoreCase = true)
    }

    fun looksLikeGif(path: String?): Boolean {
        if (path == null) return false
        val p = path.replace('\\', '/').lowercase()
        val name = p.substringAfterLast('/')
        return p.contains("whatsapp animated gifs/") || p.contains("/animated gifs/") ||
            name.startsWith("gif-") || name.endsWith(".gif")
    }

    /** Fallback classification of an attachment by its file extension. */
    fun byExtension(path: String): MessageKind {
        val name = path.replace('\\', '/').substringAfterLast('/').lowercase()
        val ext = name.substringAfterLast('.', "")
        return when {
            ext == "vcf" -> MessageKind.CONTACT
            name.contains("sticker") || ext == "webp" || ext == "was" -> MessageKind.STICKER
            looksLikeGif(path) -> MessageKind.GIF
            ext in IMAGE_EXTENSIONS -> MessageKind.IMAGE
            ext in VIDEO_EXTENSIONS -> MessageKind.VIDEO
            ext in AUDIO_EXTENSIONS -> if (isVoiceNote(null, path)) MessageKind.VOICE else MessageKind.AUDIO
            else -> MessageKind.DOCUMENT
        }
    }

    /** Best-effort MIME type for files whose type WhatsApp did not record. */
    fun guessMimeType(path: String?, kind: MessageKind): String? {
        val ext = path?.substringAfterLast('/')?.substringAfterLast('.', "")?.lowercase().orEmpty()
        MIME_BY_EXTENSION[ext]?.let { return it }
        return when (kind) {
            MessageKind.IMAGE -> "image/jpeg"
            MessageKind.VIDEO, MessageKind.VIDEO_NOTE, MessageKind.GIF -> "video/mp4"
            MessageKind.VOICE -> "audio/ogg"
            MessageKind.STICKER -> "image/webp"
            else -> null
        }
    }

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "heic", "heif", "bmp")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "avi", "mkv", "3gp", "webm", "m4v")
    private val AUDIO_EXTENSIONS = setOf("mp3", "ogg", "aac", "opus", "m4a", "amr", "wav", "flac")

    private val MIME_BY_EXTENSION = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "bmp" to "image/bmp",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "3gp" to "video/3gpp",
        "mov" to "video/quicktime",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "avi" to "video/x-msvideo",
        "opus" to "audio/ogg",
        "ogg" to "audio/ogg",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "amr" to "audio/amr",
        "wav" to "audio/wav",
        "flac" to "audio/flac",
        "pdf" to "application/pdf",
        "txt" to "text/plain",
        "vcf" to "text/x-vcard",
        "zip" to "application/zip",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )
}
