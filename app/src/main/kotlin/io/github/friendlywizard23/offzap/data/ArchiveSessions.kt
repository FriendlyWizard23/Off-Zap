package io.github.friendlywizard23.offzap.data

import android.content.Context
import androidx.annotation.WorkerThread
import io.github.friendlywizard23.offzap.data.db.ArchiveDatabase
import io.github.friendlywizard23.offzap.data.sql.SqlCipher
import io.github.friendlywizard23.offzap.security.KeyVault
import io.github.friendlywizard23.offzap.security.KeyVaultException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Opens archive databases on demand and keeps them open while the app runs. The database key
 * is unwrapped with Android Keystore when an archive is opened; the raw key is wiped right after
 * it has been turned into the SQLCipher passphrase.
 */
class ArchiveSessions(
    private val context: Context,
    private val store: ArchiveStore,
    private val keyVault: KeyVault,
) {
    private val lock = Any()
    private val open = HashMap<String, ArchiveDatabase>()

    /** @throws ArchiveUnavailableException when the archive cannot be opened. */
    suspend fun database(id: String): ArchiveDatabase = withContext(Dispatchers.IO) { databaseBlocking(id) }

    /** Like [database], for code that already runs on a background thread. */
    @WorkerThread
    fun databaseBlocking(id: String): ArchiveDatabase {
        synchronized(lock) {
            val files = store.files(id)
            val cached = open[id]
            if (cached != null) {
                if (cached.isOpen && DatabaseGuard.isIntact(files)) return cached
                open.remove(id)
                closeQuietly(cached)
            }
            val database = openArchive(files)
            open[id] = database
            return database
        }
    }

    fun close(id: String) {
        synchronized(lock) { open.remove(id) }?.let { closeQuietly(it) }
    }

    fun closeAll() {
        val all = synchronized(lock) { open.values.toList().also { open.clear() } }
        all.forEach { closeQuietly(it) }
    }

    /**
     * Runs [block] with the SQLCipher passphrase of archive [id] (for example to read the kept
     * copy of the original database). The passphrase is wiped when [block] returns.
     */
    @WorkerThread
    fun <T> withPassphrase(id: String, block: (ByteArray) -> T): T {
        val passphrase = passphrase(store.files(id))
        try {
            return block(passphrase)
        } finally {
            passphrase.fill(0)
        }
    }

    private fun openArchive(files: ArchiveFiles): ArchiveDatabase {
        if (!files.directory.isDirectory) throw ArchiveUnavailableException("This archive no longer exists.")
        // The open helper keeps this passphrase for the lifetime of the database.
        val passphrase = passphrase(files)
        return DatabaseGuard.open(files) { path -> ArchiveDatabase.build(context, path, passphrase) }
    }

    private fun passphrase(files: ArchiveFiles): ByteArray {
        val wrapped = try {
            files.keyFile.readBytes()
        } catch (e: IOException) {
            throw ArchiveUnavailableException("The archive key is missing or unreadable.", e)
        }
        val key = try {
            keyVault.unwrap(wrapped)
        } catch (e: KeyVaultException) {
            throw ArchiveUnavailableException(e.message ?: "The archive key could not be unlocked.", e)
        }
        return try {
            SqlCipher.rawKeyPassphrase(key)
        } finally {
            key.fill(0)
        }
    }

    private fun closeQuietly(database: ArchiveDatabase) {
        try {
            database.close()
        } catch (ignored: RuntimeException) {
        }
    }
}
