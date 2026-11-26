package io.github.friendlywizard23.offzap.core.crypto

import io.github.friendlywizard23.offzap.core.util.Hex
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The 32-byte root key of an end-to-end encrypted WhatsApp backup: the "64-digit encryption key"
 * WhatsApp shows when end-to-end encrypted backups are enabled.
 *
 * The AES-256 key that encrypts `msgstore.db.crypt15` is derived from it with HKDF-SHA256
 * (zero salt, info = "backup encryption", 32 bytes of output).
 */
class Crypt15Key private constructor(private val rootKey: ByteArray) {

    /** Returns the derived AES-256-GCM key. The caller should wipe it after use. */
    fun deriveAesKey(): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // HKDF-Extract with an all-zero salt.
        mac.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = mac.doFinal(rootKey)
        // HKDF-Expand, first (and only) block: T(1) = HMAC(PRK, info || 0x01).
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        mac.update(INFO)
        mac.update(1.toByte())
        val okm = mac.doFinal()
        prk.fill(0)
        return okm
    }

    /** Overwrites the key material in memory. The instance is unusable afterwards. */
    fun wipe() = rootKey.fill(0)

    /** An independent copy: wiping one does not affect the other. */
    fun copy(): Crypt15Key = Crypt15Key(rootKey.copyOf())

    override fun toString(): String = "Crypt15Key(<redacted>)"

    companion object {
        const val KEY_BYTES = 32
        const val HEX_DIGITS = 64

        private val INFO = "backup encryption".toByteArray(Charsets.US_ASCII)

        /**
         * WhatsApp's `encrypted_backup.key` file is a Java-serialized `byte[32]`; this is the
         * serialization header that precedes the 32 key bytes.
         */
        private val JAVA_SERIALIZED_BYTE_ARRAY_HEADER =
            Hex.decode("aced0005757200025b42acf317f8060854e0020000787000000020")

        /** Removes the grouping characters people paste along with the key. */
        fun normalizeHex(input: CharSequence): String {
            val sb = StringBuilder(HEX_DIGITS)
            for (c in input) {
                if (c.isWhitespace() || c == '-' || c == ':' || c == '_') continue
                sb.append(c.lowercaseChar())
            }
            return sb.toString()
        }

        /** Number of valid hex digits typed so far, for live feedback in the UI. */
        fun countHexDigits(input: CharSequence): Int = normalizeHex(input).count { Hex.isHexDigit(it) }

        fun isValidHex(input: CharSequence): Boolean {
            val n = normalizeHex(input)
            return n.length == HEX_DIGITS && n.all { Hex.isHexDigit(it) }
        }

        /** Parses a 64-digit hexadecimal key, tolerating spaces, dashes and line breaks. */
        fun fromHex(input: CharSequence): Crypt15Key {
            val normalized = normalizeHex(input)
            val bytes = (if (normalized.length == HEX_DIGITS) Hex.decodeOrNull(normalized) else null)
                ?: throw Crypt15Exception(
                    Crypt15Exception.Reason.INVALID_KEY_FORMAT,
                    "The key must be exactly 64 hexadecimal digits (0-9, a-f)",
                )
            return Crypt15Key(bytes)
        }

        fun fromBytes(raw: ByteArray): Crypt15Key {
            if (raw.size != KEY_BYTES) {
                throw Crypt15Exception(Crypt15Exception.Reason.INVALID_KEY_FORMAT, "The key must be 32 bytes")
            }
            return Crypt15Key(raw.copyOf())
        }

        /**
         * Accepts the contents of a key file: WhatsApp's serialized `encrypted_backup.key`,
         * 32 raw bytes, or a text file containing the 64 hexadecimal digits.
         */
        fun fromKeyFile(content: ByteArray): Crypt15Key {
            val header = JAVA_SERIALIZED_BYTE_ARRAY_HEADER
            if (content.size == header.size + KEY_BYTES &&
                content.copyOfRange(0, header.size).contentEquals(header)
            ) {
                return Crypt15Key(content.copyOfRange(header.size, content.size))
            }
            if (content.size == KEY_BYTES) return Crypt15Key(content.copyOf())
            if (content.size < 1024) {
                val text = String(content, Charsets.US_ASCII)
                if (isValidHex(text)) return fromHex(text)
            }
            throw Crypt15Exception(
                Crypt15Exception.Reason.INVALID_KEY_FORMAT,
                "Unrecognized key file: expected encrypted_backup.key or the 64-digit key as text",
            )
        }
    }
}
