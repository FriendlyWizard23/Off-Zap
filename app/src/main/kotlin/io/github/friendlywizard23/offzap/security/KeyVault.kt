package io.github.friendlywizard23.offzap.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The archive key cannot be protected or recovered. */
class KeyVaultException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Protects the random key of every archive with an AES-256 key that lives in Android Keystore and
 * cannot be extracted from the device.
 *
 * Each archive database is encrypted with its own random 256-bit key. That key is stored next to
 * the archive only in wrapped form (AES-GCM under the Keystore key), so a copy of the app's files
 * is useless without this device's Keystore. The WhatsApp backup key is never stored at all.
 *
 * Wrapped format: `[version=1][ivLength][iv][ciphertext + GCM tag]`.
 */
class KeyVault {

    fun wrap(secret: ByteArray): ByteArray = guard("protect") {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val iv = cipher.iv
        val sealed = cipher.doFinal(secret)
        val out = ByteArray(2 + iv.size + sealed.size)
        out[0] = FORMAT_VERSION
        out[1] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 2, iv.size)
        System.arraycopy(sealed, 0, out, 2 + iv.size, sealed.size)
        out
    }

    fun unwrap(blob: ByteArray): ByteArray = guard("unlock") {
        if (blob.size < 3 || blob[0] != FORMAT_VERSION) throw KeyVaultException("The archive key file is damaged")
        val ivLength = blob[1].toInt() and 0xff
        if (blob.size <= 2 + ivLength) throw KeyVaultException("The archive key file is damaged")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(TAG_BITS, blob, 2, ivLength))
        cipher.doFinal(blob, 2 + ivLength, blob.size - 2 - ivLength)
    }

    /**
     * Returns the Keystore key, creating it on first use. An existing key is never replaced:
     * that would make every archive unreadable.
     */
    @Synchronized
    private fun masterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        if (keyStore.containsAlias(ALIAS)) {
            return keyStore.getKey(ALIAS, null) as? SecretKey
                ?: throw KeyVaultException("Off-Zap's key in Android Keystore cannot be used")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private inline fun <T> guard(action: String, block: () -> T): T = try {
        block()
    } catch (e: KeyVaultException) {
        throw e
    } catch (e: GeneralSecurityException) {
        throw KeyVaultException(
            "Android Keystore could not $action the archive key. If the device's secure storage was reset, " +
                "archives created before cannot be opened any more.",
            e,
        )
    } catch (e: IOException) {
        throw KeyVaultException("Android Keystore is not available", e)
    } catch (e: ProviderException) {
        throw KeyVaultException("Android Keystore failed", e)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "offzap.archive-keys"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val FORMAT_VERSION: Byte = 1
    }
}
