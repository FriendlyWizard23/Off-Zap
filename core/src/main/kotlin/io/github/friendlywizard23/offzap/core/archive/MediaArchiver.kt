package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.media.MediaFile
import io.github.friendlywizard23.offzap.core.media.MediaIndex
import io.github.friendlywizard23.offzap.core.msgstore.WaMedia
import io.github.friendlywizard23.offzap.core.util.Base64Codec
import io.github.friendlywizard23.offzap.core.util.Hex
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/** Opens a file of the user's media folder for reading. */
fun interface MediaOpener {
    /**
     * @throws IOException, [SecurityException] or [IllegalArgumentException] when the file cannot
     *   be opened; the file is then treated as unreadable.
     */
    fun open(file: MediaFile): InputStream
}

/** Writing into the archive failed, typically because the device is out of storage. Aborts the import. */
class MediaStorageException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Where the file of a message ended up. [path] is relative to the archive's media folder. */
class ArchivedMedia(val state: MediaState, val path: String?) {
    companion object {
        val NONE = ArchivedMedia(MediaState.NONE, null)
        val MISSING = ArchivedMedia(MediaState.MISSING, null)
    }
}

/**
 * Copies the files of media messages from the user's media folder into an archive.
 *
 * Files are stored by content, as `ab/abcdef….ext` named after their SHA-256: identical files
 * are stored once, and any file can be checked again later with [MediaVerifier]. The user's
 * folder is only read, never modified.
 *
 * WhatsApp records the SHA-256 of most media files (`message_media.file_hash`). When it did, a
 * file is archived as [MediaState.VERIFIED] only if its content matches; the file is looked up
 * by name and, if it was renamed, among files of the same size. A file with the expected name
 * and size but different content is still kept, flagged [MediaState.MISMATCHED], so nothing
 * that may belong to the chat is lost. Without a recorded hash, the best name match of the
 * recorded size is kept as [MediaState.UNVERIFIED].
 *
 * Not thread-safe: one archiver serves one import.
 */
