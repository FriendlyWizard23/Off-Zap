package io.github.friendlywizard23.offzap.core.crypto

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.modes.GCMBlockCipher
import org.bouncycastle.crypto.modes.GCMModeCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Streaming decryptor for WhatsApp `msgstore.db.crypt15` backups.
 *
 * Databases can be several gigabytes, so nothing is held in memory: the ciphertext is
 * decrypted with BouncyCastle's AES-GCM (which, unlike Android's provider, does not buffer
 * the whole message) and inflated straight into [OutputStream]. Plaintext is therefore
 * released *before* the GCM tag has been verified; [decrypt] only returns normally after
 * the tag (and the MD5 trailer, when present) checked out. Callers must write to a
 * temporary file and delete it when an exception is thrown.
 */
class Crypt15Decryptor(private val key: Crypt15Key) {

    class Result(
        val header: Crypt15Header,
        /** True when the payload was zlib-compressed (the normal case). */
        val compressed: Boolean,
        /** True when the file ended with an MD5 checksum, which matched. */
        val checksumVerified: Boolean,
        val bytesRead: Long,
        val bytesWritten: Long,
    )

    /**
     * Decrypts the whole backup into [output] (a plain SQLite database).
     * [onProgress] receives the number of input bytes consumed and may throw to cancel.
     */
    fun decrypt(input: InputStream, output: OutputStream, onProgress: (Long) -> Unit = {}): Result {
        val md5 = MessageDigest.getInstance("MD5")
        val header = Crypt15Header.read(input, md5)
        val cipher = newCipher(header)
        val sink = PlaintextSink(output)
        try {
            var bytesRead = header.totalLength.toLong()
            // The final 16 bytes are either the MD5 trailer or the GCM tag; which one is only
            // known at EOF, so they are always held back.
            val work = ByteArray(BUFFER_BYTES + TRAILER_BYTES)
            var out = ByteArray(BUFFER_BYTES + 64)
            var held = 0
            while (true) {
                val n = input.read(work, held, BUFFER_BYTES)
                if (n < 0) break
                bytesRead += n
                val total = held + n
                val release = total - TRAILER_BYTES
                if (release > 0) {
                    md5.update(work, 0, release)
                    val needed = cipher.getUpdateOutputSize(release)
                    if (needed > out.size) out = ByteArray(needed)
                    val produced = cipher.processBytes(work, 0, release, out, 0)
                    sink.write(out, 0, produced)
                    System.arraycopy(work, release, work, 0, TRAILER_BYTES)
                    held = TRAILER_BYTES
                } else {
                    held = total
                }
                onProgress(bytesRead)
            }
            if (held < TRAILER_BYTES) {
                throw Crypt15Exception(Crypt15Exception.Reason.CORRUPTED, "The backup is truncated")
            }
            val trailer = work.copyOfRange(0, TRAILER_BYTES)
            val checksumVerified = MessageDigest.isEqual(md5.digest(), trailer)
            if (!checksumVerified) {
                // No MD5 trailer: these 16 bytes are the GCM tag itself.
                val needed = cipher.getUpdateOutputSize(TRAILER_BYTES)
                if (needed > out.size) out = ByteArray(needed)
                val produced = cipher.processBytes(trailer, 0, TRAILER_BYTES, out, 0)
                sink.write(out, 0, produced)
            }
            val last = ByteArray(cipher.getOutputSize(0))
            val lastLen = try {
                cipher.doFinal(last, 0)
            } catch (e: InvalidCipherTextException) {
                throw if (sink.recognized) {
                    Crypt15Exception(
                        Crypt15Exception.Reason.CORRUPTED,
                        "The backup failed its integrity check: it is damaged or incomplete",
                        e,
                    )
                } else {
                    wrongKey(e)
                }
            }
            sink.write(last, 0, lastLen)
            sink.finish()
            return Result(header, sink.compressed, checksumVerified, bytesRead, sink.bytesWritten)
        } finally {
            sink.release()
        }
    }

    /**
     * Quickly checks that the key matches by decrypting only the beginning of the backup
     * and looking for a SQLite header. Throws [Crypt15Exception] (reason [Crypt15Exception.Reason.WRONG_KEY]
     * on mismatch); returns the parsed header on success. This does not authenticate the file.
     */
    fun checkKey(input: InputStream, maxBytes: Int = 1024 * 1024): Crypt15Header {
        val header = Crypt15Header.read(input, null)
        val cipher = newCipher(header)
        val sink = PlaintextSink(DiscardingOutputStream)
        try {
            val buf = ByteArray(16 * 1024)
            var out = ByteArray(buf.size + 64)
            var total = 0
            while (total < maxBytes && !sink.sqliteHeaderVerified) {
                val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (n < 0) break
                total += n
                val needed = cipher.getUpdateOutputSize(n)
                if (needed > out.size) out = ByteArray(needed)
                val produced = cipher.processBytes(buf, 0, n, out, 0)
                sink.write(out, 0, produced)
            }
            if (!sink.sqliteHeaderVerified) throw wrongKey(null)
            return header
        } finally {
            sink.release()
        }
    }

