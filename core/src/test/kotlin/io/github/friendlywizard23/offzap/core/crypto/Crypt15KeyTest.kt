package io.github.friendlywizard23.offzap.core.crypto

import io.github.friendlywizard23.offzap.core.util.Hex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Crypt15KeyTest {
    private val rootHex = Hex.encode(ByteArray(32) { it.toByte() })

    // HKDF-SHA256(ikm = 00..1f, salt = none, info = "backup encryption", L = 32), computed with
    // `openssl kdf -keylen 32 -kdfopt digest:SHA256 -kdfopt hexkey:<ikm> -kdfopt "info:backup encryption" HKDF`.
    private val expectedAesKey = "4e54c0777a7214dfdf0af5b6e153acfa2fbdac603fea6fd1630b824e5c29eef5"

    @Test
    fun derivesTheBackupEncryptionKeyWithHkdf() {
        assertEquals(expectedAesKey, Hex.encode(Crypt15Key.fromHex(rootHex).deriveAesKey()))
    }

    @Test
    fun acceptsTheKeyAsWhatsAppDisplaysOrUsersPasteIt() {
        // "0001 0203 …" with one of the separators replaced by a line break.
        val grouped = rootHex.uppercase().chunked(4).joinToString(" ").replaceRange(19, 20, "\n")
        assertTrue(Crypt15Key.isValidHex(grouped))
        assertEquals(expectedAesKey, Hex.encode(Crypt15Key.fromHex(grouped).deriveAesKey()))
        assertEquals(expectedAesKey, Hex.encode(Crypt15Key.fromHex(rootHex.chunked(8).joinToString("-")).deriveAesKey()))
    }

    @Test
    fun rejectsMalformedKeys() {
        assertFalse(Crypt15Key.isValidHex(rootHex.dropLast(1)))
        assertFalse(Crypt15Key.isValidHex(rootHex.dropLast(1) + "g"))
        assertEquals(63, Crypt15Key.countHexDigits(rootHex.dropLast(1) + "g"))
        for (bad in listOf("", rootHex.dropLast(2), rootHex + "00", rootHex.replace('a', 'z'))) {
            try {
                Crypt15Key.fromHex(bad)
                fail("accepted '$bad'")
            } catch (e: Crypt15Exception) {
                assertEquals(Crypt15Exception.Reason.INVALID_KEY_FORMAT, e.reason)
            }
        }
    }

    @Test
    fun readsKeyFiles() {
        val raw = Hex.decode(rootHex)
        val serialized = Hex.decode("aced0005757200025b42acf317f8060854e0020000787000000020") + raw
        for (content in listOf(serialized, raw, (rootHex + "\n").toByteArray())) {
            assertEquals(expectedAesKey, Hex.encode(Crypt15Key.fromKeyFile(content).deriveAesKey()))
        }
        try {
            Crypt15Key.fromKeyFile(ByteArray(33))
            fail()
        } catch (e: Crypt15Exception) {
            assertEquals(Crypt15Exception.Reason.INVALID_KEY_FORMAT, e.reason)
        }
    }

    @Test
    fun neverPrintsKeyMaterialAndCanBeWiped() {
        val raw = ByteArray(32) { 0x5a }
        val key = Crypt15Key.fromBytes(raw)
        assertFalse(key.toString().contains("5a"))
        val before = key.deriveAesKey()
        key.wipe()
        assertFalse(before.contentEquals(key.deriveAesKey()))
        assertArrayEquals("the caller's array is copied, not wiped", ByteArray(32) { 0x5a }, raw)
    }
}
