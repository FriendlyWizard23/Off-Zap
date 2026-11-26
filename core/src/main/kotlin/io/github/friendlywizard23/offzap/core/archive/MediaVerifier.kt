package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.util.Hex
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Checks that the media files of an archive are intact. Files stored by [MediaArchiver] are
 * named after their SHA-256, so each one can be verified without any other information.
 */
object MediaVerifier {

    class Result(
        val checked: Int,
        /** Paths that no longer exist. */
        val missing: List<String>,
        /** Paths whose content no longer matches their name (or that cannot be read). */
        val damaged: List<String>,
    ) {
        val intact: Boolean get() = missing.isEmpty() && damaged.isEmpty()
    }

    /**
     * Verifies [paths] (relative to [directory]). [progress] receives the number of files
     * checked so far.
     * @throws ImportCancelledException when [cancelled] returns true.
     */
    fun verify(
        directory: File,
        paths: Collection<String>,
        progress: (Int) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): Result {
        val missing = ArrayList<String>()
        val damaged = ArrayList<String>()
        val buffer = ByteArray(64 * 1024)
        var checked = 0
        for (path in paths) {
            if (cancelled()) throw ImportCancelledException()
            val file = File(directory, path)
            if (!file.isFile) {
                missing += path
            } else {
                val expected = hashFromName(path)
                if (expected != null && sha256(file, buffer) != expected) damaged += path
            }
            checked++
            progress(checked)
        }
        return Result(checked, missing, damaged)
    }

    /** The SHA-256 encoded in a stored file name, or null for names not made by [MediaArchiver]. */
    fun hashFromName(path: String): String? {
        val name = path.substringAfterLast('/').substringBefore('.')
        return name.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    private fun sha256(file: File, buffer: ByteArray): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        Hex.encode(digest.digest())
    } catch (e: IOException) {
        null
    }
}
