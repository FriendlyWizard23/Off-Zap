package io.github.friendlywizard23.offzap.core.crypto

/** Magic numbers used to recognise what a file or a decrypted stream contains. */
object FileSignatures {
    /** The 16-byte header of every SQLite 3 database file. */
    val SQLITE: ByteArray = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** Local file header of a ZIP archive. */
    val ZIP: ByteArray = byteArrayOf(0x50, 0x4b, 0x03, 0x04)

    fun startsWith(data: ByteArray, length: Int, prefix: ByteArray): Boolean {
        if (length < prefix.size || data.size < prefix.size) return false
        for (i in prefix.indices) if (data[i] != prefix[i]) return false
        return true
    }

    fun isSqlite(data: ByteArray, length: Int = data.size): Boolean = startsWith(data, length, SQLITE)

    fun isZip(data: ByteArray, length: Int = data.size): Boolean = startsWith(data, length, ZIP)

    private val JPEG = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    private val GIF = "GIF8".toByteArray(Charsets.US_ASCII)
    private val RIFF = "RIFF".toByteArray(Charsets.US_ASCII)
    private val WEBP = "WEBP".toByteArray(Charsets.US_ASCII)

    /** True for JPEG, PNG, GIF and WebP data. */
    fun isImage(data: ByteArray, length: Int = data.size): Boolean {
        if (startsWith(data, length, JPEG) || startsWith(data, length, PNG) || startsWith(data, length, GIF)) return true
        if (length < 12 || data.size < 12 || !startsWith(data, length, RIFF)) return false
        for (i in WEBP.indices) if (data[8 + i] != WEBP[i]) return false
        return true
    }

    /** RFC 1950 zlib header: CM = 8 (deflate), CINFO <= 7, and the FCHECK checksum. */
    fun isZlib(data: ByteArray, length: Int = data.size): Boolean {
        if (length < 2) return false
        val cmf = data[0].toInt() and 0xff
        val flg = data[1].toInt() and 0xff
        return (cmf and 0x0f) == 8 && (cmf ushr 4) <= 7 && (cmf * 256 + flg) % 31 == 0
    }
}
