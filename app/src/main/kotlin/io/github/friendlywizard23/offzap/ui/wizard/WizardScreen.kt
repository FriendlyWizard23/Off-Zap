package io.github.friendlywizard23.offzap.ui.wizard

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.friendlywizard23.offzap.core.crypto.Crypt15Key
import io.github.friendlywizard23.offzap.importer.ImportResult
import io.github.friendlywizard23.offzap.importer.ImportState
import io.github.friendlywizard23.offzap.importer.SourceFormat
import io.github.friendlywizard23.offzap.importer.SourceInspection
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.InfoRow
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.ProgressBar
import io.github.friendlywizard23.offzap.ui.common.SectionTitle
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format

/** A crypt15 backup has no registered MIME type, so the pickers show every file. */
private val ANY_FILE = arrayOf("*/*")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WizardScreen(onBack: () -> Unit, onOpenArchive: (String) -> Unit) {
    val graph = rememberAppGraph()
    val vm = viewModel { WizardViewModel(graph) }
    val importState by vm.importState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val notice = vm.notice

    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            vm.noticeShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Import a backup") },
                navigationIcon = { BackButton(onBack) },
                colors = archiveTopBarColors(),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (val state = importState) {
            ImportState.Idle -> WizardForm(vm, modifier)
            is ImportState.Running -> RunningPanel(state, onCancel = vm::cancelImport, modifier = modifier)
            is ImportState.Finished -> FinishedPanel(
                result = state.result,
                modifier = modifier,
                onOpen = {
                    vm.finish()
                    onOpenArchive(state.result.archiveId)
                },
                onClose = {
                    vm.finish()
                    onBack()
                },
            )
            is ImportState.Failed -> MessageBox(
                title = "The import failed",
                text = state.message + "\n\nNothing was saved.",
                modifier = modifier,
                icon = Icons.Filled.ErrorOutline,
                action = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(onClick = vm::editAgain) { Text("Change and try again") }
                        TextButton(
                            onClick = {
                                vm.finish()
                                onBack()
                            },
                        ) { Text("Close") }
                    }
                },
            )
            ImportState.Cancelled -> MessageBox(
                title = "Import cancelled",
                text = "Nothing was saved.",
                modifier = modifier,
                icon = Icons.Outlined.Info,
                action = { Button(onClick = vm::editAgain) { Text("Back to the import") } },
            )
        }
    }
}

private fun <I> ActivityResultLauncher<I>.launchOrReport(input: I, vm: WizardViewModel) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        vm.showNotice("This device has no app for selecting files and folders.")
    }
}

@Composable
private fun WizardForm(vm: WizardViewModel, modifier: Modifier) {
    val pickDatabase = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.selectDatabase(uri)
    }
    val pickKeyFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.selectKeyFile(uri)
    }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.selectMediaFolder(uri)
    }
    val pickContacts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.selectContacts(uri)
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Text(
            "Off-Zap reads the backup on this device and turns it into an archive that you can browse " +
                "offline. Nothing is uploaded anywhere.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        DatabaseStep(vm.database, onSelect = { pickDatabase.launchOrReport(ANY_FILE, vm) })
        KeyStep(vm, onSelectFile = { pickKeyFile.launchOrReport(ANY_FILE, vm) })
        MediaStep(vm.media, onSelect = { pickMedia.launchOrReport(null, vm) }, onClear = vm::clearMediaFolder)
        ContactsStep(vm.contacts, onSelect = { pickContacts.launchOrReport(ANY_FILE, vm) }, onClear = vm::clearContacts)
        ArchiveStep(vm)
        Column(Modifier.padding(16.dp)) {
            Button(
                onClick = { vm.start() },
                enabled = vm.canStart,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("Start import") }
            startHint(vm)?.let {
                Spacer(Modifier.height(8.dp))
                Hint(it)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Hint("Everything happens on this device. Off-Zap has no internet access and does not store the key.")
            }
        }
    }
}

private fun startHint(vm: WizardViewModel): String? {
    val db = vm.database
    return when {
        vm.canStart -> null
        db !is DatabaseState.Ready -> "Select the backup file to continue."
        db.inspection.format == SourceFormat.CRYPT15 && vm.keyStatus != KeyStatus.MATCHES ->
            "Enter the key of this backup to continue."
        vm.name.isBlank() -> "Enter a name for the archive."
        else -> "Wait until the selected files have been checked."
    }
}

