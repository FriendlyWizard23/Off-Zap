package io.github.friendlywizard23.offzap.importer

import io.github.friendlywizard23.offzap.data.ArchiveStore
import io.github.friendlywizard23.offzap.work.ForegroundWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.CancellationException

sealed interface ImportState {
    data object Idle : ImportState

    class Running(val progress: ImportProgress, val cancelling: Boolean) : ImportState

    class Finished(val result: ImportResult) : ImportState

    class Failed(val message: String) : ImportState

    data object Cancelled : ImportState
}

/**
 * Runs at most one import at a time, independently of the screens: the wizard can be left and
 * reopened while the import continues under a foreground-service notification.
 */
class ImportController(
    private val importer: ArchiveImporter,
    private val store: ArchiveStore,
    private val work: ForegroundWork,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state.asStateFlow()

    @Volatile
    private var cancelRequested = false

    /**
     * Starts importing. Returns false when another import is still running. The controller owns
     * [request]'s key from now on and wipes it when the import ends.
     */
    @Synchronized
    fun start(request: ImportRequest): Boolean {
        if (_state.value is ImportState.Running) {
            request.key?.wipe()
            return false
        }
        cancelRequested = false
        _state.value = ImportState.Running(ImportProgress(ImportStage.PREPARING, null, null), cancelling = false)
        val task = work.begin("Importing “${request.name}”")
        scope.launch(Dispatchers.IO) {
            val outcome: ImportState = try {
                val result = importer.importArchive(
                    request,
                    onProgress = { progress ->
                        _state.value = ImportState.Running(progress, cancelRequested)
                        val label = progress.stage.label
                        task.update(progress.detail?.let { "$label · $it" } ?: label, progress.fraction)
                    },
                    cancelled = { cancelRequested },
                )
                ImportState.Finished(result)
            } catch (e: CancellationException) {
                ImportState.Cancelled
            } catch (e: Exception) {
                ImportState.Failed(ImportErrors.message(e))
            } catch (e: OutOfMemoryError) {
                ImportState.Failed(ImportErrors.message(e))
            } finally {
                request.key?.wipe()
                task.finish()
                store.refresh()
            }
            _state.value = outcome
        }
        return true
    }

    /** Asks the running import to stop; it removes everything it created. */
    fun cancel() {
        cancelRequested = true
        val current = _state.value
        if (current is ImportState.Running) _state.compareAndSet(current, ImportState.Running(current.progress, true))
    }

    /** Clears a finished, failed or cancelled import once the user has seen the outcome. */
    @Synchronized
    fun acknowledge() {
        if (_state.value !is ImportState.Running) _state.value = ImportState.Idle
    }
}
