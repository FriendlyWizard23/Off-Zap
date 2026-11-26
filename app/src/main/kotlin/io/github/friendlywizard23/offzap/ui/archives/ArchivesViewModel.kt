package io.github.friendlywizard23.offzap.ui.archives

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.data.ArchiveEntry
import io.github.friendlywizard23.offzap.data.DatabaseGuard
import io.github.friendlywizard23.offzap.export.ExportNames
import io.github.friendlywizard23.offzap.export.TaskState
import io.github.friendlywizard23.offzap.importer.ImportState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** The archive list and the operations on whole archives. */
class ArchivesViewModel(private val graph: AppGraph) : ViewModel() {
    val archives: StateFlow<List<ArchiveEntry>?> = graph.store.archives
    val importState: StateFlow<ImportState> = graph.importer.state
    val taskState: StateFlow<TaskState> = graph.tasks.state

    private val _sizes = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Storage used by each archive, in bytes. */
    val sizes: StateFlow<Map<String, Long>> = _sizes.asStateFlow()

    init {
        viewModelScope.launch {
            archives.collectLatest { list ->
                if (list != null) {
                    _sizes.value = withContext(Dispatchers.IO) { list.associate { it.id to sizeOf(it.files.directory) } }
                }
            }
        }
    }

    val isBusy: Boolean get() = graph.tasks.isRunning

    fun export(id: String, target: Uri): Boolean = graph.tasks.exportArchive(id, target)

    fun check(id: String): Boolean = graph.tasks.check(id)

    fun delete(id: String): Boolean = graph.tasks.delete(id)

    suspend fun rename(id: String, name: String): Boolean = graph.tasks.rename(id, name)

    fun cancelTask() = graph.tasks.cancel()

    fun acknowledgeTask() = graph.tasks.acknowledge()

    fun exportFileName(entry: ArchiveEntry): String =
        ExportNames.fileName("Off-Zap - ${entry.name} - ${LocalDate.now()}.zip", "Off-Zap archive.zip")

    private companion object {
        /** Adds up file sizes without following links (the archive links to its own database). */
        fun sizeOf(root: File): Long {
            var total = 0L
            val pending = ArrayDeque<File>()
            pending.addLast(root)
            while (pending.isNotEmpty()) {
                val file = pending.removeAt(pending.size - 1)
                if (DatabaseGuard.isSymlink(file)) continue
                if (file.isDirectory) {
                    file.listFiles()?.forEach { pending.addLast(it) }
                } else {
                    total += file.length()
                }
            }
            return total
        }
    }
}
