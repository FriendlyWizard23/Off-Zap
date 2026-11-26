package io.github.friendlywizard23.offzap.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.ChatAvatar
import io.github.friendlywizard23.offzap.ui.common.Highlights
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.SectionTitle
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.common.rememberHighlighted
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format

/**
 * Search of the whole archive ([chatId] null: chats by name and messages by content) or of the
 * messages of one chat. Opening a result shows the message in its chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    archiveId: String,
    chatId: Long?,
    onBack: () -> Unit,
    onOpenMessage: (chatId: Long, messageId: Long) -> Unit,
    onOpenChat: (Long) -> Unit,
) {
    val graph = rememberAppGraph()
    val vm = viewModel { SearchViewModel(graph, archiveId, chatId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val chat by vm.chat.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val scoped = chatId != null

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(onBack) },
                title = {
                    SearchField(
                        value = vm.query,
                        onValueChange = vm::onQuery,
                        placeholder = when {
                            !scoped -> "Search chats and messages"
                            chat != null -> "Search in ${chat?.title}"
                            else -> "Search in this chat"
                        },
                        onSearch = {
                            keyboard?.hide()
                            vm.searchNow()
                        },
                    )
                },
                actions = {
                    if (vm.query.isNotEmpty()) {
                        IconButton(onClick = { vm.onQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                colors = archiveTopBarColors(),
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val s = state) {
                SearchViewModel.State.Idle -> MessageBox(
                    title = if (scoped) "Search this chat" else "Search the archive",
                    text = if (scoped) {
                        "Type words to find the messages that contain them."
                    } else {
                        "Type a name to find a chat, or words to find the messages that contain them."
                    },
                    icon = Icons.Outlined.Search,
                )
                SearchViewModel.State.Searching -> LoadingBox()
                is SearchViewModel.State.Failed -> MessageBox(
                    title = "Search failed",
                    text = s.message,
                    icon = Icons.Filled.ErrorOutline,
                )
                is SearchViewModel.State.Results -> Results(
                    archiveId = archiveId,
                    scoped = scoped,
                    results = s,
                    onOpenChat = { id ->
                        keyboard?.hide()
                        onOpenChat(id)
                    },
                    onOpenMessage = { id, messageId ->
                        keyboard?.hide()
                        onOpenMessage(id, messageId)
                    },
                )
            }
            if (busy) {
                LinearProgressIndicator(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    // Saved with the screen, so coming back from a result does not pop the keyboard up again.
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    val color = LocalContentColor.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = color),
        cursorBrush = SolidColor(color),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        decorationBox = { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.titleMedium,
                        color = color.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                field()
            }
        },
    )
    LaunchedEffect(Unit) {
        if (!focusedOnce) {
            focusedOnce = true
            try {
                focusRequester.requestFocus()
            } catch (e: IllegalStateException) {
                // Not attached yet; the user can still tap the field.
            }
        }
    }
}

@Composable
private fun Results(
    archiveId: String,
    scoped: Boolean,
    results: SearchViewModel.State.Results,
    onOpenChat: (Long) -> Unit,
    onOpenMessage: (chatId: Long, messageId: Long) -> Unit,
) {
    if (results.chats.isEmpty() && results.messages.isEmpty()) {
        MessageBox(
            title = "No results",
            text = "Nothing matches “${results.query}”. Words are found by their beginning; " +
                "try fewer or shorter words.",
            icon = Icons.Outlined.SearchOff,
        )
        return
    }
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) keyboard?.hide()
        }
    }
    // New results start at the top; the same results (after rotation or coming back) keep their place.
    var shown by remember { mutableStateOf(results) }
    LaunchedEffect(results) {
        if (shown !== results) {
            shown = results
            listState.scrollToItem(0)
        }
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        if (results.chats.isNotEmpty()) {
            item(key = "chats") { SectionTitle("Chats") }
            items(results.chats, key = { "chat-${it.id}" }) { chat ->
                ChatResultRow(archiveId, chat, results.query, onClick = { onOpenChat(chat.id) })
            }
        }
        if (results.messages.isNotEmpty()) {
            item(key = "messages") {
                SectionTitle(
                    if (results.truncated) {
                        "Messages (newest ${Format.count(results.messages.size)})"
                    } else {
                        Format.plural(results.messages.size, "message", "messages")
                    },
                )
            }
            items(results.messages, key = { "message-${it.messageId}" }) { message ->
                MessageResultRow(archiveId, scoped, message, onClick = { onOpenMessage(message.chatId, message.messageId) })
            }
            if (results.truncated) {
                item(key = "truncated") {
                    Text(
                        "Only the newest ${Format.count(SearchViewModel.LIMIT)} matching messages are shown. " +
                            "Add words to narrow the search.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatResultRow(archiveId: String, chat: ChatEntity, query: String, onClick: () -> Unit) {
    val kind = StoredNames.chatKind(chat.kind)
    val title = rememberHighlighted(remember(chat.title, query) { Highlights.find(chat.title, listOf(query)) })
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatAvatar(archiveId = archiveId, chatId = chat.id, hasAvatar = chat.hasAvatar, kind = kind, size = 48.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val phone = chat.phone?.takeIf { kind == ChatKind.INDIVIDUAL && chat.titleFromContacts }
            Text(
                listOfNotNull(phone, Format.plural(chat.messageCount, "message", "messages")).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MessageResultRow(
    archiveId: String,
    scoped: Boolean,
    result: SearchViewModel.MessageResult,
    onClick: () -> Unit,
) {
    val title = when {
        !scoped -> result.chatTitle
        result.fromMe -> "You"
        else -> result.senderName ?: result.chatTitle
    }
    // Like the chat list: who wrote it, where that is not obvious from the title.
    val sender = when {
        scoped -> null
        result.fromMe -> "You"
        result.chatKind == ChatKind.GROUP -> result.senderName
        else -> null
    }
    val excerpt = rememberHighlighted(result.excerpt)
    val body = remember(excerpt, sender) {
        if (sender == null) {
            excerpt
        } else {
            buildAnnotatedString {
                append("$sender: ")
                append(excerpt)
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!scoped) {
            ChatAvatar(
                archiveId = archiveId,
                chatId = result.chatId,
                hasAvatar = result.hasAvatar,
                kind = result.chatKind,
                size = 48.dp,
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    Format.listDate(result.timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
