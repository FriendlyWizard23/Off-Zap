package io.github.friendlywizard23.offzap.core.contacts

import io.github.friendlywizard23.offzap.core.msgstore.Jid
import io.github.friendlywizard23.offzap.core.msgstore.NameLookup

/**
 * Chooses the name shown for an address: the CSV contact name, else WhatsApp's display name for
 * a LID ("~Name", like WhatsApp shows non-contacts), else the formatted phone number.
 */
class NameResolver(private val book: ContactBook, private val matcher: PhoneMatcher) : NameLookup {

    fun contactName(jid: Jid): String? = jid.phoneDigits?.let { book.nameFor(it) }

    fun phoneLabel(jid: Jid): String? = jid.phoneDigits?.let { matcher.formatInternational(it) }

    override fun displayName(jid: Jid, lidName: String?): String =
        contactName(jid)
            ?: lidName?.takeIf { it.isNotBlank() }?.let { "~$it" }
            ?: phoneLabel(jid)
            ?: fallback(jid)

    private fun fallback(jid: Jid): String = when {
        jid.isLid -> UNKNOWN
        jid.isGroup -> "Group"
        jid.user.isNotEmpty() -> jid.user
        else -> jid.raw
    }

    companion object {
        const val UNKNOWN = "Unknown contact"
    }
}
