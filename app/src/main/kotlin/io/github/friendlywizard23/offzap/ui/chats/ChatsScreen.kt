package io.github.friendlywizard23.offzap.ui.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.ChatAvatar
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsScreen(
    archiveId: String,
    onBack: () -> Unit,
    onOpenChat: (Long) -> Unit,
    onSearch: () -> Unit,
    onArchiveInfo: () -> Unit,
) {
    val graph = rememberAppGraph()
    val vm = viewModel { ChatsViewModel(graph, archiveId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val name by vm.archiveName.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(ChatFilter.ALL) }
    var menu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name ?: "Chats", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
                colors = archiveTopBarColors(),
                actions = {
                    IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, contentDescription = "Search") }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Archive details") },
                                leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                onClick = {
                                    menu = false
                                    onArchiveInfo()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            ChatsViewModel.State.Loading -> LoadingBox(Modifier.padding(padding))
            is ChatsViewModel.State.Failed -> MessageBox(
                title = "This archive cannot be opened",
                text = s.message,
                modifier = Modifier.padding(padding),
                icon = Icons.Filled.ErrorOutline,
                action = { Button(onClick = vm::load) { Text("Try again") } },
            )
            is ChatsViewModel.State.Ready -> ChatList(
                archiveId = archiveId,
                chats = s.chats,
                filter = filter,
                onFilter = { filter = it },
                onOpenChat = onOpenChat,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }
}

@Composable
private fun ChatList(
    archiveId: String,
    chats: List<ChatEntity>,
    filter: ChatFilter,
    onFilter: (ChatFilter) -> Unit,
    onOpenChat: (Long) -> Unit,
    modifier: Modifier,
) {
    val archivedCount = remember(chats) { chats.count { it.archived } }
    val hasGroups = remember(chats) { chats.any { !it.archived && StoredNames.chatKind(it.kind) == ChatKind.GROUP } }
    val visible = remember(chats, filter) {
        when (filter) {
            ChatFilter.ALL -> chats.filter { !it.archived }
            ChatFilter.GROUPS -> chats.filter { !it.archived && StoredNames.chatKind(it.kind) == ChatKind.GROUP }
            ChatFilter.ARCHIVED -> chats.filter { it.archived }
        }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (archivedCount > 0 || hasGroups) {
            item(key = "filters") { Filters(filter, onFilter, hasGroups, archivedCount) }
        }
        if (visible.isEmpty()) {
            item(key = "empty") {
                Text(
                    if (chats.isEmpty()) "This archive contains no chats." else "No chats here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        items(visible, key = { it.id }) { chat ->
            ChatRow(archiveId, chat, onClick = { onOpenChat(chat.id) })
        }
        if (visible.isNotEmpty()) {
            item(key = "footer") {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    HorizontalDivider()
                    Text(
                        "This archive is read-only: messages can be viewed and searched, but not sent, " +
                            "edited or deleted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filters(filter: ChatFilter, onFilter: (ChatFilter) -> Unit, hasGroups: Boolean, archivedCount: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = filter == ChatFilter.ALL, onClick = { onFilter(ChatFilter.ALL) }, label = { Text("All") })
        if (hasGroups) {
            FilterChip(
                selected = filter == ChatFilter.GROUPS,
                onClick = { onFilter(ChatFilter.GROUPS) },
                label = { Text("Groups") },
            )
        }
        if (archivedCount > 0) {
            FilterChip(
                selected = filter == ChatFilter.ARCHIVED,
                onClick = { onFilter(ChatFilter.ARCHIVED) },
                label = { Text("Archived ($archivedCount)") },
            )
        }
    }
}

@Composable
private fun ChatRow(archiveId: String, chat: ChatEntity, onClick: () -> Unit) {
    val kind = StoredNames.chatKind(chat.kind)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatAvatar(archiveId = archiveId, chatId = chat.id, hasAvatar = chat.hasAvatar, kind = kind, size = 52.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    chat.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                chat.lastMessageAt?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Format.listDate(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                previewLine(chat, kind),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun previewLine(chat: ChatEntity, kind: ChatKind): String {
    val preview = chat.lastMessagePreview ?: return "No messages"
    val sender = when {
        chat.lastMessageFromMe -> "You"
        kind == ChatKind.GROUP -> chat.lastMessageSender
        else -> null
    }
    return if (sender != null) "$sender: $preview" else preview
}
