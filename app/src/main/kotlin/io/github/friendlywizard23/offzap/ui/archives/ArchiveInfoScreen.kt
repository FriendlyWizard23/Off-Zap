package io.github.friendlywizard23.offzap.ui.archives

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.friendlywizard23.offzap.core.archive.ArchiveManifest
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.InfoRow
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.SectionTitle
import io.github.friendlywizard23.offzap.ui.common.TaskStatusCard
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ArchiveInfoScreen(archiveId: String, onBack: () -> Unit, onDeleted: () -> Unit) {
    val graph = rememberAppGraph()
    val vm = viewModel { ArchivesViewModel(graph) }
    val archives by vm.archives.collectAsStateWithLifecycle()
    val taskState by vm.taskState.collectAsStateWithLifecycle()
    val sizes by vm.sizes.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val actions = rememberArchiveActions(vm, snackbar)
    val entry = archives?.firstOrNull { it.id == archiveId }
    val gone = archives != null && entry == null

    LaunchedEffect(gone) {
        if (gone) onDeleted()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(entry?.name ?: "Archive", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
                colors = archiveTopBarColors(),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val manifest = entry?.manifest
        when {
            entry == null -> LoadingBox(Modifier.padding(padding))
            manifest == null -> MessageBox(
                title = "This archive cannot be read",
                text = entry.problem,
                modifier = Modifier.padding(padding),
            )
            else -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
            ) {
                TaskStatusCard(taskState, onCancel = vm::cancelTask, onDismiss = vm::acknowledgeTask)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Action("Rename", Icons.Filled.Edit) { actions.rename(entry) }
                    Action("Export", Icons.Filled.SaveAlt) { actions.export(entry) }
                    Action("Check", Icons.Filled.VerifiedUser) { actions.check(entry) }
                    Action("Delete", Icons.Filled.Delete) { actions.delete(entry) }
                }
                ManifestDetails(manifest, sizes[entry.id])
            }
        }
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
        Text(label)
    }
}

@Composable
private fun ManifestDetails(manifest: ArchiveManifest, size: Long?) {
    SectionTitle("Contents")
    InfoRow("Chats", Format.count(manifest.chats))
    InfoRow("Messages", Format.count(manifest.messages))
    val first = manifest.firstMessageAt
    val last = manifest.lastMessageAt
    if (first != null && last != null) InfoRow("Period", "${Format.date(first)} – ${Format.date(last)}")
    InfoRow("People", Format.count(manifest.people))
    if (manifest.contactsInCsv > 0) {
        InfoRow(
            "Names from your contacts",
            "${Format.count(manifest.namedFromContacts)} of ${Format.plural(manifest.contactsInCsv, "contact", "contacts")} in the CSV file",
        )
    }

    SectionTitle("Media files")
    InfoRow("Expected", Format.count(manifest.mediaExpected))
    InfoRow("Archived and verified", Format.count(manifest.mediaVerified))
    if (manifest.mediaUnverified > 0) InfoRow("Archived, matched by name and size", Format.count(manifest.mediaUnverified))
    if (manifest.mediaMismatched > 0) {
        InfoRow("Archived, but different from what WhatsApp recorded", Format.count(manifest.mediaMismatched))
    }
    InfoRow("Missing", Format.count(manifest.mediaMissing))
    InfoRow("Size of the media files", Format.bytes(manifest.mediaBytes))
    Text(
        "“Verified” files have exactly the checksum WhatsApp recorded. Missing files were not in the " +
            "media folder during the import; their messages still show a preview when WhatsApp kept one.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )

    SectionTitle("Storage")
    if (size != null) InfoRow("Space used on this device", Format.bytes(size))
    InfoRow(
        "Original WhatsApp database",
        if (manifest.hasSourceCopy) "Kept inside the archive (encrypted) and included in exports" else "Not kept",
    )
    Text(
        "The archive is stored in Off-Zap's private storage, encrypted with a key protected by the " +
            "Android Keystore. Uninstalling Off-Zap or clearing its data deletes it: export it to keep a copy.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )

    SectionTitle("Source")
    InfoRow("Imported", Format.dateTime(manifest.createdAt))
    manifest.sourceFileName?.let { InfoRow("File", it) }
    InfoRow(
        "Format",
        when (manifest.sourceFormat) {
            ArchiveManifest.SOURCE_CRYPT15 -> "Encrypted WhatsApp backup (crypt15)"
            ArchiveManifest.SOURCE_SQLITE -> "Decrypted WhatsApp database"
            else -> manifest.sourceFormat
        },
    )
    manifest.whatsappVersion?.let { InfoRow("WhatsApp version", it) }
    manifest.deviceModel?.let { InfoRow("Device", it) }
    manifest.schema?.let { InfoRow("Database layout", it) }
    InfoRow("Imported with", "Off-Zap ${manifest.appVersion}")
    HorizontalDivider(Modifier.padding(top = 8.dp))
    InfoRow("Archive id", manifest.id)
}