class MediaArchiver(
    private val index: MediaIndex,
    private val opener: MediaOpener,
    /** The archive's media folder; created if needed. */
    private val directory: File,
    private val cancelled: () -> Boolean = { false },
) {
    private val storedByHash = HashMap<String, String>()

    // MediaFile uses identity equality, and the index hands out the same instances every time.
    private val hashByFile = HashMap<MediaFile, String>()
    private val unreadable = HashSet<MediaFile>()
    private val temp = File(directory, TEMP_NAME)
    private val buffer = ByteArray(BUFFER_SIZE)
    private var storedBytes = 0L

    /** Distinct files stored so far. */
    val storedFiles: Int get() = storedByHash.size

    /** Bytes stored so far. */
    val bytes: Long get() = storedBytes

    /** Files of the media folder that could not be read. */
    val unreadableFiles: Int get() = unreadable.size

    init {
        if (!directory.isDirectory && !directory.mkdirs()) throw MediaStorageException("Cannot create the media folder")
    }

    fun archive(media: WaMedia): ArchivedMedia {
        checkCancelled()
        val size = media.fileSize?.takeIf { it > 0L }
        val expected = expectedHash(media.fileHash)
        if (expected != null) storedByHash[expected]?.let { return ArchivedMedia(MediaState.VERIFIED, it) }
        val candidates = index.candidates(media.filePath, media.mediaName, size)
            .filter { it.size > 0L && it !in unreadable }
            .take(MAX_NAME_CANDIDATES)
        return if (expected != null) findVerified(expected, size, candidates) else findUnverified(size, candidates)
    }

    /**
     * Removes the temporary file and flushes every stored file to disk, so the archive survives
     * a power loss right after the import.
     */
    fun finish() {
        temp.delete()
        for (relative in storedByHash.values) {
            try {
                RandomAccessFile(File(directory, relative), "rw").use { it.fd.sync() }
            } catch (e: IOException) {
                throw MediaStorageException("Cannot save a media file", e)
            }
        }
    }

    private fun findUnverified(size: Long?, candidates: List<MediaFile>): ArchivedMedia {
        for (file in candidates) {
            if (size != null && file.size != size) continue
            val known = hashByFile[file]
            if (known != null) storedByHash[known]?.let { return ArchivedMedia(MediaState.UNVERIFIED, it) }
            val copy = copyToTemp(file) ?: continue
            if (size != null && copy.length != size) {
                temp.delete()
                continue
            }
            return ArchivedMedia(MediaState.UNVERIFIED, store(copy.hash, file))
        }
        return ArchivedMedia.MISSING
    }

    private fun findVerified(expected: String, size: Long?, candidates: List<MediaFile>): ArchivedMedia {
        var lookalike: MediaFile? = null
        for (file in candidates) {
            val known = hashByFile[file]
            if (known == null) {
                val copy = copyToTemp(file) ?: continue
                if (copy.hash == expected) return ArchivedMedia(MediaState.VERIFIED, store(copy.hash, file))
                temp.delete()
            } else if (known == expected) {
                copyExpected(file, expected)?.let { return ArchivedMedia(MediaState.VERIFIED, it) }
                continue
            }
            if (lookalike == null && size != null && file.size == size) lookalike = file
        }
        // The file may have been renamed: look for the content among files of the same size.
        if (size != null) {
            for (file in index.sameSize(size, SAME_SIZE_LIMIT)) {
                if (file in unreadable || file in candidates) continue
                val hash = hashByFile[file] ?: hashOnly(file) ?: continue
                if (hash == expected) copyExpected(file, expected)?.let { return ArchivedMedia(MediaState.VERIFIED, it) }
            }
        }
        if (lookalike != null) keepLookalike(lookalike, size)?.let { return ArchivedMedia(MediaState.MISMATCHED, it) }
        return ArchivedMedia.MISSING
    }

    /** Copies a file already known to hash to [expected], checking the content again while copying. */
    private fun copyExpected(file: MediaFile, expected: String): String? {
        val copy = copyToTemp(file) ?: return null
        if (copy.hash != expected) {
            temp.delete()
            return null
        }
        return store(copy.hash, file)
    }

    private fun keepLookalike(file: MediaFile, size: Long?): String? {
        hashByFile[file]?.let { known -> storedByHash[known]?.let { return it } }
        val copy = copyToTemp(file) ?: return null
        if (size != null && copy.length != size) {
            temp.delete()
            return null
        }
        return store(copy.hash, file)
    }

    private class Copy(val hash: String, val length: Long)

    /** Copies [file] to the temporary file while hashing it; null when the file cannot be read. */
    private fun copyToTemp(file: MediaFile): Copy? {
        val digest = sha256()
        var length = 0L
        var complete = false
        try {
            val output = try {
                FileOutputStream(temp)
            } catch (e: IOException) {
                throw MediaStorageException("Cannot write to the archive", e)
            }
            try {
                complete = read(file) { n ->
                    digest.update(buffer, 0, n)
                    try {
                        output.write(buffer, 0, n)
                    } catch (e: IOException) {
                        throw MediaStorageException("Cannot write to the archive", e)
                    }
                    length += n
                }
            } finally {
                try {
                    output.close()
                } catch (e: IOException) {
                    complete = false
                    throw MediaStorageException("Cannot write to the archive", e)
                }
            }
        } finally {
            if (!complete) temp.delete()
        }
        if (!complete) return null
        val hash = Hex.encode(digest.digest())
        hashByFile[file] = hash
        return Copy(hash, length)
    }

    private fun hashOnly(file: MediaFile): String? {
        val digest = sha256()
        if (!read(file) { n -> digest.update(buffer, 0, n) }) return null
        return Hex.encode(digest.digest()).also { hashByFile[file] = it }
    }

    /**
     * Reads [file] into [buffer], calling [onChunk] with the number of bytes read each time.
     * Returns false when the file cannot be opened or read; exceptions thrown by [onChunk]
     * (storage errors, cancellation) propagate.
     */
    private fun read(file: MediaFile, onChunk: (Int) -> Unit): Boolean {
        val input = try {
            opener.open(file)
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        if (input == null) {
            unreadable += file
            return false
        }
        try {
            var chunks = 0
            while (true) {
                val n = try {
                    input.read(buffer)
                } catch (e: IOException) {
                    unreadable += file
                    return false
                }
                if (n < 0) return true
                if (n > 0) onChunk(n)
                if (++chunks % CANCEL_CHECK_CHUNKS == 0) checkCancelled()
            }
        } finally {
            try {
                input.close()
            } catch (ignored: IOException) {
                // Everything was read already.
            }
        }
    }

    private fun store(hash: String, file: MediaFile): String {
        storedByHash[hash]?.let {
            temp.delete()
            return it
        }
        val relative = hash.substring(0, 2) + "/" + hash + extension(file.name)
        val target = File(directory, relative)
        val folder = target.parentFile
        if (folder != null && !folder.isDirectory && !folder.mkdirs()) {
            throw MediaStorageException("Cannot create a media folder")
        }
        val length = temp.length()
        if (!temp.renameTo(target)) throw MediaStorageException("Cannot store a media file")
        storedByHash[hash] = relative
        storedBytes += length
        return relative
    }

    private fun checkCancelled() {
        if (cancelled()) throw ImportCancelledException()
    }

    companion object {
        /** Name of the file being copied; never part of a finished archive. */
        const val TEMP_NAME = ".copy.tmp"
        private const val BUFFER_SIZE = 64 * 1024
        private const val CANCEL_CHECK_CHUNKS = 64
        private const val MAX_NAME_CANDIDATES = 4
        private const val SAME_SIZE_LIMIT = 16

        private fun sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")

        /** Hex SHA-256 from WhatsApp's Base64 `file_hash`; null when absent or malformed. */
        fun expectedHash(fileHash: String?): String? {
            val bytes = fileHash?.let { Base64Codec.decodeOrNull(it.trim()) } ?: return null
            return if (bytes.size == 32) Hex.encode(bytes) else null
        }

        /** ".jpg" for "IMG-1.JPG"; empty when the name has no plain alphanumeric extension. */
        fun extension(name: String): String {
            val dot = name.lastIndexOf('.')
            if (dot <= 0 || dot == name.length - 1) return ""
            val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
            return if (ext.length <= 10 && ext.all { it in 'a'..'z' || it in '0'..'9' }) ".$ext" else ""
        }
    }
}
