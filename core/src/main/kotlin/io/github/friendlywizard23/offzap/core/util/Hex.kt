package io.github.friendlywizard23.offzap.core.util

/** Hexadecimal helpers that accept only ASCII hex digits (no locale or Unicode digit surprises). */
object Hex {
    private val DIGITS = "0123456789abcdef".toCharArray()

    fun encode(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            out[i * 2] = DIGITS[v ushr 4]
            out[i * 2 + 1] = DIGITS[v and 0x0f]
        }
        return String(out)
    }

    /** Returns the decoded bytes, or null if [text] has an odd length or a non-hex character. */
    fun decodeOrNull(text: CharSequence): ByteArray? {
        if (text.length % 2 != 0) return null
        val out = ByteArray(text.length / 2)
        for (i in out.indices) {
            val hi = digit(text[i * 2])
            val lo = digit(text[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun decode(text: CharSequence): ByteArray =
        requireNotNull(decodeOrNull(text)) { "Invalid hexadecimal string" }

    fun isHexDigit(c: Char): Boolean = digit(c) >= 0

    private fun digit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
