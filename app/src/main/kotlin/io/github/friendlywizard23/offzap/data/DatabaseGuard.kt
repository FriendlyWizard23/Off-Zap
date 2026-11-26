package io.github.friendlywizard23.offzap.data

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.room.RoomDatabase
import java.io.File

/** The archive cannot be opened; the message is meant for the user. */
class ArchiveUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Keeps SQLite's corruption handler away from archive databases.
 *
 * When Android's SQLite layer (and SQLCipher's copy of it) meets a file it cannot read, for
 * example a damaged page or a key that does not match, its default `DatabaseErrorHandler`
 * deletes the database file and, during an open, silently creates an empty database in its
 * place. An archive must never be deleted because of a read error, so:
 *
 * 1. Room opens the database through the symbolic link `archive.db -> db/archive.db`. If the
 *    handler fires while opening, it deletes only the link; the empty database created in its
 *    place is detected (the path is no longer a link), removed, and the link is restored.
 * 2. The `db/` folder is write-protected, so the handler cannot delete the real files (SQLite
 *    reports the resolved path of an open database). Archives are never written after the
 *    import, so reading works in a protected folder. Only when an open fails without SQLite
 *    rejecting the file is the folder made writable for one more attempt: SQLite sometimes
 *    writes while opening (Android records the device language in every database, and an
 *    interrupted write is rolled back on the next open), which may need a journal file there.
 */
object DatabaseGuard {

    private sealed class Attempt<out T> {
        class Opened<T>(val database: T) : Attempt<T>()

        /** The open failed, but SQLite did not reject the database file. */
        class Failed(val cause: Throwable) : Attempt<Nothing>()

        /** SQLite rejected the database file: it is damaged, or the key does not match. */
        object Rejected : Attempt<Nothing>()
    }

    /** Opens the archive database of [files] with [build], which receives the path to open. */
    fun <T : RoomDatabase> open(files: ArchiveFiles, build: (File) -> T): T {
        val folder = files.databaseDirectory
        if (!files.database.isFile) throw ArchiveUnavailableException("The archive database is missing.")
        lock(folder)
        when (val first = attempt(files, build)) {
            is Attempt.Opened -> return first.database
            is Attempt.Rejected -> throw unreadable(null)
            is Attempt.Failed -> Unit
        }
        unlock(folder)
        try {
            return when (val second = attempt(files, build)) {
                is Attempt.Opened -> second.database
                is Attempt.Rejected -> throw unreadable(null)
                is Attempt.Failed -> throw unreadable(second.cause)
            }
        } finally {
            lock(folder)
        }
    }

    private fun <T : RoomDatabase> attempt(files: ArchiveFiles, build: (File) -> T): Attempt<T> {
        createLink(files)
        val link = files.databaseLink
        val database = build(link)
        val failure = try {
            // Room opens lazily; open now so that problems surface here.
            database.openHelper.writableDatabase
            null
        } catch (e: RuntimeException) {
            e
        }
        val intact = isSymlink(link)
        if (failure == null && intact) return Attempt.Opened(database)
        try {
            database.close()
        } catch (ignored: RuntimeException) {
        }
        // When SQLite rejected the file while opening, it replaced the link with a new, empty
        // database. The archive itself is untouched in db/.
        restoreLink(files)
        return if (!intact || failure == null) Attempt.Rejected else Attempt.Failed(failure)
    }

    private fun unreadable(cause: Throwable?) = ArchiveUnavailableException(
        "The archive database could not be opened. It may be damaged, or its key no longer matches.",
        cause,
    )

    /** True while the link opened by [open] is still in place. */
    fun isIntact(files: ArchiveFiles): Boolean = isSymlink(files.databaseLink)

    /** Creates the link to the database of a new archive. */
    fun createLink(files: ArchiveFiles) {
        val link = files.databaseLink
        if (isSymlink(link)) return
        removeImpostor(link)
        try {
            Os.symlink("${ArchiveFiles.DATABASE_DIRECTORY}/${ArchiveFiles.DATABASE_FILE}", link.path)
        } catch (e: ErrnoException) {
            throw ArchiveUnavailableException("Off-Zap could not protect the archive database (${e.message}).", e)
        }
    }

    /** Write-protects the database folder of an archive. */
    fun lock(folder: File) {
        folder.setWritable(false, false)
    }

    fun unlock(folder: File) {
        folder.setWritable(true, true)
    }

    /** Deletes [root] and everything below it, unlocking protected folders. Links are not followed. */
    fun deleteTree(root: File): Boolean {
        if (!isSymlink(root) && root.isDirectory) {
            unlock(root)
            root.listFiles()?.forEach { deleteTree(it) }
        }
        return root.delete() || !exists(root)
    }

    fun isSymlink(file: File): Boolean = try {
        OsConstants.S_ISLNK(Os.lstat(file.path).st_mode)
    } catch (e: ErrnoException) {
        false
    }

    private fun restoreLink(files: ArchiveFiles) {
        try {
            createLink(files)
        } catch (ignored: ArchiveUnavailableException) {
        }
    }

    /** Removes a regular file that took the place of the link (the empty database of a failed open). */
    private fun removeImpostor(link: File) {
        if (exists(link) && !isSymlink(link)) {
            link.delete()
            File(link.path + "-journal").delete()
        }
    }

    private fun exists(file: File): Boolean = try {
        Os.lstat(file.path)
        true
    } catch (e: ErrnoException) {
        false
    }
}
