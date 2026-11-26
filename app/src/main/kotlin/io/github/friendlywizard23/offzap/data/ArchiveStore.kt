package io.github.friendlywizard23.offzap.data

import android.content.Context
import androidx.annotation.WorkerThread
import io.github.friendlywizard23.offzap.core.archive.ArchiveManifest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** An archive folder as found on disk. [problem] explains why it cannot be opened, if so. */
class ArchiveEntry(
    val id: String,
    val files: ArchiveFiles,
    val manifest: ArchiveManifest?,
    val problem: String?,
) {
    val name: String get() = manifest?.name ?: "Unreadable archive"
}

/**
 * The archives in the app's private storage (`files/archives/`). The list is kept in memory and
 * refreshed after every change; all methods do file I/O and must not run on the main thread.
 */
class ArchiveStore(context: Context) {
    private val root = File(context.filesDir, ROOT_DIRECTORY)
    private val _archives = MutableStateFlow<List<ArchiveEntry>?>(null)

    /** Archives, newest first; null until the first [refresh]. */
    val archives: StateFlow<List<ArchiveEntry>?> = _archives.asStateFlow()

    fun files(id: String): ArchiveFiles = ArchiveFiles(id, File(root, id))

    fun entry(id: String): ArchiveEntry? = _archives.value?.firstOrNull { it.id == id }

    @WorkerThread
    @Synchronized
    fun refresh() {
        val folders = root.listFiles { file -> file.isDirectory && !file.name.startsWith(".") }.orEmpty()
        _archives.value = folders.map { load(it) }
            .sortedWith(compareByDescending<ArchiveEntry> { it.manifest?.createdAt ?: 0L }.thenBy { it.id })
    }

    /** Creates the folder in which a new archive is built. */
    @WorkerThread
    fun createIncoming(id: String): ArchiveFiles {
        val folder = File(root, INCOMING_PREFIX + id)
        DatabaseGuard.deleteTree(folder)
        if (!folder.mkdirs()) throw IOException("Could not create a folder in the app's storage")
        return ArchiveFiles(id, folder)
    }

    /** Moves a completely built archive into place. */
    @WorkerThread
    @Synchronized
    fun commit(incoming: ArchiveFiles): ArchiveFiles {
        val target = files(incoming.id)
        if (!incoming.directory.renameTo(target.directory)) throw IOException("Could not store the new archive")
        refresh()
        return target
    }

    /** Discards an unfinished archive. */
    @WorkerThread
    fun discard(incoming: ArchiveFiles) {
        DatabaseGuard.deleteTree(incoming.directory)
    }

    /** Deletes an archive. Its database must be closed first (ArchiveSessions.close). */
    @WorkerThread
    @Synchronized
    fun delete(id: String) {
        val folder = File(root, id)
        val trash = File(root, DELETING_PREFIX + id)
        // Renaming first makes the deletion appear atomic even if the app is stopped half-way.
        val doomed = if (folder.exists() && folder.renameTo(trash)) trash else folder
        DatabaseGuard.deleteTree(doomed)
        refresh()
        if (doomed.exists()) throw IOException("Some files of the archive could not be deleted")
    }

    @WorkerThread
    @Synchronized
    fun rename(id: String, name: String) {
        val files = files(id)
        val manifest = files.manifest.inputStream().use { ArchiveManifest.read(it) }
        writeManifest(files, manifest.withName(name))
        refresh()
    }

    /** Writes the manifest atomically: a crash leaves either the old or the new file. */
    @WorkerThread
    fun writeManifest(files: ArchiveFiles, manifest: ArchiveManifest) {
        val temp = File(files.directory, ArchiveManifest.FILE_NAME + ".tmp")
        FileOutputStream(temp).use { output ->
            manifest.write(output)
            output.flush()
            output.fd.sync()
        }
        if (!temp.renameTo(files.manifest)) {
            temp.delete()
            throw IOException("Could not save the archive description")
        }
    }

    /** Removes leftovers of imports and deletions that were interrupted. */
    @WorkerThread
    fun cleanUp() {
        root.listFiles { file -> file.name.startsWith(INCOMING_PREFIX) || file.name.startsWith(DELETING_PREFIX) }
            ?.forEach { DatabaseGuard.deleteTree(it) }
    }

    private fun load(folder: File): ArchiveEntry {
        val files = ArchiveFiles(folder.name, folder)
        val manifest = try {
            files.manifest.inputStream().use { ArchiveManifest.read(it) }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        val problem = when {
            manifest == null -> "The archive description (manifest) is missing or damaged."
            manifest.formatVersion > ArchiveManifest.CURRENT_FORMAT ->
                "This archive was created by a newer version of Off-Zap. Update the app to open it."
            !files.keyFile.isFile -> "The archive key is missing."
            !files.database.isFile -> "The archive database is missing."
            else -> null
        }
        return ArchiveEntry(folder.name, files, manifest, problem)
    }

    companion object {
        const val ROOT_DIRECTORY = "archives"
        private const val INCOMING_PREFIX = ".incoming-"
        private const val DELETING_PREFIX = ".deleting-"
    }
}
