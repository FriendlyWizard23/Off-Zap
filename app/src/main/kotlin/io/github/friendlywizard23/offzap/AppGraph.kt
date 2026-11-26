package io.github.friendlywizard23.offzap

import android.content.Context
import android.content.Intent
import io.github.friendlywizard23.offzap.data.ArchiveSessions
import io.github.friendlywizard23.offzap.data.ArchiveStore
import io.github.friendlywizard23.offzap.export.ArchiveExporter
import io.github.friendlywizard23.offzap.export.ArchiveTasks
import io.github.friendlywizard23.offzap.importer.ArchiveImporter
import io.github.friendlywizard23.offzap.importer.ImportController
import io.github.friendlywizard23.offzap.security.KeyVault
import io.github.friendlywizard23.offzap.work.ForegroundWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Creates and holds the app-wide objects. Off-Zap is small enough that a hand-written graph is
 * clearer than a dependency-injection framework.
 */
class AppGraph(context: Context) {
    val context: Context = context.applicationContext

    /** Work that must outlive a screen (imports, exports) runs here. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val keyVault = KeyVault()
    val store = ArchiveStore(this.context)
    val sessions = ArchiveSessions(this.context, store, keyVault)
    val work = ForegroundWork(this.context)
    val importer = ImportController(ArchiveImporter(this.context, store, keyVault), store, work, scope)
    val tasks = ArchiveTasks(ArchiveExporter(this.context, store, sessions), store, sessions, work, scope)

    /** Set once the archive list has opened the only archive automatically, see ArchivesScreen. */
    @Volatile
    var autoOpenHandled = false

    /** Folder for files handed to other apps ("Open with…"); emptied on every start. */
    val shareDirectory: File get() = File(context.cacheDir, "shared")

    fun onStartup() {
        scope.launch(Dispatchers.IO) {
            // Nothing can be running yet, so leftovers of an interrupted import, export or
            // deletion are removed, together with folder permissions the import still held.
            store.cleanUp()
            shareDirectory.deleteRecursively()
            File(context.cacheDir, ArchiveExporter.TEMP_DIRECTORY).deleteRecursively()
            releaseFolderPermissions()
            store.refresh()
        }
    }

    private fun releaseFolderPermissions() {
        val resolver = context.contentResolver
        for (permission in resolver.persistedUriPermissions) {
            try {
                resolver.releasePersistableUriPermission(permission.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (ignored: SecurityException) {
            }
        }
    }
}
