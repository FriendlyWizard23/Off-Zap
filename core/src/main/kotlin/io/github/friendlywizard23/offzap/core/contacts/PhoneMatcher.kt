package io.github.friendlywizard23.offzap.core.contacts

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat

/**
 * Normalizes phone numbers to WhatsApp's form: country code followed by the national
 * number, digits only (the `user` part of `15551234567@s.whatsapp.net`).
 *
 * @param defaultRegion ISO region used for numbers written without a country code.
 */
class PhoneMatcher(val defaultRegion: String) {
    private val util: PhoneNumberUtil = PhoneNumberUtil.getInstance()

    /** Returns the normalized digits for [raw], or null when it does not look like a phone number. */
    fun normalize(raw: String): String? {
        var value = raw.trim()
        val digits = value.filter { it in '0'..'9' }
        if (digits.length < MIN_DIGITS) return null
        // "00" is the international call prefix almost everywhere.
        if (value.startsWith("00")) value = "+" + value.substring(2)
        return try {
            val number = util.parse(value, defaultRegion)
            number.countryCode.toString() + util.getNationalSignificantNumber(number)
        } catch (e: NumberParseException) {
            digits.takeIf { it.length >= FALLBACK_MIN_DIGITS }
        }
    }

    /** "+39 333 111 2222" for "393331112222"; "+digits" when libphonenumber does not know the number. */
    fun formatInternational(digits: String): String = try {
        util.format(util.parse("+$digits", UNKNOWN_REGION), PhoneNumberFormat.INTERNATIONAL)
    } catch (e: NumberParseException) {
        "+$digits"
    }

    companion object {
        const val UNKNOWN_REGION = "ZZ"
        private const val MIN_DIGITS = 3
        private const val FALLBACK_MIN_DIGITS = 6
        private const val SAMPLE = 5000

        /**
         * Guesses the region of numbers saved without a country code: the most common country
         * among the WhatsApp contacts in the backup, else [fallback] (usually the device locale).
         */
        fun inferRegion(phoneDigits: Iterable<String>, fallback: String?): String {
            val util = PhoneNumberUtil.getInstance()
            val counts = HashMap<Int, Int>()
            var seen = 0
            for (digits in phoneDigits) {
                if (seen++ >= SAMPLE) break
                val countryCode = try {
                    util.parse("+$digits", UNKNOWN_REGION).countryCode
                } catch (e: NumberParseException) {
                    continue
                }
                counts[countryCode] = (counts[countryCode] ?: 0) + 1
            }
            val best = counts.maxByOrNull { it.value }?.key
            val region = best?.let { util.getRegionCodeForCountryCode(it) }
            return when {
                region != null && region != UNKNOWN_REGION -> region
                !fallback.isNullOrBlank() -> fallback.uppercase()
                else -> UNKNOWN_REGION
            }
        }

        /**
         * Other spellings WhatsApp may use for the same mobile number: Brazilian numbers
         * registered before the extra leading 9, and the mobile prefixes Mexico ("1") and
         * Argentina ("9") use in international format.
         */
        fun variants(digits: String): List<String> {
            val result = ArrayList<String>(2)
            result += digits
            when {
                digits.startsWith("55") && digits.length == 12 -> result += digits.substring(0, 4) + "9" + digits.substring(4)
                digits.startsWith("55") && digits.length == 13 && digits[4] == '9' -> result += digits.substring(0, 4) + digits.substring(5)
                digits.startsWith("521") && digits.length == 13 -> result += "52" + digits.substring(3)
                digits.startsWith("52") && digits.length == 12 -> result += "521" + digits.substring(2)
                digits.startsWith("549") && digits.length == 13 -> result += "54" + digits.substring(3)
                digits.startsWith("54") && digits.length == 12 -> result += "549" + digits.substring(2)
            }
            return result
        }
    }
}

/** Contact names indexed by normalized phone number. */
class ContactBook private constructor(
    private val byNumber: Map<String, String>,
    private val bySuffix: Map<String, String>,
) {
    val size: Int get() = byNumber.size

    /** Name for a WhatsApp phone number: exact match first, then a unique match on the last digits. */
    fun nameFor(phoneDigits: String): String? {
        for (variant in PhoneMatcher.variants(phoneDigits)) byNumber[variant]?.let { return it }
        if (phoneDigits.length >= SUFFIX_LENGTH) bySuffix[phoneDigits.takeLast(SUFFIX_LENGTH)]?.let { return it }
        return null
    }

    companion object {
        /** Digits compared when the country code is missing or was guessed wrongly. */
        const val SUFFIX_LENGTH = 9

        val EMPTY = ContactBook(emptyMap(), emptyMap())

        fun build(contacts: List<CsvContact>, matcher: PhoneMatcher): ContactBook {
            val byNumber = HashMap<String, String>()
            val suffixes = HashMap<String, String>()
            val ambiguous = HashSet<String>()
            for (contact in contacts) {
                for (phone in contact.phones) {
                    val digits = matcher.normalize(phone) ?: continue
                    if (digits !in byNumber) byNumber[digits] = contact.name
                    if (digits.length < SUFFIX_LENGTH) continue
                    val suffix = digits.takeLast(SUFFIX_LENGTH)
                    val existing = suffixes[suffix]
                    if (existing == null) suffixes[suffix] = contact.name else if (existing != contact.name) ambiguous += suffix
                }
            }
            for (suffix in ambiguous) suffixes.remove(suffix)
            return ContactBook(byNumber, suffixes)
        }
    }
}
