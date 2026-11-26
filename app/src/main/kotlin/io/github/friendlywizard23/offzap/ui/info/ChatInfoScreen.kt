package io.github.friendlywizard23.offzap.ui.info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.data.db.ParticipantEntity
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.ChatAvatar
import io.github.friendlywizard23.offzap.ui.common.InfoRow
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.SectionTitle
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.images.ArchiveThumbnail
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import io.github.friendlywizard23.offzap.util.Format
import java.io.File

/** WhatsApp's "Contact info" / "Group info" page, limited to what an archive knows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatInfoScreen(
    archiveId: String,
    chatId: Long,
    onBack: () -> Unit,
    onOpenMedia: (messageId: Long) -> Unit,
    onSearch: () -> Unit,
) {
    val graph = rememberAppGraph()
    val vm = viewModel { ChatInfoViewModel(graph, archiveId, chatId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val ready = state as? ChatInfoViewModel.State.Ready

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        ready?.let { screenTitle(it.kind) } ?: "Chat info",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "Search in chat")
                    }
                },
                colors = archiveTopBarColors(),
            )
        },
    ) { padding ->
        when (val s = state) {
            ChatInfoViewModel.State.Loading -> LoadingBox(Modifier.padding(padding))
            is ChatInfoViewModel.State.Failed -> MessageBox(
                title = "Chat info cannot be shown",
                text = s.message,
                modifier = Modifier.padding(padding),
                icon = Icons.Filled.ErrorOutline,
            )
            is ChatInfoViewModel.State.Ready -> Details(
                archiveId = archiveId,
                ready = s,
                fileOf = vm::fileOf,
                onOpenMedia = onOpenMedia,
                onSearch = onSearch,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

private fun screenTitle(kind: ChatKind): String = when (kind) {
    ChatKind.INDIVIDUAL -> "Contact info"
    ChatKind.GROUP -> "Group info"
    ChatKind.BROADCAST -> "Broadcast list info"
    ChatKind.STATUS -> "Status updates"
    ChatKind.CHANNEL -> "Channel info"
    ChatKind.OTHER -> "Chat info"
}

@Composable
private fun Details(
    archiveId: String,
    ready: ChatInfoViewModel.State.Ready,
    fileOf: (MessageEntity) -> File?,
    onOpenMedia: (Long) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier,
) {
    val members = ready.kind == ChatKind.GROUP || ready.kind == ChatKind.BROADCAST
    LazyColumn(modifier.fillMaxSize()) {
        item(key = "header") { Header(archiveId, ready) }
        item(key = "search") { ActionRow(Icons.Filled.Search, "Search in chat", onSearch) }
        item(key = "media") { MediaSection(archiveId, ready, fileOf, onOpenMedia) }
        item(key = "details") { ChatDetails(ready) }
        if (members && ready.participants.isNotEmpty()) {
            item(key = "participants") {
                HorizontalDivider(Modifier.padding(top = 8.dp))
                SectionTitle(
                    if (ready.kind == ChatKind.GROUP) {
                        Format.plural(ready.participants.size, "participant", "participants")
                    } else {
                        Format.plural(ready.participants.size, "recipient", "recipients")
                    },
                )
            }
            items(ready.participants, key = { "member-${it.jid}" }) { participant ->
                ParticipantRow(archiveId, participant)
            }
        }
        item(key = "end") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Header(archiveId: String, ready: ChatInfoViewModel.State.Ready) {
    val chat = ready.chat
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChatAvatar(archiveId = archiveId, chatId = chat.id, hasAvatar = chat.hasAvatar, kind = ready.kind, size = 120.dp)
        Spacer(Modifier.height(16.dp))
        SelectionContainer {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(chat.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                subtitle(ready)?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private fun subtitle(ready: ChatInfoViewModel.State.Ready): String? {
    val chat = ready.chat
    val members = ready.participants.size
    return when (ready.kind) {
        ChatKind.INDIVIDUAL -> chat.phone?.takeIf { it != chat.title }
        ChatKind.GROUP ->
            if (members == 0) "Group" else "Group · ${Format.plural(members, "participant", "participants")}"
        ChatKind.BROADCAST ->
            if (members == 0) "Broadcast list" else "Broadcast list · ${Format.plural(members, "recipient", "recipients")}"
        ChatKind.STATUS -> "Status updates"
        ChatKind.CHANNEL -> "Channel"
        ChatKind.OTHER -> null
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(24.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MediaSection(
    archiveId: String,
    ready: ChatInfoViewModel.State.Ready,
    fileOf: (MessageEntity) -> File?,
    onOpenMedia: (Long) -> Unit,
) {
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        SectionTitle("Photos and videos", Modifier.weight(1f))
        Text(
            Format.count(ready.mediaCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 16.dp, bottom = 4.dp),
        )
    }
    if (ready.media.isEmpty()) {
        Text(
            "No photos or videos of this chat are in the archive.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    } else {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(ready.media, key = { it.id }) { message ->
                MediaTile(archiveId, message, fileOf(message), onClick = { onOpenMedia(message.id) })
            }
        }
    }
}

@Composable
private fun MediaTile(archiveId: String, message: MessageEntity, file: File?, onClick: () -> Unit) {
    val kind = StoredNames.messageKind(message.kind)
    val model: Any? = file ?: if (message.hasThumbnail) ArchiveThumbnail(archiveId, message.id) else null
    Box(
        Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(LocalArchiveColors.current.quoteBackground)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = MessagePreview.label(kind),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val corner = Modifier
            .align(Alignment.BottomStart)
            .padding(4.dp)
        when (kind) {
            MessageKind.VIDEO, MessageKind.VIDEO_NOTE ->
                Icon(Icons.Filled.Videocam, contentDescription = null, tint = Color.White, modifier = corner.size(18.dp))
            MessageKind.GIF ->
                Text(
                    "GIF",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = corner,
                )
            else -> Unit
        }
    }
}

@Composable
private fun ChatDetails(ready: ChatInfoViewModel.State.Ready) {
    val chat = ready.chat
    HorizontalDivider(Modifier.padding(top = 8.dp))
    SectionTitle("In this archive")
    SelectionContainer {
        Column {
            InfoRow("Messages", Format.count(chat.messageCount))
            ready.firstMessageAt?.let { InfoRow("First message", Format.dateTime(it)) }
            chat.lastMessageAt?.let { InfoRow("Last message", Format.dateTime(it)) }
            if (ready.kind == ChatKind.GROUP) chat.createdAt?.let { InfoRow("Group created", Format.date(it)) }
            if (ready.kind == ChatKind.INDIVIDUAL) chat.phone?.let { InfoRow("Phone number", it) }
            InfoRow("Name from", if (chat.titleFromContacts) "Your contacts file (CSV)" else "The WhatsApp backup")
            chat.jid?.let { InfoRow("WhatsApp ID", it) }
        }
    }
}

@Composable
private fun ParticipantRow(archiveId: String, participant: ParticipantEntity) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatAvatar(archiveId = archiveId, chatId = 0, hasAvatar = false, kind = ChatKind.INDIVIDUAL, size = 40.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                participant.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            participant.phone?.takeIf { it != participant.name }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
