package io.github.friendlywizard23.offzap.export

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CancellationException
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExportCancelledException : CancellationException("Export cancelled")

/**
 * Writes a ZIP file entry by entry. Media files are stored without compression (they are
 * already compressed); text is deflated.
 */
internal class ZipWriter(private val raw: OutputStream) : Closeable {
    private val zip = ZipOutputStream(BufferedOutputStream(raw, BUFFER_BYTES))
    private val buffer = ByteArray(COPY_BYTES)

    fun text(path: String, text: String, time: Long) {
        entry(path, compress = true, time = time) { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** Copies [file] into the entry [path]; [onBytes] receives each chunk's length. */
    fun file(
        path: String,
        file: File,
        compress: Boolean,
        time: Long,
        cancelled: () -> Boolean,
        onBytes: (Int) -> Unit = {},
    ) {
        FileInputStream(file).use { input ->
            entry(path, compress, time) { out ->
                while (true) {
                    if (cancelled()) throw ExportCancelledException()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    onBytes(n)
                }
            }
        }
    }

    /** Writes one entry whose content [block] produces; the stream passed to it must not be kept. */
    fun <T> entry(path: String, compress: Boolean, time: Long, block: (OutputStream) -> T): T {
        zip.setLevel(if (compress) Deflater.DEFAULT_COMPRESSION else Deflater.NO_COMPRESSION)
        val entry = ZipEntry(path)
        entry.time = time.coerceAtLeast(MIN_DOS_TIME)
        zip.putNextEntry(entry)
        val result = block(EntryStream(zip))
        zip.closeEntry()
        return result
    }

    /** Completes the ZIP file and asks the storage provider to write it to disk. */
    fun finish() {
        zip.finish()
        zip.flush()
        syncQuietly(raw)
    }

    override fun close() = zip.close()

    /** Passes writes on without buffering and ignores close(), which would end the whole ZIP file. */
    private class EntryStream(private val target: OutputStream) : FilterOutputStream(target) {
        override fun write(b: ByteArray, off: Int, len: Int) = target.write(b, off, len)

        override fun close() = Unit
    }

    companion object {
        private const val BUFFER_BYTES = 256 * 1024
        private const val COPY_BYTES = 64 * 1024

        /** 1980-01-02 UTC: ZIP timestamps cannot go further back. */
        private const val MIN_DOS_TIME = 315_619_200_000L

        fun syncQuietly(output: OutputStream) {
            if (output !is FileOutputStream) return
            try {
                output.fd.sync()
            } catch (e: IOException) {
                // Not every storage provider supports it; closing the stream still saves the data.
            }
        }
    }
}
