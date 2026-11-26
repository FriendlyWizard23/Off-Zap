package io.github.friendlywizard23.offzap.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.appGraph
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.export.TaskKind
import io.github.friendlywizard23.offzap.export.TaskState
import io.github.friendlywizard23.offzap.importer.ImportState
import io.github.friendlywizard23.offzap.ui.images.ArchiveAvatar
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors

@Composable
fun rememberAppGraph(): AppGraph {
    val context = LocalContext.current
    return remember(context) { context.appGraph }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

fun chatKindIcon(kind: ChatKind): ImageVector = when (kind) {
    ChatKind.GROUP -> Icons.Filled.Group
    ChatKind.BROADCAST, ChatKind.CHANNEL -> Icons.Filled.Campaign
    ChatKind.STATUS -> Icons.Filled.DonutLarge
    ChatKind.INDIVIDUAL, ChatKind.OTHER -> Icons.Filled.Person
}

/** A chat's picture, or WhatsApp's grey silhouette when the archive has none. */
@Composable
fun ChatAvatar(
    archiveId: String,
    chatId: Long,
    hasAvatar: Boolean,
    kind: ChatKind,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalArchiveColors.current
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(colors.avatarBackground),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = chatKindIcon(kind),
            contentDescription = null,
            tint = colors.avatarForeground,
            modifier = Modifier.size(size * 0.62f),
        )
        if (hasAvatar) {
            AsyncImage(
                model = ArchiveAvatar(archiveId, chatId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
fun rememberHighlighted(highlighted: Highlighted): AnnotatedString {
    val color = LocalArchiveColors.current.searchMatch
    return remember(highlighted, color) {
        buildAnnotatedString {
            append(highlighted.text)
            for (range in highlighted.ranges) {
                addStyle(SpanStyle(background = color, fontWeight = FontWeight.SemiBold), range.first, range.last + 1)
            }
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** A centered explanation for empty or failed screens. */
@Composable
fun MessageBox(
    title: String,
    text: String?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = LocalArchiveColors.current.accent, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            action()
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = LocalArchiveColors.current.accent,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun ProgressBar(fraction: Float?, modifier: Modifier = Modifier) {
    if (fraction == null) {
        LinearProgressIndicator(modifier = modifier.fillMaxWidth())
    } else {
        val value = fraction.coerceIn(0f, 1f)
        LinearProgressIndicator(progress = { value }, modifier = modifier.fillMaxWidth())
    }
}

@Composable
fun StatusCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun CardActions(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { content() }
}

@Composable
private fun Outcome(success: Boolean, message: String) {
    val colors = LocalArchiveColors.current
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = if (success) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (success) "Done" else "Attention",
            tint = if (success) colors.accent else colors.warning,
        )
        Spacer(Modifier.width(12.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Progress or outcome of an export, check or deletion. */
@Composable
fun TaskStatusCard(state: TaskState, onCancel: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    when (state) {
        TaskState.Idle -> Unit
        is TaskState.Running -> StatusCard(modifier) {
            Text(state.title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(12.dp))
            ProgressBar(state.fraction)
            if (state.detail != null) {
                Spacer(Modifier.height(8.dp))
                Text(state.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.kind != TaskKind.DELETE) {
                CardActions {
                    TextButton(onClick = onCancel, enabled = !state.cancelling) {
                        Text(if (state.cancelling) "Cancelling…" else "Cancel")
                    }
                }
            }
        }
        is TaskState.Done -> StatusCard(modifier) {
            Outcome(state.success, state.message)
            CardActions { TextButton(onClick = onDismiss) { Text("OK") } }
        }
    }
}

/** A small summary of the import, shown outside the wizard; [onShow] opens the wizard. */
@Composable
fun ImportStatusCard(state: ImportState, onShow: () -> Unit, modifier: Modifier = Modifier) {
    when (state) {
        ImportState.Idle -> Unit
        is ImportState.Running -> StatusCard(modifier) {
            Text("Importing a backup", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                state.progress.stage.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            ProgressBar(state.progress.fraction)
            CardActions { TextButton(onClick = onShow) { Text("Show") } }
        }
        is ImportState.Finished -> StatusCard(modifier) {
            Outcome(true, "“${state.result.manifest.name}” was imported.")
            CardActions { TextButton(onClick = onShow) { Text("Show") } }
        }
        is ImportState.Failed -> StatusCard(modifier) {
            Outcome(false, "The import failed.")
            CardActions { TextButton(onClick = onShow) { Text("Show") } }
        }
        ImportState.Cancelled -> StatusCard(modifier) {
            Outcome(false, "The import was cancelled. Nothing was saved.")
            CardActions { TextButton(onClick = onShow) { Text("OK") } }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    maxLength: Int = 80,
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.take(maxLength) },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm(value.trim())
                },
                enabled = value.isNotBlank(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
