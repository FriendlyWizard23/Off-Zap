package io.github.friendlywizard23.offzap.core.msgstore

/** Turns an address into the name shown in the archive (contact name, "~name" or phone number). */
fun interface NameLookup {
    /** [lidName] is the display name WhatsApp stored for a LID address, if any. */
    fun displayName(jid: Jid, lidName: String?): String
}

/**
 * Renders WhatsApp service messages (group changes, security notices, disappearing-message
 * settings…) as short English sentences.
 *
 * The meaning of each `action_type` code was established from observed databases and is
 * documented in docs/FORMAT_NOTES.md. Unknown codes return null so callers can hide the
 * event instead of showing something misleading.
 */
object SystemEventFormatter {
    const val SUBJECT_CHANGED = 1
    const val JOINED_LEGACY = 4
    const val LEFT_LEGACY = 5
    const val ICON_CHANGED = 6
    const val ICON_DELETED = 7
    const val GROUP_CREATED = 11
    const val ADDED = 12
    const val LEFT = 13
    const val REMOVED = 14
    const val PROMOTED = 15
    const val ENCRYPTION_NOTICE = 18
    const val DISAPPEARING_TOGGLED = 19
    const val DEMOTED = 20
    const val DESCRIPTION_CHANGED = 27
    const val DESCRIPTION_DELETED = 28
    const val DISAPPEARING_SETTING = 56
    const val ANNOUNCEMENT_MODE = 58
    const val BUSINESS_STATE = 61
    const val INITIAL_PRIVACY = 67
    const val DISAPPEARING_SETTING_2 = 68
    const val BUSINESS_VERIFIED = 69
    const val GROUP_CALL = 70
    const val JOINED_BY_LINK = 79
    const val JOINED_BY_LINK_2 = 123
    const val APPROVAL_REQUEST = 124
    const val COMMUNITY_LINK = 127
    const val IDENTITY_NOTICE = 129
    const val APPROVAL_MODE = 136
    const val APPROVAL_APPROVED = 144
    const val DEFAULT_TIMER = 146

    private const val YOU = "You"
    private const val ENCRYPTED = "Messages and calls are end-to-end encrypted."

