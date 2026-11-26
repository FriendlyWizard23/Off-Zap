package io.github.friendlywizard23.offzap.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyVaultTest {
    private val vault = KeyVault()

    @Test
    fun wrapsAndUnwrapsWithAFreshIvEachTime() {
        val secret = ByteArray(32) { it.toByte() }
        val first = vault.wrap(secret)
        val second = vault.wrap(secret)
        assertFalse(first.contentEquals(second))
        assertArrayEquals(secret, vault.unwrap(first))
        assertArrayEquals(secret, KeyVault().unwrap(second))
    }

    @Test
    fun rejectsDamagedKeyFiles() {
        val blob = vault.wrap(ByteArray(32) { 7 })
        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 1).toByte()
        assertThrows(KeyVaultException::class.java) { vault.unwrap(blob) }
        assertThrows(KeyVaultException::class.java) { vault.unwrap(byteArrayOf(9, 9, 9)) }
    }
}
