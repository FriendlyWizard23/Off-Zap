package io.github.friendlywizard23.offzap.core.crypto

/**
 * A tiny, defensive protocol-buffers wire-format reader. Off-Zap only needs a handful of
 * fields from the Crypt15 backup prefix, so a full protobuf runtime is not warranted.
 *
 * Every malformed input raises [Crypt15Exception] with [Crypt15Exception.Reason.MALFORMED_HEADER].
 */
internal class ProtoReader(
    private val buf: ByteArray,
    private var pos: Int = 0,
    private val end: Int = buf.size,
) {
    class Field(val number: Int, val wireType: Int, val varint: Long, val bytes: ByteArray?)

    fun hasMore(): Boolean = pos < end

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            if (pos >= end) throw malformed("truncated varint")
            val b = buf[pos++].toInt() and 0xff
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        throw malformed("varint too long")
    }

    fun readField(): Field {
        val tag = readVarint()
        val number = (tag ushr 3).toInt()
        val wireType = (tag and 7).toInt()
        if (number <= 0) throw malformed("invalid field number")
        return when (wireType) {
            WIRE_VARINT -> Field(number, wireType, readVarint(), null)
            WIRE_FIXED64 -> Field(number, wireType, 0, take(8))
            WIRE_LENGTH_DELIMITED -> {
                val len = readVarint()
                if (len < 0 || len > (end - pos).toLong()) throw malformed("field length out of range")
                Field(number, wireType, 0, take(len.toInt()))
            }
            WIRE_FIXED32 -> Field(number, wireType, 0, take(4))
            else -> throw malformed("unsupported wire type $wireType")
        }
    }

    fun readAll(): List<Field> {
        val out = ArrayList<Field>()
        while (hasMore()) out.add(readField())
        return out
    }

    private fun take(n: Int): ByteArray {
        if (n > end - pos) throw malformed("field exceeds message bounds")
        val out = buf.copyOfRange(pos, pos + n)
        pos += n
        return out
    }

    private fun malformed(what: String) =
        Crypt15Exception(Crypt15Exception.Reason.MALFORMED_HEADER, "Malformed backup header: $what")

    companion object {
        const val WIRE_VARINT = 0
        const val WIRE_FIXED64 = 1
        const val WIRE_LENGTH_DELIMITED = 2
        const val WIRE_FIXED32 = 5
    }
}
