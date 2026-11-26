package io.github.friendlywizard23.offzap.core.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodecTest {
    @Test
    fun hexRoundTripsAndRejectsInvalidInput() {
        val bytes = byteArrayOf(0, 0x7f, 0x80.toByte(), 0xff.toByte())
        assertEquals("007f80ff", Hex.encode(bytes))
        assertArrayEquals(bytes, Hex.decode("007F80fF"))
        assertNull(Hex.decodeOrNull("abc"))
        assertNull(Hex.decodeOrNull("zz"))
        // Non-ASCII digits are not hex digits.
        assertNull(Hex.decodeOrNull("\u0661\u0662"))
    }

    @Test
    fun base64MatchesRfc4648() {
        val vectors = listOf("" to "", "f" to "Zg==", "fo" to "Zm8=", "foo" to "Zm9v", "foob" to "Zm9vYg==", "fooba" to "Zm9vYmE=")
        for ((plain, encoded) in vectors) {
            assertEquals(encoded, Base64Codec.encode(plain.toByteArray()))
            assertArrayEquals(plain.toByteArray(), Base64Codec.decodeOrNull(encoded))
        }
        val binary = byteArrayOf(0xfb.toByte(), 0xff.toByte(), 0xfe.toByte(), 0, 0x41)
        assertEquals("+//+AEE=", Base64Codec.encode(binary))
        assertArrayEquals(binary, Base64Codec.decodeOrNull("-__-AEE"))
        assertArrayEquals(binary, Base64Codec.decodeOrNull("+//+\nAEE="))
        assertNull(Base64Codec.decodeOrNull("a"))
        assertNull(Base64Codec.decodeOrNull("ab*d"))
    }
}
