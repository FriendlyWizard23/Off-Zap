package io.github.friendlywizard23.offzap.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** Helpers for files chosen with the Storage Access Framework. */
object Documents {

    class Info(val name: String?, val size: Long?)

    /** Display name and size of [uri]; both may be unknown. */
    fun info(resolver: ContentResolver, uri: Uri): Info {
        var name: String? = null
        var size: Long? = null
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !c.isNull(nameIndex)) name = c.getString(nameIndex)
                    if (sizeIndex >= 0 && !c.isNull(sizeIndex)) size = c.getLong(sizeIndex).takeIf { it >= 0 }
                }
            }
        } catch (ignored: RuntimeException) {
            // Some providers reject queries they do not understand; the information is optional.
        }
        return Info(name, size)
    }

    fun open(resolver: ContentResolver, uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw FileNotFoundException("The selected file could not be opened")

    /** Reads at most [limit] bytes from the start of [uri]. */
    fun readHead(resolver: ContentResolver, uri: Uri, limit: Int): ByteArray = open(resolver, uri).use { input ->
        val buffer = ByteArray(limit)
        var total = 0
        while (total < limit) {
            val n = input.read(buffer, total, limit - total)
            if (n < 0) break
            total += n
        }
        buffer.copyOf(total)
    }

    /** Reads the whole document, refusing documents larger than [maxBytes]. */
    fun readAll(resolver: ContentResolver, uri: Uri, maxBytes: Int): ByteArray = open(resolver, uri).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IOException("The file is too large (more than ${Format.bytes(maxBytes.toLong())})")
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }
}