@Composable
private fun StepCard(
    number: Int,
    title: String,
    done: Boolean,
    optional: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalArchiveColors.current
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (done) colors.accent else MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) {
                        Icon(Icons.Filled.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(18.dp))
                    } else {
                        Text(
                            number.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (optional) {
                    Text(
                        "Optional",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun Checking(text: String) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Problem(text: String, warning: Boolean = false) {
    val color = if (warning) LocalArchiveColors.current.warning else MaterialTheme.colorScheme.error
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(
            if (warning) Icons.Filled.Warning else Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun SelectedItem(icon: ImageVector, title: String, detail: String?, detailIsWarning: Boolean = false, onClear: (() -> Unit)? = null) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = LocalArchiveColors.current.accent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (detailIsWarning) LocalArchiveColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (onClear != null) {
            IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Remove") }
        }
    }
}

@Composable
private fun SelectButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.padding(top = 4.dp)) {
        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun DatabaseStep(state: DatabaseState, onSelect: () -> Unit) {
    StepCard(1, "WhatsApp backup", done = state is DatabaseState.Ready) {
        Hint(
            "Select msgstore.db.crypt15. WhatsApp keeps it in Android/media/com.whatsapp/WhatsApp/Databases, " +
                "or in WhatsApp/Databases on older phones. Older backups such as msgstore-2024-01-31.1.db.crypt15 " +
                "work too.",
        )
        when (state) {
            DatabaseState.None -> Unit
            DatabaseState.Inspecting -> Checking("Reading the file…")
            is DatabaseState.Invalid -> Problem(state.message)
            is DatabaseState.Ready -> DatabaseDetails(state.inspection)
        }
        SelectButton(if (state is DatabaseState.Ready) "Select another file" else "Select backup file", onSelect)
    }
}

@Composable
private fun DatabaseDetails(inspection: SourceInspection) {
    val header = inspection.header
    val kind = if (inspection.format == SourceFormat.SQLITE) "Decrypted database" else "Encrypted backup"
    val origin = header?.appVersion?.let { version ->
        "Made by WhatsApp $version" + (header.deviceModel?.let { " on $it" } ?: "")
    }
    SelectedItem(
        icon = Icons.Filled.Storage,
        title = inspection.name ?: "Selected file",
        detail = listOfNotNull(kind, inspection.size?.let { Format.bytes(it) }, origin).joinToString(" · "),
    )
    if (inspection.protectedByAccountSecret) {
        Problem(
            "WhatsApp protected this backup with a password or passkey. Off-Zap cannot use the password itself: " +
                "it needs the backup's encryption key, for example the encrypted_backup.key file of the phone " +
                "that made the backup.",
            warning = true,
        )
    }
}

@Composable
private fun KeyStep(vm: WizardViewModel, onSelectFile: () -> Unit) {
    val status = vm.keyStatus
    StepCard(2, "Encryption key", done = status == KeyStatus.MATCHES || status == KeyStatus.NOT_NEEDED) {
        if (status == KeyStatus.NOT_NEEDED) {
            Hint("Not needed: the selected database is not encrypted.")
        } else {
            Hint(
                "The 64-digit key that WhatsApp showed when you turned on end-to-end encrypted backup. " +
                    "It is only used for this import.",
            )
            Spacer(Modifier.height(8.dp))
            val fileName = vm.keyFileName
            if (fileName == null) {
                KeyField(vm)
                TextButton(onClick = onSelectFile) {
                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Use a key file instead")
                }
            } else {
                SelectedItem(Icons.Filled.Key, fileName, "Key file", onClear = vm::clearKeyFile)
                KeyStatusLine(status, vm.digitCount, vm.keyMessage)
            }
        }
    }
}

@Composable
private fun KeyField(vm: WizardViewModel) {
    val status = vm.keyStatus
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = vm.keyText,
        onValueChange = vm::updateKeyText,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("64-digit key") },
        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        // A password field keeps keyboards from learning or suggesting the key.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        ),
        singleLine = !visible,
        maxLines = if (visible) 4 else 1,
        isError = status == KeyStatus.INVALID || status == KeyStatus.WRONG || status == KeyStatus.FAILED,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Hide key" else "Show key",
                )
            }
        },
        supportingText = { KeyStatusText(status, vm.digitCount, vm.keyMessage) },
    )
}

@Composable
private fun KeyStatusLine(status: KeyStatus, digits: Int, message: String?) {
    Row(Modifier.padding(vertical = 4.dp)) { KeyStatusText(status, digits, message) }
}

