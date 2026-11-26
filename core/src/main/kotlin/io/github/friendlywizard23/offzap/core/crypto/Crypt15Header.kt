package io.github.friendlywizard23.offzap.core.crypto

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * The unencrypted prefix of a `.crypt15` file.
 *
 * On-disk layout (as written by WhatsApp):
 * ```
 * varint  prefixSize            protobuf varint (1 byte below 128, 2 bytes for 128..16383, ...)
 * bytes   BackupPrefix          protobuf message, prefixSize bytes
 * bytes   ciphertext            AES-256-GCM, zlib-compressed SQLite database
 * bytes   tag[16]               GCM authentication tag
 * bytes   md5[16]               MD5 of every preceding byte (absent in multi-file backups)
 * ```
 * BackupPrefix fields used here: 1 key_type_deprecated, 2 wa_provided_key_data (Crypt14),
 * 3 e2ee_key_data { 1 encryption_iv }, 4 backup_metadata { 1 app_version, 2 device_model,
 * 3 jid_suffix, 4 backup_version }, 6 key_type_new.
 */
class Crypt15Header(
    iv: ByteArray,
    /** WhatsApp KeyType: 1 E2EE (legacy marker), 2 password, 3 64-digit key, 4 passkey. */
    val keyType: Int?,
    val appVersion: String?,
    val deviceModel: String?,
    /** Last two digits of the account's phone number. */
    val jidSuffix: String?,
    val backupVersion: Int?,
    /** Bytes taken by the size varint and the prefix. */
    val totalLength: Int,
) {
    private val ivBytes = iv.copyOf()
    val iv: ByteArray get() = ivBytes.copyOf()

    companion object {
        const val IV_BYTES = 16
        private const val MAX_PREFIX_BYTES = 64 * 1024

        const val KEY_TYPE_E2EE_DEPRECATED = 1
        const val KEY_TYPE_E2EE_PASSWORD = 2
        const val KEY_TYPE_E2EE_ENCRYPTION_KEY = 3
        const val KEY_TYPE_E2EE_PASSKEY = 4

        /**
         * Reads the prefix from [input], leaving it positioned at the first ciphertext byte.
         * Every byte consumed is also fed to [md5], which covers the whole file except its trailer.
         */
        fun read(input: InputStream, md5: MessageDigest? = null): Crypt15Header {
            val sizeBytes = ByteArrayOutputStream(5)
            var size = 0L
            var shift = 0
            while (true) {
                val b = input.read()
                if (b < 0) {
                    throw Crypt15Exception(
                        Crypt15Exception.Reason.NOT_A_BACKUP,
                        if (shift == 0) "The file is empty" else "The file ends inside its header",
                    )
                }
                sizeBytes.write(b)
                size = size or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift >= 35) throw notABackup()
            }
            if (size <= 0 || size > MAX_PREFIX_BYTES) throw notABackup()
            val prefix = ByteArray(size.toInt())
            readFully(input, prefix)
            md5?.update(sizeBytes.toByteArray())
            md5?.update(prefix)
            return parse(prefix, sizeBytes.size() + prefix.size)
        }

        internal fun parse(prefix: ByteArray, totalLength: Int): Crypt15Header {
            val fields = try {
                ProtoReader(prefix).readAll()
            } catch (e: Crypt15Exception) {
                throw notABackup(e)
            }
            var keyTypeOld: Int? = null
            var keyTypeNew: Int? = null
            var hasCrypt14Data = false
            var iv: ByteArray? = null
            var appVersion: String? = null
            var deviceModel: String? = null
            var jidSuffix: String? = null
            var backupVersion: Int? = null

            for (f in fields) {
                when {
                    f.number == 1 && f.wireType == ProtoReader.WIRE_VARINT -> keyTypeOld = f.varint.toInt()
                    f.number == 2 && f.bytes != null -> hasCrypt14Data = true
                    f.number == 3 && f.bytes != null -> {
                        for (sub in ProtoReader(f.bytes).readAll()) {
                            if (sub.number == 1 && sub.bytes != null) iv = sub.bytes
                        }
                    }
                    f.number == 4 && f.bytes != null -> {
                        // Informational only; never fail the import because of it.
                        try {
                            for (sub in ProtoReader(f.bytes).readAll()) {
                                when (sub.number) {
                                    1 -> appVersion = sub.bytes?.let { String(it, Charsets.UTF_8) }
                                    2 -> deviceModel = sub.bytes?.let { String(it, Charsets.UTF_8) }
                                    3 -> jidSuffix = sub.bytes?.let { String(it, Charsets.UTF_8) }
                                    4 -> if (sub.wireType == ProtoReader.WIRE_VARINT) backupVersion = sub.varint.toInt()
                                }
                            }
                        } catch (e: Crypt15Exception) {
                        }
                    }
                    f.number == 6 && f.wireType == ProtoReader.WIRE_VARINT -> keyTypeNew = f.varint.toInt()
                }
            }

            val foundIv = iv
            if (foundIv == null || foundIv.isEmpty()) {
                if (hasCrypt14Data) {
                    throw Crypt15Exception(
                        Crypt15Exception.Reason.UNSUPPORTED_CRYPT14,
                        "This is a .crypt14 backup. Only end-to-end encrypted .crypt15 backups are supported",
                    )
                }
                throw notABackup()
            }
            if (foundIv.size != IV_BYTES) {
                throw Crypt15Exception(
                    Crypt15Exception.Reason.MALFORMED_HEADER,
                    "Unexpected IV length ${foundIv.size} (expected $IV_BYTES)",
                )
            }
            return Crypt15Header(
                iv = foundIv,
                keyType = keyTypeNew ?: keyTypeOld,
                appVersion = appVersion,
                deviceModel = deviceModel,
                jidSuffix = jidSuffix,
                backupVersion = backupVersion,
                totalLength = totalLength,
            )
        }

        private fun notABackup(cause: Throwable? = null) = Crypt15Exception(
            Crypt15Exception.Reason.NOT_A_BACKUP,
            "This file is not a WhatsApp .crypt15 backup",
            cause,
        )

        internal fun readFully(input: InputStream, dest: ByteArray) {
            var off = 0
            while (off < dest.size) {
                val n = input.read(dest, off, dest.size - off)
                if (n < 0) throw Crypt15Exception(Crypt15Exception.Reason.NOT_A_BACKUP, "The file ends inside its header")
                off += n
            }
        }
    }
}
