package io.github.friendlywizard23.offzap.export

import android.net.Uri
import android.os.Build
import android.os.SystemClock
import io.github.friendlywizard23.offzap.core.archive.MediaVerifier
import io.github.friendlywizard23.offzap.data.ArchiveSessions
import io.github.friendlywizard23.offzap.data.ArchiveStore
import io.github.friendlywizard23.offzap.data.ArchiveUnavailableException
import io.github.friendlywizard23.offzap.data.sql.quickCheck
import io.github.friendlywizard23.offzap.importer.ArchiveImporter
import io.github.friendlywizard23.offzap.util.Format
import io.github.friendlywizard23.offzap.work.ForegroundWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException
import java.util.zip.ZipException

enum class TaskKind(val noun: String) {
    EXPORT("Export"),
    EXPORT_CHAT("Export"),
    CHECK("Check"),
    DELETE("Deletion"),
}

sealed interface TaskState {
    data object Idle : TaskState

    class Running(
        val archiveId: String,
        val kind: TaskKind,
        val title: String,
        val fraction: Float?,
        val detail: String?,
        val cancelling: Boolean,
    ) : TaskState

    class Done(
        val archiveId: String,
        val kind: TaskKind,
        val title: String,
        val message: String,
        val success: Boolean,
    ) : TaskState
}

/**
 * Long operations on existing archives: export, integrity check and deletion. One runs at a
 * time, in the app scope, under the foreground-service notification.
 */