    private fun newCipher(header: Crypt15Header): GCMModeCipher {
        val aesKey = key.deriveAesKey()
        try {
            val cipher = GCMBlockCipher.newInstance(AESEngine.newInstance())
            cipher.init(false, AEADParameters(KeyParameter(aesKey), TAG_BITS, header.iv))
            return cipher
        } finally {
            aesKey.fill(0)
        }
    }

    /**
     * Receives decrypted bytes, recognises zlib vs. raw SQLite from the first bytes, inflates
     * when needed and verifies that the result starts with the SQLite file header.
     */
    private class PlaintextSink(private val output: OutputStream) {
        private enum class Mode { UNDECIDED, RAW, ZLIB }

        private var mode = Mode.UNDECIDED
        private val head = ByteArray(FileSignatures.SQLITE.size)
        private var headLen = 0
        private var inflater: Inflater? = null
        private val inflateBuf = ByteArray(BUFFER_BYTES)
        private val sqliteHead = ByteArray(FileSignatures.SQLITE.size)
        private var sqliteHeadLen = 0

        var bytesWritten = 0L
            private set

        val recognized: Boolean get() = mode != Mode.UNDECIDED
        val compressed: Boolean get() = mode == Mode.ZLIB
        val sqliteHeaderVerified: Boolean get() = sqliteHeadLen == sqliteHead.size

        fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            if (mode != Mode.UNDECIDED) {
                route(b, off, len)
                return
            }
            val take = minOf(head.size - headLen, len)
            System.arraycopy(b, off, head, headLen, take)
            headLen += take
            if (headLen < head.size) return
            decide()
            route(head, 0, headLen)
            if (len > take) route(b, off + take, len - take)
        }

        fun finish() {
            if (mode == Mode.UNDECIDED) {
                throw Crypt15Exception(
                    Crypt15Exception.Reason.UNEXPECTED_CONTENT,
                    "The decrypted backup is too small to be a database",
                )
            }
            if (mode == Mode.ZLIB && inflater?.finished() != true) {
                throw Crypt15Exception(
                    Crypt15Exception.Reason.CORRUPTED,
                    "The compressed database inside the backup is incomplete",
                )
            }
            if (!sqliteHeaderVerified) {
                throw Crypt15Exception(
                    Crypt15Exception.Reason.UNEXPECTED_CONTENT,
                    "The decrypted backup is not a SQLite database",
                )
            }
            output.flush()
        }

        fun release() {
            inflater?.end()
            inflater = null
        }

        private fun decide() {
            mode = when {
                FileSignatures.isZlib(head, headLen) -> {
                    inflater = Inflater()
                    Mode.ZLIB
                }
                FileSignatures.isSqlite(head, headLen) -> Mode.RAW
                FileSignatures.isZip(head, headLen) -> throw multiFile()
                else -> throw wrongKey(null)
            }
        }

        private fun route(b: ByteArray, off: Int, len: Int) {
            if (mode == Mode.RAW) emit(b, off, len) else inflate(b, off, len)
        }

        private fun inflate(b: ByteArray, off: Int, len: Int) {
            val inf = inflater ?: return
            // Anything after the end of the zlib stream is ignored, like WhatsApp does.
            if (inf.finished()) return
            inf.setInput(b, off, len)
            while (true) {
                val n = try {
                    inf.inflate(inflateBuf)
                } catch (e: DataFormatException) {
                    throw if (bytesWritten == 0L) {
                        wrongKey(e)
                    } else {
                        Crypt15Exception(
                            Crypt15Exception.Reason.CORRUPTED,
                            "The compressed database inside the backup is damaged",
                            e,
                        )
                    }
                }
                if (n > 0) emit(inflateBuf, 0, n)
                if (inf.finished() || inf.needsInput()) return
                if (n == 0) {
                    throw Crypt15Exception(
                        Crypt15Exception.Reason.CORRUPTED,
                        "The compressed database inside the backup is damaged",
                    )
                }
            }
        }

        private fun emit(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            if (sqliteHeadLen < sqliteHead.size) {
                val take = minOf(sqliteHead.size - sqliteHeadLen, len)
                System.arraycopy(b, off, sqliteHead, sqliteHeadLen, take)
                sqliteHeadLen += take
                if (sqliteHeadLen == sqliteHead.size && !sqliteHead.contentEquals(FileSignatures.SQLITE)) {
                    // Incremental and multi-file backups are ZIP archives compressed the same way.
                    if (FileSignatures.isZip(sqliteHead)) throw multiFile()
                    throw Crypt15Exception(
                        Crypt15Exception.Reason.UNEXPECTED_CONTENT,
                        "The decrypted backup is not a SQLite database (wrong key or unexpected file)",
                    )
                }
            }
            output.write(b, off, len)
            bytesWritten += len
        }
    }

    private object DiscardingOutputStream : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    companion object {
        private const val BUFFER_BYTES = 256 * 1024
        private const val TRAILER_BYTES = 16
        private const val TAG_BITS = 128

        private fun wrongKey(cause: Throwable?) = Crypt15Exception(
            Crypt15Exception.Reason.WRONG_KEY,
            "The key does not match this backup",
            cause,
        )

        private fun multiFile() = Crypt15Exception(
            Crypt15Exception.Reason.UNSUPPORTED_MULTI_FILE,
            "This is an incremental or multi-file backup (a ZIP archive), not a full msgstore database",
        )
    }
}