    fun format(event: WaSystemEvent, names: NameLookup): String? {
        val actor: String? = when {
            event.actorIsMe -> YOU
            event.actor != null -> names.displayName(event.actor, event.actorLidName)
            else -> null
        }
        val targets: List<String> = event.participants.mapIndexed { i, jid ->
            names.displayName(jid, event.participantLidNames.getOrNull(i))
        }
        val targetText: String? = joinNames(targets)
        val someone = targetText ?: actor ?: "Someone"

        event.numberChangeNew?.let { newJid ->
            val old = event.numberChangeOld?.let { names.displayName(it, null) } ?: actor ?: "A contact"
            return "$old changed their phone number to ${names.displayName(newJid, null)}"
        }
        if (event.deviceChange) {
            return "Your security code with ${targetText ?: actor ?: "this contact"} changed"
        }
        event.blocked?.let { blocked ->
            return if (blocked) "You blocked this contact" else "You unblocked this contact"
        }

        val text = event.text?.trim()?.takeIf { it.isNotEmpty() }
        return when (event.action) {
            SUBJECT_CHANGED -> {
                val who = actor ?: "Someone"
                val old = event.oldValue?.trim()?.takeIf { it.isNotEmpty() }
                when {
                    text != null && old != null -> "$who changed the group name from \"$old\" to \"$text\""
                    text != null -> "$who changed the group name to \"$text\""
                    else -> "$who changed the group name"
                }
            }
            JOINED_LEGACY, ADDED -> when {
                targetText == null -> "${actor ?: "Someone"} joined"
                actor != null && !(targets.size == 1 && event.participants.first() == event.actor) ->
                    "$actor added $targetText"
                else -> "$targetText joined"
            }
            LEFT_LEGACY, LEFT -> "$someone left"
            REMOVED -> if (actor != null && targetText != null && targetText != actor) {
                "$actor removed $targetText"
            } else {
                "$someone ${if (isPlural(targets) || someone == YOU) "were" else "was"} removed"
            }
            PROMOTED -> if (someone == YOU) "You're now an admin" else "$someone ${if (isPlural(targets)) "are now admins" else "is now an admin"}"
            DEMOTED -> if (someone == YOU) "You're no longer an admin" else "$someone ${if (isPlural(targets)) "are no longer admins" else "is no longer an admin"}"
            ICON_CHANGED -> "${actor ?: "Someone"} changed this group's icon"
            ICON_DELETED -> "${actor ?: "Someone"} deleted this group's icon"
            GROUP_CREATED -> if (text != null) "${actor ?: "Someone"} created group \"$text\"" else "${actor ?: "Someone"} created this group"
            DESCRIPTION_CHANGED -> "${actor ?: "Someone"} changed the group description"
            DESCRIPTION_DELETED -> "${actor ?: "Someone"} deleted the group description"
            ENCRYPTION_NOTICE, IDENTITY_NOTICE -> encryptionNotice(event)
            INITIAL_PRIVACY -> {
                val seconds = text?.takeIf { t -> t.all { it in '0'..'9' } }?.toLongOrNull()
                if (seconds != null) disappearing(actor, seconds) else encryptionNotice(event)
            }
            DISAPPEARING_TOGGLED, DISAPPEARING_SETTING, DISAPPEARING_SETTING_2 ->
                disappearing(actor, event.ephemeralSeconds ?: text?.toLongOrNull() ?: 0L)
            DEFAULT_TIMER -> {
                val seconds = text?.toLongOrNull() ?: event.ephemeralSeconds ?: 0L
                if (seconds > 0) "New messages in this chat disappear after ${duration(seconds)}" else "Disappearing messages are off"
            }
            ANNOUNCEMENT_MODE -> when (text?.lowercase()) {
                "true" -> "Only admins can send messages in this group"
                "false" -> "All participants can send messages in this group"
                else -> null
            }
            APPROVAL_MODE -> when (text?.lowercase()) {
                "true" -> "New members need admin approval to join this group"
                "false" -> "New members no longer need admin approval to join this group"
                else -> null
            }
            BUSINESS_STATE, BUSINESS_VERIFIED -> "This chat is with a business account"
            GROUP_CALL -> if (actor != null) "$actor started a group call" else "Group call"
            JOINED_BY_LINK, JOINED_BY_LINK_2 -> "$someone joined using this group's invite link"
            APPROVAL_REQUEST, APPROVAL_APPROVED ->
                if (actor != null && targetText != null && targetText != actor) {
                    "$actor approved $targetText's request to join"
                } else {
                    "$someone joined after admin approval"
                }
            COMMUNITY_LINK -> "${actor ?: "Someone"} added this group to a community"
            else -> null
        }
    }

    /** "A", "A and B", "A, B and C", "A, B, C and 2 others". */
    fun joinNames(names: List<String>): String? = when (names.size) {
        0 -> null
        1 -> names[0]
        2 -> "${names[0]} and ${names[1]}"
        3 -> "${names[0]}, ${names[1]} and ${names[2]}"
        else -> {
            val others = names.size - 3
            "${names[0]}, ${names[1]}, ${names[2]} and $others ${if (others == 1) "other" else "others"}"
        }
    }

    /** "7 days", "24 hours", "90 seconds". */
    fun duration(seconds: Long): String {
        fun unit(value: Long, name: String) = "$value $name${if (value == 1L) "" else "s"}"
        return when {
            seconds >= DAY && seconds % DAY == 0L -> unit(seconds / DAY, "day")
            seconds >= HOUR && seconds % HOUR == 0L -> unit(seconds / HOUR, "hour")
            seconds >= MINUTE && seconds % MINUTE == 0L -> unit(seconds / MINUTE, "minute")
            else -> unit(seconds, "second")
        }
    }

    private fun disappearing(actor: String?, seconds: Long): String = when {
        seconds <= 0L && actor != null -> "$actor turned off disappearing messages"
        seconds <= 0L -> "Disappearing messages were turned off"
        actor != null -> "$actor turned on disappearing messages: new messages disappear after ${duration(seconds)}"
        else -> "Disappearing messages were turned on: new messages disappear after ${duration(seconds)}"
    }

    private fun encryptionNotice(event: WaSystemEvent): String =
        event.verifiedBusinessName?.let { "This chat is with the business account \"$it\". $ENCRYPTED" } ?: ENCRYPTED

    private fun isPlural(targets: List<String>) = targets.size > 1

    private const val MINUTE = 60L
    private const val HOUR = 3600L
    private const val DAY = 86400L
}
