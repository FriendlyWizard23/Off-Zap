package io.github.friendlywizard23.offzap.ui.archives

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.friendlywizard23.offzap.data.ArchiveEntry
import io.github.friendlywizard23.offzap.ui.common.ConfirmDialog
import io.github.friendlywizard23.offzap.ui.common.TextInputDialog
import kotlinx.coroutines.launch

/** Operations on a whole archive, shared by the archive list and the archive details. */
class ArchiveActions(
    val rename: (ArchiveEntry) -> Unit,
    val export: (ArchiveEntry) -> Unit,
    val check: (ArchiveEntry) -> Unit,
    val delete: (ArchiveEntry) -> Unit,
)

private const val BUSY = "Another task is still running. Try again when it has finished."

/** Provides [ArchiveActions] and shows the dialogs and the file picker they need. */
@Composable
fun rememberArchiveActions(vm: ArchivesViewModel, snackbar: SnackbarHostState): ArchiveActions {
    val scope = rememberCoroutineScope()
    val archives by vm.archives.collectAsStateWithLifecycle()
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }

    fun tell(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = exportId
        exportId = null
        if (uri != null && id != null && !vm.export(id, uri)) tell(BUSY)
    }

    val renaming = renameId?.let { id -> archives?.firstOrNull { it.id == id } }
    if (renaming != null) {
        TextInputDialog(
            title = "Rename archive",
            initial = renaming.name,
            label = "Name",
            confirmLabel = "Rename",
            onConfirm = { name ->
                scope.launch {
                    if (!vm.rename(renaming.id, name)) snackbar.showSnackbar("The new name could not be saved.")
                }
            },
            onDismiss = { renameId = null },
        )
    }

    val deleting = deleteId?.let { id -> archives?.firstOrNull { it.id == id } }
    if (deleting != null) {
        ConfirmDialog(
            title = "Delete “${deleting.name}”?",
            text = "The archive and all its media files will be removed from this device. This cannot be undone.\n\n" +
                "Export the archive first if you want to keep a copy.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { if (!vm.delete(deleting.id)) tell(BUSY) },
            onDismiss = { deleteId = null },
        )
    }

    return ArchiveActions(
        rename = { entry -> renameId = entry.id },
        export = { entry ->
            if (vm.isBusy) {
                tell(BUSY)
            } else {
                exportId = entry.id
                try {
                    exportLauncher.launch(vm.exportFileName(entry))
                } catch (e: ActivityNotFoundException) {
                    exportId = null
                    tell("This device has no app to choose where to save files.")
                }
            }
        },
        check = { entry -> if (!vm.check(entry.id)) tell(BUSY) },
        delete = { entry ->
            if (vm.isBusy) {
                tell(BUSY)
            } else {
                deleteId = entry.id
            }
        },
    )
}
