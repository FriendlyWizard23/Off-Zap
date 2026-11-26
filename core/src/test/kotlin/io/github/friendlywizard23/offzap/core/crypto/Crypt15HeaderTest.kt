package io.github.friendlywizard23.offzap.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Parsing of the unencrypted backup prefix, built by hand from protobuf fields. */
class Crypt15HeaderTest {
    private val iv = ByteArray(16) { (0xa0 + it).toByte() }

    private fun varint(value: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (v >= 0x80) {
            out.write((v and 0x7f) or 0x80)
            v = v ushr 7
        }
        out.write(v)
        return out.toByteArray()
    }

    private fun bytesField(number: Int, payload: ByteArray) =
        varint((number shl 3) or 2) + varint(payload.size) + payload

    private fun varintField(number: Int, value: Int) = varint(number shl 3) + varint(value)

    private fun withSize(prefix: ByteArray) = varint(prefix.size) + prefix

    private fun e2eePrefix(ivBytes: ByteArray = iv): ByteArray =
        bytesField(3, bytesField(1, ivBytes)) +
            bytesField(
                4,
                bytesField(1, "2.26.1.7".toByteArray()) + bytesField(2, "Pixel 7".toByteArray()) +
                    bytesField(3, "42".toByteArray()) + varintField(4, 1),
            ) +
            varintField(6, Crypt15Header.KEY_TYPE_E2EE_ENCRYPTION_KEY)

    private fun reason(block: () -> Unit): Crypt15Exception.Reason {
        try {
            block()
        } catch (e: Crypt15Exception) {
            return e.reason
        }
        fail("expected a Crypt15Exception")
        throw AssertionError()
    }

    @Test
    fun readsTheBackupPrefixAndStopsAtTheCiphertext() {
        val prefix = e2eePrefix()
        val input = ByteArrayInputStream(withSize(prefix) + byteArrayOf(0x77, 0x78))
        val header = Crypt15Header.read(input)
        assertArrayEquals(iv, header.iv)
        assertEquals(Crypt15Header.KEY_TYPE_E2EE_ENCRYPTION_KEY, header.keyType)
        assertEquals("2.26.1.7", header.appVersion)
        assertEquals("Pixel 7", header.deviceModel)
        assertEquals("42", header.jidSuffix)
        assertEquals(1, header.backupVersion)
        assertEquals(varint(prefix.size).size + prefix.size, header.totalLength)
        assertEquals(0x77, input.read())
    }

    @Test
    fun handlesMultiByteSizeAndMissingMetadata() {
        // Unknown fields are skipped; a prefix over 127 bytes needs a two-byte size.
        val prefix = bytesField(3, bytesField(1, iv)) + bytesField(9, ByteArray(200))
        val header = Crypt15Header.read(ByteArrayInputStream(withSize(prefix)))
        assertEquals(2 + prefix.size, header.totalLength)
        assertNull(header.appVersion)
        assertNull(header.keyType)
        header.iv[0] = 0
        assertArrayEquals("iv is copied", iv, header.iv)
    }

    @Test
    fun classifiesFilesThatAreNotCrypt15Backups() {
        assertEquals(Crypt15Exception.Reason.NOT_A_BACKUP, reason { Crypt15Header.read(ByteArrayInputStream(ByteArray(0))) })
        assertEquals(
            Crypt15Exception.Reason.NOT_A_BACKUP,
            reason { Crypt15Header.read(ByteArrayInputStream(FileSignatures.SQLITE + ByteArray(4))) },
        )
        assertEquals(
            Crypt15Exception.Reason.UNSUPPORTED_CRYPT14,
            reason { Crypt15Header.read(ByteArrayInputStream(withSize(varintField(1, 0) + bytesField(2, ByteArray(40))))) },
        )
        assertEquals(
            Crypt15Exception.Reason.MALFORMED_HEADER,
            reason { Crypt15Header.read(ByteArrayInputStream(withSize(e2eePrefix(ByteArray(12))))) },
        )
    }

    @Test
    fun decryptorRejectsTruncatedAndForeignData() {
        val key = Crypt15Key.fromBytes(ByteArray(32) { 7 })
        val header = withSize(e2eePrefix())
        assertEquals(
            Crypt15Exception.Reason.CORRUPTED,
            reason { Crypt15Decryptor(key).decrypt(ByteArrayInputStream(header + ByteArray(10)), ByteArrayOutputStream()) },
        )
        // Arbitrary bytes after a valid prefix must never be accepted as a database.
        val garbage = header + ByteArray(4096) { (it * 31 + 7).toByte() }
        val output = ByteArrayOutputStream()
        val failure = reason { Crypt15Decryptor(key).decrypt(ByteArrayInputStream(garbage), output) }
        assertTrue(
            failure in setOf(
                Crypt15Exception.Reason.WRONG_KEY,
                Crypt15Exception.Reason.CORRUPTED,
                Crypt15Exception.Reason.UNEXPECTED_CONTENT,
            ),
        )
        assertEquals(0, output.size())
        assertEquals(
            Crypt15Exception.Reason.NOT_A_BACKUP,
            reason { Crypt15Decryptor(key).checkKey(ByteArrayInputStream(FileSignatures.SQLITE)) },
        )
    }

    @Test
    fun recognisesFileSignatures() {
        assertTrue(FileSignatures.isSqlite(FileSignatures.SQLITE + ByteArray(84)))
        assertFalse(FileSignatures.isSqlite(FileSignatures.SQLITE, length = 10))
        assertTrue(FileSignatures.isZip(byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0)))
        assertTrue(FileSignatures.isZlib(byteArrayOf(0x78, 0x9c.toByte())))
        assertTrue(FileSignatures.isZlib(byteArrayOf(0x78, 0x01)))
        assertFalse(FileSignatures.isZlib(byteArrayOf(0x78, 0x00)))
        assertTrue(FileSignatures.isImage(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe0.toByte())))
        assertTrue(FileSignatures.isImage("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(FileSignatures.isImage("RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.ISO_8859_1)))
    }
}
