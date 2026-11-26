package io.github.friendlywizard23.offzap.ui.archives

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.friendlywizard23.offzap.data.ArchiveEntry
import io.github.friendlywizard23.offzap.importer.ImportState
import io.github.friendlywizard23.offzap.ui.common.ImportStatusCard
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.TaskStatusCard
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchivesScreen(
    onOpenArchive: (String) -> Unit,
    onImport: () -> Unit,
    onArchiveInfo: (String) -> Unit,
    onAbout: () -> Unit,
) {
    val graph = rememberAppGraph()
    val vm = viewModel { ArchivesViewModel(graph) }
    val archives by vm.archives.collectAsStateWithLifecycle()
    val importState by vm.importState.collectAsStateWithLifecycle()
    val taskState by vm.taskState.collectAsStateWithLifecycle()
    val sizes by vm.sizes.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val actions = rememberArchiveActions(vm, snackbar)

    // Most people keep a single archive: open it directly, once per app start.
    LaunchedEffect(archives) {
        val list = archives
        if (list != null && !graph.autoOpenHandled) {
            graph.autoOpenHandled = true
            val only = list.singleOrNull()
            if (only?.manifest != null && graph.importer.state.value is ImportState.Idle) onOpenArchive(only.id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Off-Zap") },
                colors = archiveTopBarColors(),
                actions = {
                    IconButton(onClick = onAbout) { Icon(Icons.Outlined.Info, contentDescription = "About Off-Zap") }
                },
            )
        },
        floatingActionButton = {
            if (!archives.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onImport,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Import backup") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = archives
        if (list == null) {
            LoadingBox(Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
            ) {
                item(key = "import") { ImportStatusCard(importState, onShow = onImport) }
                item(key = "task") {
                    TaskStatusCard(taskState, onCancel = vm::cancelTask, onDismiss = vm::acknowledgeTask)
                }
                if (list.isEmpty()) {
                    item(key = "welcome") { Welcome(onImport) }
                }
                items(list, key = { it.id }) { entry ->
                    ArchiveCard(
                        entry = entry,
                        size = sizes[entry.id],
                        onOpen = { onOpenArchive(entry.id) },
                        onInfo = { onArchiveInfo(entry.id) },
                        actions = actions,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveCard(
    entry: ArchiveEntry,
    size: Long?,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    actions: ArchiveActions,
) {
    val colors = LocalArchiveColors.current
    val manifest = entry.manifest
    var menu by remember { mutableStateOf(false) }
    Card(
        onClick = onOpen,
        enabled = manifest != null && entry.problem == null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Filled.Inventory2,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.padding(top = 2.dp).size(28.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (manifest != null) {
                    Detail(
                        "${Format.plural(manifest.chats, "chat", "chats")} · " +
                            Format.plural(manifest.messages, "message", "messages"),
                    )
                    val first = manifest.firstMessageAt
                    val last = manifest.lastMessageAt
                    if (first != null && last != null) Detail("${Format.date(first)} – ${Format.date(last)}")
                    if (manifest.mediaMissing > 0) {
                        Text(
                            "${Format.plural(manifest.mediaMissing, "media file", "media files")} missing",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warning,
                        )
                    }
                }
                if (size != null) Detail("${Format.bytes(size)} on this device")
                entry.problem?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (manifest != null) {
                        MenuItem("Details", Icons.Outlined.Info) { menu = false; onInfo() }
                        MenuItem("Rename", Icons.Filled.Edit) { menu = false; actions.rename(entry) }
                        MenuItem("Export…", Icons.Filled.SaveAlt) { menu = false; actions.export(entry) }
                        MenuItem("Check integrity", Icons.Filled.VerifiedUser) { menu = false; actions.check(entry) }
                    }
                    MenuItem("Delete", Icons.Filled.Delete) { menu = false; actions.delete(entry) }
                }
            }
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MenuItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
    )
}

/** First start: what Off-Zap does and what it needs. */
@Composable
private fun Welcome(onImport: () -> Unit) {
    val colors = LocalArchiveColors.current
    Column(Modifier.fillMaxWidth().padding(24.dp)) {
        Icon(Icons.Filled.Inventory2, contentDescription = null, tint = colors.accent, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("Welcome to Off-Zap", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Turn an old WhatsApp backup into a permanent, read-only archive that you can browse " +
                "without WhatsApp and without an internet connection.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(20.dp))
        Text("You will need", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Need(Icons.Filled.Storage, "The backup", "msgstore.db.crypt15, from WhatsApp/Databases")
        Need(Icons.Filled.Key, "The 64-digit encryption key", "Shown by WhatsApp when you turned on end-to-end encrypted backup")
        Need(Icons.Filled.PermMedia, "The media folder (optional)", "WhatsApp/Media, for photos, videos, voice messages and documents")
        Need(Icons.Filled.Contacts, "Contacts as CSV (optional)", "To show names instead of phone numbers")
        Spacer(Modifier.height(20.dp))
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Import a backup") }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.bubbleMeta, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Everything stays on this device. Off-Zap has no internet access.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Need(icon: ImageVector, title: String, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = LocalArchiveColors.current.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