class ArchiveTasks(
    private val exporter: ArchiveExporter,
    private val store: ArchiveStore,
    private val sessions: ArchiveSessions,
    private val work: ForegroundWork,
    private val scope: CoroutineScope,
) {
    private class Outcome(val message: String, val success: Boolean)

    private val _state = MutableStateFlow<TaskState>(TaskState.Idle)
    val state: StateFlow<TaskState> = _state.asStateFlow()

    @Volatile
    private var cancelRequested = false

    val isRunning: Boolean get() = _state.value is TaskState.Running

    fun exportArchive(id: String, target: Uri): Boolean {
        val name = nameOf(id)
        return launch(id, TaskKind.EXPORT, "Exporting “$name”") { report, cancelled ->
            val summary = exporter.exportArchive(id, target, report, cancelled)
            val parts = ArrayList<String>()
            parts += "Exported ${Format.plural(summary.chats, "chat", "chats")}, " +
                "${Format.plural(summary.messages, "message", "messages")} and " +
                "${Format.plural(summary.mediaFiles, "media file", "media files")}."
            if (summary.mediaMissing > 0) {
                parts += "${Format.plural(summary.mediaMissing, "media file was", "media files were")} missing from the archive."
            }
            summary.databaseProblem?.let { parts += "The WhatsApp database is not included because $it." }
            Outcome(parts.joinToString(" "), summary.mediaMissing == 0)
        }
    }

    fun exportChat(id: String, chatId: Long, chatTitle: String, target: Uri, includeMedia: Boolean): Boolean =
        launch(id, TaskKind.EXPORT_CHAT, "Exporting “$chatTitle”") { report, cancelled ->
            val summary = exporter.exportChat(id, chatId, target, includeMedia, report, cancelled)
            val media = if (includeMedia) " and ${Format.plural(summary.mediaFiles, "media file", "media files")}" else ""
            val missing = if (summary.mediaMissing > 0) {
                " ${Format.plural(summary.mediaMissing, "media file was", "media files were")} missing from the archive."
            } else {
                ""
            }
            Outcome("Exported ${Format.plural(summary.messages, "message", "messages")}$media.$missing", summary.mediaMissing == 0)
        }

    /** Checks the archive database with SQLite's quick_check and every media file against its SHA-256. */
    fun check(id: String): Boolean {
        val name = nameOf(id)
        return launch(id, TaskKind.CHECK, "Checking “$name”") { report, cancelled ->
            report(null, "Checking the database")
            val database = sessions.databaseBlocking(id)
            val problems = database.openHelper.readableDatabase.quickCheck()
            if (cancelled()) throw CancellationException()
            val paths = database.dao().mediaFiles()
            val result = MediaVerifier.verify(
                store.files(id).mediaDirectory,
                paths,
                progress = { checked ->
                    report(
                        if (paths.isEmpty()) null else checked.toFloat() / paths.size,
                        "${Format.count(checked)} of ${Format.plural(paths.size, "media file", "media files")}",
                    )
                },
                cancelled = cancelled,
            )
            val parts = ArrayList<String>()
            parts += if (problems.isEmpty()) "The database is intact." else "The database is damaged (${problems.first()})."
            parts += when {
                result.intact -> if (paths.isEmpty()) {
                    "The archive has no media files."
                } else {
                    "All ${Format.plural(paths.size, "media file is", "media files are")} intact."
                }
                else -> buildString {
                    if (result.missing.isNotEmpty()) {
                        append(Format.plural(result.missing.size, "media file is", "media files are")).append(" missing. ")
                    }
                    if (result.damaged.isNotEmpty()) {
                        append(Format.plural(result.damaged.size, "media file is", "media files are")).append(" damaged. ")
                    }
                    append("Export the archive to keep what is left, and keep the original backup if you still have it.")
                }
            }
            Outcome(parts.joinToString(" "), problems.isEmpty() && result.intact)
        }
    }

    fun delete(id: String): Boolean {
        val name = nameOf(id)
        return launch(id, TaskKind.DELETE, "Deleting “$name”") { report, _ ->
            report(null, null)
            sessions.close(id)
            store.delete(id)
            Outcome("“$name” was deleted.", true)
        }
    }

    /** Renames an archive; returns false if the new name could not be saved. */
    suspend fun rename(id: String, name: String): Boolean = withContext(Dispatchers.IO) {
        try {
            store.rename(id, name.trim())
            true
        } catch (e: Exception) {
            false
        }
    }

    fun cancel() {
        cancelRequested = true
        val current = _state.value
        if (current is TaskState.Running && current.kind != TaskKind.DELETE) {
            _state.compareAndSet(
                current,
                TaskState.Running(current.archiveId, current.kind, current.title, current.fraction, current.detail, true),
            )
        }
    }

    /** Clears the outcome of the last task once it has been shown. */
    @Synchronized
    fun acknowledge() {
        if (_state.value is TaskState.Done) _state.value = TaskState.Idle
    }

    private fun nameOf(id: String) = store.entry(id)?.name ?: "archive"

    @Synchronized
    private fun launch(
        id: String,
        kind: TaskKind,
        title: String,
        block: (report: (Float?, String?) -> Unit, cancelled: () -> Boolean) -> Outcome,
    ): Boolean {
        if (_state.value is TaskState.Running) return false
        cancelRequested = false
        _state.value = TaskState.Running(id, kind, title, null, null, false)
        val task = work.begin(title)
        scope.launch(Dispatchers.IO) {
            var lastReport = 0L
            val report: (Float?, String?) -> Unit = { fraction, detail ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastReport >= REPORT_INTERVAL_MS) {
                    lastReport = now
                    _state.value = TaskState.Running(id, kind, title, fraction, detail, cancelRequested)
                    task.update(detail, fraction)
                }
            }
            val outcome = try {
                block(report) { cancelRequested && kind != TaskKind.DELETE }
            } catch (e: CancellationException) {
                Outcome("${kind.noun} cancelled.", false)
            } catch (e: Exception) {
                Outcome(errorMessage(kind, e), false)
            } catch (e: OutOfMemoryError) {
                Outcome("${kind.noun} failed: the device ran out of memory.", false)
            } finally {
                task.finish()
            }
            _state.value = TaskState.Done(id, kind, title, outcome.message, outcome.success)
        }
        return true
    }

    private fun errorMessage(kind: TaskKind, e: Exception): String = when {
        ArchiveImporter.isOutOfSpace(e) -> "${kind.noun} failed: there is not enough free storage."
        e is ExportException || e is ArchiveUnavailableException -> e.message ?: "${kind.noun} failed."
        e is SecurityException -> "${kind.noun} failed: Off-Zap has no access to the selected location."
        e is ZipException && Build.VERSION.SDK_INT < Build.VERSION_CODES.N ->
            "${kind.noun} failed: this Android version cannot write ZIP files larger than 4 GB or with more " +
                "than 65,535 files. Export single chats instead."
        else -> "${kind.noun} failed: ${e.message ?: e.javaClass.simpleName}"
    }

    private companion object {
        const val REPORT_INTERVAL_MS = 200L
    }
}
