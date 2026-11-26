package io.github.friendlywizard23.offzap.core.msgstore

import java.util.Locale

/** Short English descriptions of messages, for the chat list, search results and transcripts. */
object MessagePreview {

    fun label(kind: MessageKind): String = when (kind) {
        MessageKind.TEXT -> "Message"
        MessageKind.IMAGE -> "Photo"
        MessageKind.VIDEO -> "Video"
        MessageKind.VIDEO_NOTE -> "Video message"
        MessageKind.GIF -> "GIF"
        MessageKind.AUDIO -> "Audio"
        MessageKind.VOICE -> "Voice message"
        MessageKind.DOCUMENT -> "Document"
        MessageKind.STICKER -> "Sticker"
        MessageKind.CONTACT -> "Contact"
        MessageKind.LOCATION -> "Location"
        MessageKind.LIVE_LOCATION -> "Live location"
        MessageKind.POLL -> "Poll"
        MessageKind.CALL -> "Call"
        MessageKind.SYSTEM -> "Event"
        MessageKind.DELETED -> DELETED
        MessageKind.UNSUPPORTED -> "Unsupported message"
    }

    fun icon(kind: MessageKind): String? = when (kind) {
        MessageKind.IMAGE -> "📷"
        MessageKind.VIDEO, MessageKind.VIDEO_NOTE -> "🎥"
        MessageKind.GIF -> "👾"
        MessageKind.AUDIO -> "🎵"
        MessageKind.VOICE -> "🎤"
        MessageKind.DOCUMENT -> "📄"
        MessageKind.STICKER -> "💟"
        MessageKind.CONTACT -> "👤"
        MessageKind.LOCATION, MessageKind.LIVE_LOCATION -> "📍"
        MessageKind.POLL -> "📊"
        MessageKind.CALL -> "📞"
        MessageKind.DELETED -> "🚫"
        else -> null
    }

    /** "Missed video call", "Voice call · 2:05". */
    fun callText(video: Boolean, durationSeconds: Int, fromMe: Boolean): String {
        val type = if (video) "video call" else "voice call"
        return when {
            durationSeconds > 0 -> "${type.replaceFirstChar { it.uppercase() }} · ${duration(durationSeconds)}"
            fromMe -> "Unanswered $type"
            else -> "Missed $type"
        }
    }

    /**
     * One line summarizing a message, e.g. "📷 Holiday", "🎤 Voice message (0:12)" or the text.
     * [systemText] is the already formatted text of a service message.
     */
    fun summary(
        kind: MessageKind,
        text: String?,
        fileName: String?,
        durationSeconds: Int?,
        call: WaCall?,
        systemText: String?,
    ): String {
        val body = text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
        val content = when (kind) {
            MessageKind.TEXT, MessageKind.UNSUPPORTED -> body ?: label(kind)
            MessageKind.SYSTEM -> systemText ?: label(kind)
            MessageKind.DELETED -> DELETED
            MessageKind.CALL -> call?.let { callText(it.video, it.durationSeconds, it.fromMe) } ?: label(kind)
            MessageKind.VOICE, MessageKind.AUDIO ->
                body ?: (label(kind) + (durationSeconds?.takeIf { it > 0 }?.let { " (${duration(it)})" } ?: ""))
            MessageKind.DOCUMENT -> body ?: fileName ?: label(kind)
            else -> body ?: label(kind)
        }
        val icon = icon(kind)
        return if (icon != null && kind != MessageKind.SYSTEM) "$icon $content" else content
    }

    /** "0:07", "12:30", "1:02:03". */
    fun duration(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    const val DELETED = "This message was deleted"
}