@Composable
private fun KeyStatusText(status: KeyStatus, digits: Int, message: String?) {
    val colors = LocalArchiveColors.current
    val text = when (status) {
        KeyStatus.NOT_NEEDED -> "Not needed"
        KeyStatus.EMPTY -> "Type or paste the 64 characters (0–9, a–f); spaces are ignored."
        KeyStatus.INCOMPLETE -> "$digits of ${Crypt15Key.HEX_DIGITS} digits"
        KeyStatus.INVALID ->
            if (digits > Crypt15Key.HEX_DIGITS) {
                "Too many digits: $digits of ${Crypt15Key.HEX_DIGITS}"
            } else {
                "The key contains only the digits 0–9 and the letters a–f."
            }
        KeyStatus.UNCHECKED -> "The key will be checked once the backup is selected."
        KeyStatus.CHECKING -> "Checking the key…"
        KeyStatus.MATCHES -> "This key opens the backup."
        KeyStatus.WRONG -> "This key does not open this backup. Check the digits, or select the backup that belongs to it."
        KeyStatus.FAILED -> message ?: "The key could not be checked."
    }
    val color = when (status) {
        KeyStatus.MATCHES -> colors.accent
        KeyStatus.INVALID, KeyStatus.WRONG, KeyStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(text, color = color, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun OptionalInputView(state: OptionalInput, icon: ImageVector, onClear: () -> Unit) {
    when (state) {
        OptionalInput.None -> Unit
        OptionalInput.Checking -> Checking("Checking…")
        is OptionalInput.Invalid -> Problem(state.message)
        is OptionalInput.Ready -> SelectedItem(icon, state.label, state.summary, state.warning, onClear)
    }
}

@Composable
private fun MediaStep(state: OptionalInput, onSelect: () -> Unit, onClear: () -> Unit) {
    StepCard(3, "Media folder", done = state is OptionalInput.Ready, optional = true) {
        Hint(
            "Select WhatsApp's Media folder to keep photos, videos, voice messages, documents and stickers. " +
                "It is usually Android/media/com.whatsapp/WhatsApp/Media, or WhatsApp/Media on older phones. " +
                "Without it, only the small previews stored in the backup are shown.",
        )
        OptionalInputView(state, Icons.Filled.Folder, onClear)
        SelectButton(if (state is OptionalInput.Ready) "Select another folder" else "Select folder", onSelect)
    }
}

@Composable
private fun ContactsStep(state: OptionalInput, onSelect: () -> Unit, onClear: () -> Unit) {
    StepCard(4, "Contacts", done = state is OptionalInput.Ready, optional = true) {
        Hint(
            "A CSV file with names and phone numbers, to show names instead of numbers. In Google Contacts, " +
                "choose Export › Google CSV; files from other address books and spreadsheets work too.",
        )
        OptionalInputView(state, Icons.Filled.Contacts, onClear)
        SelectButton(if (state is OptionalInput.Ready) "Select another file" else "Select CSV file", onSelect)
    }
}

@Composable
private fun ArchiveStep(vm: WizardViewModel) {
    StepCard(5, "Archive", done = vm.name.isNotBlank()) {
        OutlinedTextField(
            value = vm.name,
            onValueChange = vm::updateName,
            label = { Text("Name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = vm.keepSource, role = Role.Switch, onValueChange = vm::updateKeepSource),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Keep the original database", style = MaterialTheme.typography.bodyLarge)
                Hint(
                    "Stores an encrypted copy of WhatsApp's own database in the archive and its exports, so " +
                        "that no detail is lost. Needs extra space.",
                )
            }
            Switch(checked = vm.keepSource, onCheckedChange = null)
        }
    }
}

@Composable
private fun RunningPanel(state: ImportState.Running, onCancel: () -> Unit, modifier: Modifier) {
    val progress = state.progress
    Column(modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text("Importing", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(24.dp))
        Text(progress.stage.label, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        ProgressBar(progress.fraction)
        progress.detail?.let {
            Spacer(Modifier.height(8.dp))
            Hint(it)
        }
        Spacer(Modifier.height(24.dp))
        Hint(
            "You can leave this screen or use other apps: the import continues in the background. " +
                "Large backups with many media files can take a while.",
        )
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel, enabled = !state.cancelling) {
            Text(if (state.cancelling) "Cancelling…" else "Cancel import")
        }
    }
}

@Composable
private fun FinishedPanel(result: ImportResult, modifier: Modifier, onOpen: () -> Unit, onClose: () -> Unit) {
    val manifest = result.manifest
    val colors = LocalArchiveColors.current
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.accent, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text("Your archive is ready", style = MaterialTheme.typography.headlineSmall)
                Text(manifest.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        InfoRow("Chats", Format.count(manifest.chats))
        InfoRow("Messages", Format.count(manifest.messages))
        val first = manifest.firstMessageAt
        val last = manifest.lastMessageAt
        if (first != null && last != null) InfoRow("Period", "${Format.date(first)} – ${Format.date(last)}")
        val archived = manifest.mediaVerified + manifest.mediaUnverified + manifest.mediaMismatched
        InfoRow("Media files", "${Format.count(archived)} of ${Format.count(manifest.mediaExpected)} archived")
        if (manifest.contactsInCsv > 0) {
            InfoRow("Names from your contacts", Format.plural(manifest.namedFromContacts, "person", "people"))
        }
        if (result.warnings.isNotEmpty()) {
            SectionTitle("Good to know")
            for (warning in result.warnings) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.warning, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(warning, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Open archive") }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Close") }
        Hint(
            "The archive no longer needs the backup, the key or the media folder. To keep a copy outside " +
                "Off-Zap, export it from the archive list.",
            modifier = Modifier.padding(16.dp),
        )
    }
}
