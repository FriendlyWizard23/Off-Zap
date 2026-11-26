package io.github.friendlywizard23.offzap.ui.chat

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.github.friendlywizard23.offzap.core.archive.FieldCodec
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.export.TaskKind
import io.github.friendlywizard23.offzap.export.TaskState
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.ChatAvatar
import io.github.friendlywizard23.offzap.ui.common.FileOpener
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.TaskStatusCard
import io.github.friendlywizard23.offzap.ui.common.archiveErrorMessage
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private const val HIGHLIGHT_MS = 2500L
private const val LOAD_TIMEOUT_MS = 5000L
private const val BUSY = "Another export, check or deletion is running. Try again when it has finished."
private val PLACEHOLDER_HEIGHT = 56.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    archiveId: String,
    chatId: Long,
    focusMessageId: Long?,
    onBack: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    onSearch: () -> Unit,
    onChatInfo: () -> Unit,
) {
    val graph = rememberAppGraph()
    val vm = viewModel { ChatViewModel(graph, archiveId, chatId, focusMessageId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val task by vm.taskState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = remember(snackbar, scope) { { text -> scope.launch { snackbar.showSnackbar(text) } } }

    // Voice messages stop when the screen is left or the app goes to the background.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.audio.pause() }

    fun export(target: Uri?, includeMedia: Boolean) {
        val chat = (vm.state.value as? ChatViewModel.State.Ready)?.chat
        when {
            target == null -> Unit
            chat == null -> notify("The chat is not loaded yet. Try again.")
            !vm.export(chat, target, includeMedia) -> notify(BUSY)
        }
    }

    val exportText = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
        export(it, includeMedia = false)
    }
    val exportZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        export(it, includeMedia = true)
    }

    fun chooseExportFile(includeMedia: Boolean) {
        val chat = (state as? ChatViewModel.State.Ready)?.chat ?: return
        val name = vm.exportFileName(chat, includeMedia)
        try {
            if (includeMedia) exportZip.launch(name) else exportText.launch(name)
        } catch (e: ActivityNotFoundException) {
            notify("No app on this device can create files.")
        }
    }

    Scaffold(
        topBar = {
            ChatTopBar(
                archiveId = archiveId,
                state = state,
                onBack = onBack,
                onSearch = onSearch,
                onChatInfo = onChatInfo,
                onExport = ::chooseExportFile,
            )
        },
        bottomBar = { ReadOnlyBar() },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(LocalArchiveColors.current.chatBackground),
        ) {
            when (val s = state) {
                ChatViewModel.State.Loading -> LoadingBox()
                is ChatViewModel.State.Failed -> MessageBox(
                    title = "This chat cannot be opened",
                    text = s.message,
                    icon = Icons.Filled.ErrorOutline,
                )
                is ChatViewModel.State.Ready -> Messages(vm, s, archiveId, onOpenMedia, notify)
            }
            if (isChatExport(task, archiveId)) {
                TaskStatusCard(
                    state = task,
                    onCancel = vm::cancelTask,
                    onDismiss = vm::acknowledgeTask,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

private fun isChatExport(task: TaskState, archiveId: String): Boolean = when (task) {
    TaskState.Idle -> false
    is TaskState.Running -> task.archiveId == archiveId && task.kind == TaskKind.EXPORT_CHAT
    is TaskState.Done -> task.archiveId == archiveId && task.kind == TaskKind.EXPORT_CHAT
}

@Composable
private fun Messages(
    vm: ChatViewModel,
    ready: ChatViewModel.State.Ready,
    archiveId: String,
    onOpenMedia: (Long) -> Unit,
    notify: (String) -> Unit,
) {
    val messages = vm.messages.collectAsLazyPagingItems()
    // The focus is known before the chat is ready: start there instead of at the newest message.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = vm.focus.value?.position ?: 0)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focus by vm.focus.collectAsStateWithLifecycle()
    var highlightId by remember { mutableStateOf<Long?>(null) }
    var reactionsOf by remember { mutableStateOf<MessageEntity?>(null) }
    val showSenders = ready.kind == ChatKind.GROUP || ready.kind == ChatKind.STATUS

    suspend fun jumpTo(target: Focus) {
        if (scrollToMessage(messages, listState, target.position)) highlightId = target.messageId
    }

    val hasItems = messages.itemCount > 0
    LaunchedEffect(focus, hasItems) {
        val target = focus
        if (target != null && hasItems) {
            jumpTo(target)
            vm.focusShown()
        }
    }
    LaunchedEffect(highlightId) {
        if (highlightId != null) {
            delay(HIGHLIGHT_MS)
            highlightId = null
        }
    }

    val currentOpenMedia by rememberUpdatedState(onOpenMedia)
    val currentNotify by rememberUpdatedState(notify)
    val actions = remember(vm) {
        BubbleActions(
            archiveId = archiveId,
            audio = vm.audio,
            fileOf = vm::fileOf,
            openMedia = { message ->
                if (message.mediaFile != null) currentOpenMedia(message.id) else currentNotify(missingText(message))
            },
            openDocument = { message ->
                val file = vm.fileOf(message)
                if (file == null) {
                    currentNotify(missingText(message))
                } else {
                    scope.launch {
                        val result = FileOpener.open(context, file, message.mediaName ?: file.name, message.mediaMime)
                        openFailure(result)?.let(currentNotify)
                    }
                }
            },
            openQuote = { keyId ->
                scope.launch {
                    val target = vm.locateQuote(keyId)
                    if (target == null) currentNotify("The original message is not in the archive.") else jumpTo(target)
                }
            },
            showReactions = { reactionsOf = it },
            copy = { message -> copyText(context, message, currentNotify) },
        )
    }

    Box(Modifier.fillMaxSize()) {
        val refresh = messages.loadState.refresh
        when {
            messages.itemCount == 0 && refresh is LoadState.Error -> MessageBox(
                title = "The messages could not be loaded",
                text = archiveErrorMessage(refresh.error),
                icon = Icons.Filled.ErrorOutline,
                action = { Button(onClick = messages::retry) { Text("Try again") } },
            )
            messages.itemCount == 0 && refresh is LoadState.Loading -> LoadingBox()
            messages.itemCount == 0 -> MessageBox(
                title = "No messages",
                text = "This chat has no messages in the archive.",
                icon = Icons.Outlined.ChatBubbleOutline,
            )
            else -> LazyColumn(
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(
                    count = messages.itemCount,
                    key = messages.itemKey { it.id },
                    contentType = messages.itemContentType { it.kind },
                ) { index ->
                    val message = messages[index]
                    if (message == null) {
                        Spacer(Modifier.fillMaxWidth().height(PLACEHOLDER_HEIGHT))
                    } else {
                        // The list is reversed: the item after this one is the previous message.
                        val older = if (index + 1 < messages.itemCount) messages.peek(index + 1) else null
                        val day = Format.dayOf(message.timestamp)
                        val newDay = index == messages.itemCount - 1 || (older != null && Format.dayOf(older.timestamp) != day)
                        val firstOfRun = newDay || older == null || startsRun(older, message)
                        Column(Modifier.fillMaxWidth()) {
                            if (newDay) {
                                ChatChip(Format.dayLabel(day), Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
                            }
                            MessageRow(
                                message = message,
                                showSender = showSenders,
                                firstOfRun = firstOfRun,
                                highlighted = highlightId == message.id,
                                actions = actions,
                                modifier = Modifier.padding(top = if (firstOfRun) 6.dp else 1.dp),
                            )
                        }
                    }
                }
            }
        }

        val showJump by remember { derivedStateOf { listState.firstVisibleItemIndex > 3 } }
        if (showJump) {
            SmallFloatingActionButton(
                onClick = { scope.launch { listState.scrollToItem(0) } },
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Go to the latest message")
            }
        }
    }

    reactionsOf?.let { message ->
        ReactionsDialog(message, onDismiss = { reactionsOf = null })
    }
}

/**
 * Scrolls to the message at [position] (newest first) and centres it once it is loaded.
 * Returns false when the chat has no messages.
 */
private suspend fun scrollToMessage(messages: LazyPagingItems<MessageEntity>, listState: LazyListState, position: Int): Boolean {
    if (messages.itemCount == 0) return false
    val index = position.coerceIn(0, messages.itemCount - 1)
    listState.scrollToItem(index)
    // Far-away messages are placeholders until their page is loaded.
    withTimeoutOrNull(LOAD_TIMEOUT_MS) {
        snapshotFlow { if (index < messages.itemCount) messages.peek(index) else null }.first { it != null }
    }
    listState.scrollToItem(index)
    // The reversed list puts the item at the bottom edge; move it up to the lower third.
    val viewport = listState.layoutInfo.viewportSize.height
    if (viewport > 0) listState.scrollBy(-viewport / 3f)
    return true
}

private fun startsRun(older: MessageEntity, message: MessageEntity): Boolean =
    older.kind == MessageKind.SYSTEM.name || message.kind == MessageKind.SYSTEM.name ||
        older.fromMe != message.fromMe || (!message.fromMe && older.senderJid != message.senderJid)

private fun missingText(message: MessageEntity): String {
    val label = MessagePreview.label(StoredNames.messageKind(message.kind)).lowercase(Locale.ROOT)
    return "This $label is not in the archive: its file was not found in the media folder during the import."
}

private fun openFailure(result: FileOpener.Result): String? = when (result) {
    FileOpener.Result.OPENED -> null
    FileOpener.Result.NO_APP -> "No app on this device can open this file."
    FileOpener.Result.FAILED -> "The file could not be opened."
}

private fun copyText(context: Context, message: MessageEntity, notify: (String) -> Unit) {
    val text = MessageTexts.copyable(message, StoredNames.messageKind(message.kind))
    if (text == null) {
        notify("This message has no text to copy.")
        return
    }
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Message", text))
    // Android 13 and later confirm copies themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) notify("Copied")
}

@Composable
private fun ReactionsDialog(message: MessageEntity, onDismiss: () -> Unit) {
    val reactions = remember(message.id) { FieldCodec.decodeReactions(message.reactions) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Reactions") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (reaction in reactions) {
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(reaction.emoji, fontSize = 22.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(if (reaction.fromMe) "You" else reaction.sender ?: "Unknown")
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTopBar(
    archiveId: String,
    state: ChatViewModel.State,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onChatInfo: () -> Unit,
    onExport: (Boolean) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val ready = state as? ChatViewModel.State.Ready
    TopAppBar(
        navigationIcon = { BackButton(onBack) },
        title = {
            if (ready != null) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Chat info", onClick = onChatInfo),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatAvatar(archiveId, ready.chat.id, ready.chat.hasAvatar, ready.kind, 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(ready.chat.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        subtitle(ready)?.let {
                            Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        colors = archiveTopBarColors(),
        actions = {
            IconButton(onClick = onSearch, enabled = ready != null) {
                Icon(Icons.Filled.Search, contentDescription = "Search in this chat")
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Chat info") },
                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        enabled = ready != null,
                        onClick = {
                            menu = false
                            onChatInfo()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Export chat") },
                        leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null) },
                        enabled = ready != null,
                        onClick = {
                            menu = false
                            onExport(false)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Export chat with media") },
                        leadingIcon = { Icon(Icons.Outlined.FolderZip, contentDescription = null) },
                        enabled = ready != null,
                        onClick = {
                            menu = false
                            onExport(true)
                        },
                    )
                }
            }
        },
    )
}

private fun subtitle(ready: ChatViewModel.State.Ready): String? = when (ready.kind) {
    ChatKind.INDIVIDUAL -> ready.chat.phone?.takeIf { it != ready.chat.title }
    ChatKind.GROUP -> "Group"
    ChatKind.BROADCAST -> "Broadcast list"
    ChatKind.STATUS -> "Status updates"
    ChatKind.CHANNEL -> "Channel"
    ChatKind.OTHER -> null
}

/** Where WhatsApp has its message field: a reminder that archives cannot change. */
@Composable
private fun ReadOnlyBar() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Read-only archive: messages cannot be sent, edited or deleted",
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
