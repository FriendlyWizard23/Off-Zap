package io.github.friendlywizard23.offzap.core.util

/**
 * Minimal RFC 4648 Base64 codec. `java.util.Base64` only exists from Android API 26,
 * and this module must run unchanged on API 23.
 */
object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private val DECODE = IntArray(128) { -1 }.also { table ->
        ALPHABET.forEachIndexed { i, c -> table[c.code] = i }
        // Also accept the URL-safe alphabet.
        table['-'.code] = 62
        table['_'.code] = 63
    }

    fun encode(data: ByteArray): String {
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i + 3 <= data.size) {
            val n = (data[i].toInt() and 0xff shl 16) or
                (data[i + 1].toInt() and 0xff shl 8) or
                (data[i + 2].toInt() and 0xff)
            sb.append(ALPHABET[n ushr 18 and 63]).append(ALPHABET[n ushr 12 and 63])
                .append(ALPHABET[n ushr 6 and 63]).append(ALPHABET[n and 63])
            i += 3
        }
        when (data.size - i) {
            1 -> {
                val n = data[i].toInt() and 0xff shl 16
                sb.append(ALPHABET[n ushr 18 and 63]).append(ALPHABET[n ushr 12 and 63]).append("==")
            }
            2 -> {
                val n = (data[i].toInt() and 0xff shl 16) or (data[i + 1].toInt() and 0xff shl 8)
                sb.append(ALPHABET[n ushr 18 and 63]).append(ALPHABET[n ushr 12 and 63])
                    .append(ALPHABET[n ushr 6 and 63]).append('=')
            }
        }
        return sb.toString()
    }

    /** Decodes standard or URL-safe Base64, with or without padding. Returns null on invalid input. */
    fun decodeOrNull(text: String): ByteArray? {
        val clean = StringBuilder(text.length)
        for (c in text) {
            if (c == '=' || c == '\n' || c == '\r' || c == ' ' || c == '\t') continue
            if (c.code >= 128 || DECODE[c.code] < 0) return null
            clean.append(c)
        }
        if (clean.length % 4 == 1) return null
        val out = ByteArray(clean.length * 3 / 4)
        var acc = 0
        var bits = 0
        var o = 0
        for (c in clean) {
            acc = (acc shl 6) or DECODE[c.code]
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[o++] = (acc ushr bits and 0xff).toByte()
            }
        }
        return if (o == out.size) out else out.copyOf(o)
    }
}
