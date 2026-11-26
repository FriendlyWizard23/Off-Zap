package io.github.friendlywizard23.offzap.core.msgstore

/**
 * A WhatsApp address ("JID"), e.g. `15551234567@s.whatsapp.net` or `123-456@g.us`.
 * Device and agent suffixes (`:12`, `.0`) are not part of the identity and are stripped.
 */
data class Jid(val user: String, val server: String) {
    val raw: String get() = if (server.isEmpty()) user else "$user@$server"

    val isGroup: Boolean get() = server == SERVER_GROUP
    val isLid: Boolean get() = server == SERVER_LID
    val isStatus: Boolean get() = user == USER_STATUS && server == SERVER_BROADCAST
    val isBroadcastList: Boolean get() = server == SERVER_BROADCAST && !isStatus
    val isNewsletter: Boolean get() = server == SERVER_NEWSLETTER
    val isUser: Boolean get() = server == SERVER_USER || server == SERVER_LEGACY_USER

    /** The phone number (country code + national number, digits only) of a regular user JID. */
    val phoneDigits: String?
        get() = if (isUser && user.length in 5..20 && user.all { it in '0'..'9' }) user else null

    override fun toString(): String = raw

    companion object {
        const val SERVER_USER = "s.whatsapp.net"
        const val SERVER_LEGACY_USER = "c.us"
        const val SERVER_GROUP = "g.us"
        const val SERVER_BROADCAST = "broadcast"
        const val SERVER_LID = "lid"
        const val SERVER_NEWSLETTER = "newsletter"
        const val USER_STATUS = "status"

        /** Builds a JID from the separate `user` and `server` columns of the `jid` table. */
        fun of(user: String?, server: String?): Jid? {
            if (user == null && server == null) return null
            return Jid(cleanUser(user.orEmpty(), server.orEmpty()), server.orEmpty())
        }

        /** Parses a raw JID string as found in older databases. */
        fun parse(raw: String?): Jid? {
            if (raw.isNullOrBlank()) return null
            val at = raw.lastIndexOf('@')
            if (at < 0) return Jid(raw, "")
            val server = raw.substring(at + 1)
            return Jid(cleanUser(raw.substring(0, at), server), server)
        }

        private fun cleanUser(user: String, server: String): String {
            if (server != SERVER_USER && server != SERVER_LEGACY_USER && server != SERVER_LID) return user
            var end = user.length
            val colon = user.indexOf(':')
            if (colon >= 0) end = colon
            val dot = user.indexOf('.')
            if (dot in 0 until end) end = dot
            return user.substring(0, end)
        }
    }
}

enum class ChatKind {
    INDIVIDUAL,
    GROUP,
    BROADCAST,
    STATUS,
    CHANNEL,
    OTHER,
    ;

    companion object {
        fun of(jid: Jid?): ChatKind = when {
            jid == null -> OTHER
            jid.isGroup -> GROUP
            jid.isStatus -> STATUS
            jid.isBroadcastList -> BROADCAST
            jid.isNewsletter -> CHANNEL
            jid.isUser || jid.isLid -> INDIVIDUAL
            else -> OTHER
        }
    }
}
