package io.github.friendlywizard23.offzap.ui.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.friendlywizard23.offzap.core.archive.FieldCodec
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.ui.images.ArchiveThumbnail
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors
import io.github.friendlywizard23.offzap.util.Format
import java.io.File
import java.util.Locale

/** What a message asks of the chat screen. */
class BubbleActions(
    val archiveId: String,
    val audio: AudioPlayback,
    val fileOf: (MessageEntity) -> File?,
    val openMedia: (MessageEntity) -> Unit,
    val openDocument: (MessageEntity) -> Unit,
    val openQuote: (String) -> Unit,
    val showReactions: (MessageEntity) -> Unit,
    val copy: (MessageEntity) -> Unit,
)

private val TAIL_WIDTH = 7.dp
private val TAIL_HEIGHT = 12.dp
private val BUBBLE_RADIUS = 8.dp
private val OPPOSITE_MARGIN = 52.dp
private val MEDIA_WIDTH = 240.dp
private val AUDIO_WIDTH = 240.dp
private val STICKER_SIZE = 140.dp
private val QUOTE_BAR = 4.dp
private val FOOTER_STYLE = TextStyle(fontSize = 11.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Normal)
private val OVERLAY = Color.Black.copy(alpha = 0.45f)

/** A date separator or a group event: a small centred chip. */
@Composable
fun ChatChip(text: String, modifier: Modifier = Modifier) {
    val colors = LocalArchiveColors.current
    Surface(shape = RoundedCornerShape(8.dp), color = colors.chip, modifier = modifier.padding(vertical = 4.dp)) {
        Text(
            text = text,
            color = colors.onChip,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/** One message: a bubble, a sticker or a centred event. */
@Composable
fun MessageRow(
    message: MessageEntity,
    showSender: Boolean,
    firstOfRun: Boolean,
    highlighted: Boolean,
    actions: BubbleActions,
    modifier: Modifier = Modifier,
) {
    val colors = LocalArchiveColors.current
    val kind = remember(message.kind) { StoredNames.messageKind(message.kind) }
    val background by animateColorAsState(if (highlighted) colors.highlight else Color.Transparent, label = "highlight")
    val sender = showSender && firstOfRun && !message.fromMe
    Box(modifier.fillMaxWidth().background(background).padding(horizontal = 8.dp, vertical = 1.dp)) {
        when {
            kind == MessageKind.SYSTEM ->
                ChatChip(message.systemText ?: message.preview, Modifier.align(Alignment.Center))
            kind == MessageKind.STICKER && hasImage(message) && !hasQuote(message) && !message.forwarded ->
                Sticker(message, sender, actions)
            else -> Bubble(message, kind, sender, firstOfRun, actions)
        }
    }
}

private fun hasImage(message: MessageEntity): Boolean = message.mediaFile != null || message.hasThumbnail

private fun hasQuote(message: MessageEntity): Boolean =
    message.quoteKeyId != null || message.quoteText != null || message.quoteKind != null

private fun isVisual(kind: MessageKind): Boolean =
    kind == MessageKind.IMAGE || kind == MessageKind.VIDEO || kind == MessageKind.VIDEO_NOTE || kind == MessageKind.GIF

/** Star, "Edited" and the time, joined with no-break spaces so that they never wrap. */
internal fun footerText(message: MessageEntity): String = buildString {
    if (message.starred) append("★\u00A0")
    if (message.edited) append("Edited\u00A0")
    append(Format.time(message.timestamp).replace(' ', '\u00A0'))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(message: MessageEntity, kind: MessageKind, showSender: Boolean, tail: Boolean, actions: BubbleActions) {
    val colors = LocalArchiveColors.current
    val fromMe = message.fromMe
    val shape = remember(fromMe, tail) { BubbleShape(fromMe, tail) }
    val visual = isVisual(kind)
    val onClick = {
        when {
            visual -> actions.openMedia(message)
            kind == MessageKind.DOCUMENT -> actions.openDocument(message)
            else -> Unit
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (fromMe) OPPOSITE_MARGIN else 0.dp, end = if (fromMe) 0.dp else OPPOSITE_MARGIN),
        horizontalAlignment = if (fromMe) Alignment.End else Alignment.Start,
    ) {
        Column(
            modifier = Modifier
                // Media bubbles have the media's width; the others fit their widest line.
                .then(if (visual) Modifier.width(MEDIA_WIDTH + TAIL_WIDTH + 8.dp) else Modifier.width(IntrinsicSize.Max))
                .background(if (fromMe) colors.outgoingBubble else colors.incomingBubble, shape)
                .clip(shape)
                .combinedClickable(
                    onLongClickLabel = "Copy text",
                    onLongClick = { actions.copy(message) },
                    onClick = onClick,
                )
                .padding(
                    start = if (fromMe) 4.dp else TAIL_WIDTH + 4.dp,
                    end = if (fromMe) TAIL_WIDTH + 4.dp else 4.dp,
                    top = 4.dp,
                    bottom = 4.dp,
                ),
        ) {
            if (showSender) SenderName(message)
            if (message.forwarded) Label(Icons.AutoMirrored.Filled.Forward, "Forwarded")
            if (hasQuote(message)) {
                val key = message.quoteKeyId
                QuoteBox(message, if (key != null) { { actions.openQuote(key) } } else null)
            }
            if (message.viewOnce) Label(Icons.Filled.Visibility, "View once")
            MessageBody(message, kind, actions)
        }
        Reactions(message, actions)
    }
}

@Composable
private fun ColumnScope.MessageBody(message: MessageEntity, kind: MessageKind, actions: BubbleActions) {
    val footer = footerText(message)
    val caption = message.text?.takeIf { it.isNotBlank() }
    when (kind) {
        MessageKind.TEXT -> {
            if (message.linkTitle != null || message.linkUrl != null) LinkPreview(message, actions)
            if (caption != null) MessageText(caption, footer) else Footer(footer)
        }
        MessageKind.IMAGE, MessageKind.VIDEO, MessageKind.GIF, MessageKind.VIDEO_NOTE -> {
            val round = kind == MessageKind.VIDEO_NOTE
            VisualMedia(message, kind, actions, footer = if (caption == null && !round) footer else null)
            if (caption != null) MessageText(caption, footer, Modifier.padding(top = 4.dp)) else if (round) Footer(footer)
        }
        MessageKind.AUDIO, MessageKind.VOICE -> {
            AudioPlayer(message, kind, actions)
            if (caption != null) MessageText(caption, footer) else Footer(footer)
        }
        MessageKind.DOCUMENT -> {
            DocumentCard(message, actions)
            if (caption != null) MessageText(caption, footer, Modifier.padding(top = 4.dp)) else Footer(footer)
        }
        MessageKind.STICKER -> {
            if (hasImage(message)) {
                AsyncImage(
                    model = stickerModel(message, actions),
                    contentDescription = "Sticker",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(STICKER_SIZE),
                )
                Footer(footer)
            } else {
                Notice("${MessagePreview.label(kind)} (not in the archive)", footer)
            }
        }
        MessageKind.CONTACT -> {
            ContactCards(message)
            Footer(footer)
        }
        MessageKind.LOCATION, MessageKind.LIVE_LOCATION -> {
            LocationCard(message, kind, actions)
            Footer(footer)
        }
        MessageKind.POLL -> {
            PollCard(message)
            Footer(footer)
        }
        MessageKind.CALL -> {
            CallLine(message)
            Footer(footer)
        }
        MessageKind.DELETED ->
            Notice(if (message.deletedByAdmin) "This message was deleted by an admin" else MessagePreview.DELETED, footer, Icons.Filled.Block)
        MessageKind.SYSTEM, MessageKind.UNSUPPORTED ->
            if (caption != null) MessageText(caption, footer) else Notice("This type of message cannot be shown", footer)
    }
}

@Composable
private fun SenderName(message: MessageEntity) {
    Text(
        text = message.senderName ?: "Unknown",
        color = LocalArchiveColors.current.senderColor(message.senderName),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

/** "Forwarded", "View once". */
@Composable
private fun Label(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val meta = LocalArchiveColors.current.bubbleMeta
    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = meta, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = meta, style = MaterialTheme.typography.labelSmall, fontStyle = FontStyle.Italic)
    }
}

@Composable
private fun QuoteBox(message: MessageEntity, onClick: (() -> Unit)?) {
    val colors = LocalArchiveColors.current
    val name = if (message.quoteFromMe) "You" else message.quoteSender ?: "Unknown"
    val accent = if (message.quoteFromMe) colors.accent else colors.senderColor(message.quoteSender)
    val body = message.quoteText?.takeIf { it.isNotBlank() }
        ?: message.quoteKind?.let { MessagePreview.summary(StoredNames.messageKind(it), null, null, null, null, null) }
        ?: "Message"
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.quoteBackground)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Show the original message", onClick = onClick) else Modifier)
            .drawBehind { drawRect(accent, size = Size(QUOTE_BAR.toPx(), size.height)) }
            .padding(start = QUOTE_BAR + 8.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
    ) {
        Text(
            text = name,
            color = accent,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = body,
            color = colors.bubbleMeta,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Text with the time in its bottom corner. The text ends with an invisible copy of the footer,
 * so the last line leaves room for it, or wraps it to a new line, as WhatsApp does.
 */
@Composable
private fun MessageText(text: String, footer: String, modifier: Modifier = Modifier) {
    val formatted = remember(text, footer) { withFooterSpace(formatted(text), footer) }
    TextWithFooter(formatted, footer, LocalArchiveColors.current.bubbleText, modifier)
}

/** A message without content of its own: "This message was deleted", missing stickers… */
@Composable
private fun Notice(text: String, footer: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val meta = LocalArchiveColors.current.bubbleMeta
    val styled = remember(text, footer, icon) {
        withFooterSpace(
            buildAnnotatedString { withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text) } },
            footer,
        )
    }
    Row(verticalAlignment = Alignment.Top) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = meta, modifier = Modifier.padding(start = 4.dp, top = 3.dp).size(16.dp))
        }
        TextWithFooter(styled, footer, meta, Modifier)
    }
}

@Composable
private fun TextWithFooter(text: AnnotatedString, footer: String, color: Color, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text(text = text, color = color, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = footer,
            color = LocalArchiveColors.current.bubbleMeta,
            style = FOOTER_STYLE,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}

@Composable
private fun ColumnScope.Footer(footer: String) {
    Text(
        text = footer,
        color = LocalArchiveColors.current.bubbleMeta,
        style = FOOTER_STYLE,
        maxLines = 1,
        modifier = Modifier.align(Alignment.End).padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

private fun withFooterSpace(text: AnnotatedString, footer: String): AnnotatedString = buildAnnotatedString {
    append(text)
    withStyle(FOOTER_STYLE.toSpanStyle().copy(color = Color.Transparent)) {
        append("\u2002\u2002")
        append(footer)
    }
}

internal fun formatted(text: String): AnnotatedString {
    val result = WaFormatting.parse(text)
    if (result.spans.isEmpty()) return AnnotatedString(result.text)
    return buildAnnotatedString {
        append(result.text)
        for (span in result.spans) addStyle(spanStyle(span.style), span.start, span.end)
    }
}

private fun spanStyle(style: WaFormatting.Style): SpanStyle = when (style) {
    WaFormatting.Style.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
    WaFormatting.Style.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
    WaFormatting.Style.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
    WaFormatting.Style.MONOSPACE -> SpanStyle(fontFamily = FontFamily.Monospace)
}

@Composable
private fun LinkPreview(message: MessageEntity, actions: BubbleActions) {
    val colors = LocalArchiveColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.quoteBackground),
    ) {
        if (message.hasThumbnail) {
            AsyncImage(
                model = ArchiveThumbnail(actions.archiveId, message.id),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(64.dp),
            )
        }
        Column(Modifier.padding(8.dp)) {
            message.linkTitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    color = colors.bubbleText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            message.linkDescription?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.bubbleMeta, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            message.linkUrl?.let { hostOf(it) }?.let {
                Text(it, color = colors.bubbleMeta, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun hostOf(url: String): String =
    runCatching { java.net.URI(url.trim()).host }.getOrNull()?.removePrefix("www.") ?: url

private fun mediaRatio(message: MessageEntity): Float {
    val width = message.mediaWidth ?: 0
    val height = message.mediaHeight ?: 0
    return if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.6f, 1.9f) else 4f / 3f
}

/** Photos, videos, GIFs and round video messages: the file, else WhatsApp's preview image. */
@Composable
private fun VisualMedia(message: MessageEntity, kind: MessageKind, actions: BubbleActions, footer: String?) {
    val colors = LocalArchiveColors.current
    val file = actions.fileOf(message)
    val model: Any? = file ?: if (message.hasThumbnail) ArchiveThumbnail(actions.archiveId, message.id) else null
    val round = kind == MessageKind.VIDEO_NOTE
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (round) 1f else mediaRatio(message))
            .clip(if (round) CircleShape else RoundedCornerShape(6.dp))
            .background(colors.quoteBackground),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = MessagePreview.label(kind),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Filled.BrokenImage, contentDescription = null, tint = colors.bubbleMeta, modifier = Modifier.size(48.dp))
        }
        if (kind != MessageKind.IMAGE) PlayBadge(if (kind == MessageKind.GIF) "GIF" else null)
        val note = when {
            file == null -> "Not in archive"
            kind == MessageKind.VIDEO -> message.mediaDuration?.takeIf { it > 0 }?.let { MessagePreview.duration(it) }
            else -> null
        }
        if (note != null && !round) OverlayLabel(note, Modifier.align(Alignment.BottomStart).padding(6.dp))
        if (footer != null) OverlayLabel(footer, Modifier.align(Alignment.BottomEnd).padding(6.dp))
    }
}

@Composable
private fun PlayBadge(label: String?) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(OVERLAY), contentAlignment = Alignment.Center) {
        if (label != null) {
            Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        } else {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
private fun OverlayLabel(text: String, modifier: Modifier) {
    Text(
        text = text,
        color = Color.White,
        style = FOOTER_STYLE,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(OVERLAY)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun stickerModel(message: MessageEntity, actions: BubbleActions): Any =
    actions.fileOf(message) ?: ArchiveThumbnail(actions.archiveId, message.id)

/** Stickers have no bubble, like in WhatsApp. */
@Composable
private fun Sticker(message: MessageEntity, showSender: Boolean, actions: BubbleActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (message.fromMe) Alignment.End else Alignment.Start) {
        if (showSender) SenderName(message)
        AsyncImage(
            model = stickerModel(message, actions),
            contentDescription = "Sticker",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(STICKER_SIZE),
        )
        OverlayLabel(footerText(message), Modifier.padding(top = 2.dp))
        Reactions(message, actions)
    }
}

/** Voice messages and audio files, played inline. */
@Composable
private fun AudioPlayer(message: MessageEntity, kind: MessageKind, actions: BubbleActions) {
    val colors = LocalArchiveColors.current
    val audio = actions.audio
    val file = actions.fileOf(message)
    val known = (message.mediaDuration ?: 0) * 1000L
    val active = audio.currentId == message.id
    val playing = active && audio.isPlaying
    val length = if (active && audio.durationMs > 0) audio.durationMs else known
    val position = if (active) audio.positionMs else 0L
    val voice = kind == MessageKind.VOICE
    val status = when {
        file == null -> "Not in archive"
        audio.failedId == message.id -> "This file cannot be played"
        active -> MessagePreview.duration((position / 1000).toInt())
        length > 0 -> MessagePreview.duration((length / 1000).toInt())
        else -> MessagePreview.label(kind)
    }
    if (!voice) {
        message.mediaName?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                color = colors.bubbleText,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(AUDIO_WIDTH).padding(horizontal = 4.dp),
            )
        }
    }
    Row(Modifier.width(AUDIO_WIDTH).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (voice) colors.accent else colors.quoteBackground),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (voice) Icons.Filled.Mic else Icons.Filled.Headphones,
                contentDescription = null,
                tint = if (voice) Color.White else colors.accent,
            )
        }
        IconButton(onClick = { if (file != null) audio.toggle(message.id, file, known) }, enabled = file != null) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                tint = colors.bubbleMeta,
            )
        }
        Column(Modifier.weight(1f)) {
            Slider(
                value = if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f,
                onValueChange = { audio.seek(message.id, it) },
                enabled = active,
            )
            Text(status, color = colors.bubbleMeta, style = FOOTER_STYLE)
        }
    }
}

@Composable
private fun DocumentCard(message: MessageEntity, actions: BubbleActions) {
    val colors = LocalArchiveColors.current
    val file = actions.fileOf(message)
    val name = message.mediaName?.takeIf { it.isNotBlank() } ?: file?.name ?: MessagePreview.label(MessageKind.DOCUMENT)
    val details = listOfNotNull(
        message.mediaPages?.takeIf { it > 0 }?.let { Format.plural(it, "page", "pages") },
        message.mediaSize?.takeIf { it > 0 }?.let { Format.bytes(it) },
        name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 }?.uppercase(Locale.ROOT),
        if (file == null) "not in archive" else null,
    ).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.quoteBackground)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
            contentDescription = null,
            tint = if (file != null) colors.accent else colors.bubbleMeta,
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(name, color = colors.bubbleText, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (details.isNotEmpty()) Text(details, color = colors.bubbleMeta, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ContactCards(message: MessageEntity) {
    val cards = remember(message.vcards) { FieldCodec.decodeVcards(message.vcards).map { VCards.parse(it) } }
    if (cards.isEmpty()) {
        ContactLine(message.text?.takeIf { it.isNotBlank() } ?: MessagePreview.label(MessageKind.CONTACT), null)
    }
    for (card in cards) {
        ContactLine(card.name ?: message.text ?: MessagePreview.label(MessageKind.CONTACT), card.phones.firstOrNull())
    }
}

@Composable
private fun ContactLine(name: String, phone: String?) {
    val colors = LocalArchiveColors.current
    Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(colors.avatarBackground), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Person, contentDescription = null, tint = colors.avatarForeground)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(name, color = colors.bubbleText, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (phone != null) Text(phone, color = colors.bubbleMeta, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LocationCard(message: MessageEntity, kind: MessageKind, actions: BubbleActions) {
    val colors = LocalArchiveColors.current
    if (message.hasThumbnail) {
        AsyncImage(
            model = ArchiveThumbnail(actions.archiveId, message.id),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(MEDIA_WIDTH).height(MEDIA_WIDTH / 2).clip(RoundedCornerShape(6.dp)),
        )
    }
    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.LocationOn, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                text = message.placeName?.takeIf { it.isNotBlank() } ?: MessagePreview.label(kind),
                color = colors.bubbleText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            message.placeAddress?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.bubbleText, style = MaterialTheme.typography.bodySmall)
            }
            MessageTexts.coordinates(message)?.let {
                Text(it, color = colors.bubbleMeta, style = MaterialTheme.typography.labelSmall)
            }
            message.text?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.bubbleText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun PollCard(message: MessageEntity) {
    val colors = LocalArchiveColors.current
    val options = remember(message.pollOptions) { FieldCodec.decodePoll(message.pollOptions) }
    val total = options.sumOf { it.votes }
    Column(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Poll, contentDescription = null, tint = colors.bubbleMeta, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(MessagePreview.label(MessageKind.POLL), color = colors.bubbleMeta, style = MaterialTheme.typography.labelSmall)
        }
        Text(
            text = message.text?.takeIf { it.isNotBlank() } ?: MessagePreview.label(MessageKind.POLL),
            color = colors.bubbleText,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
        for (option in options) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(option.name, color = colors.bubbleText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(Format.count(option.votes), color = colors.bubbleMeta, style = MaterialTheme.typography.bodyMedium)
            }
            LinearProgressIndicator(
                progress = { if (total > 0) option.votes.toFloat() / total else 0f },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                color = colors.accent,
                trackColor = colors.quoteBackground,
            )
        }
        Text(
            text = Format.plural(total, "vote", "votes"),
            color = colors.bubbleMeta,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun CallLine(message: MessageEntity) {
    val colors = LocalArchiveColors.current
    val duration = message.callDuration ?: 0
    val missed = duration <= 0 && !message.fromMe
    Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(colors.quoteBackground), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (message.callVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                contentDescription = null,
                tint = if (missed) colors.warning else colors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = MessagePreview.callText(message.callVideo, duration, message.fromMe),
            color = colors.bubbleText,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Reactions(message: MessageEntity, actions: BubbleActions) {
    val reactions = remember(message.reactions) { FieldCodec.decodeReactions(message.reactions) }
    if (reactions.isEmpty()) return
    val colors = LocalArchiveColors.current
    val emojis = remember(reactions) { reactions.map { it.emoji }.distinct().take(3).joinToString("") }
    Box(
        Modifier
            .padding(horizontal = 12.dp)
            .offset(y = (-4).dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.incomingBubble)
            .clickable(onClickLabel = "Show reactions") { actions.showReactions(message) }
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = if (reactions.size > 1) "$emojis ${reactions.size}" else emojis,
            color = colors.bubbleText,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** A rounded bubble; the first message of a run gets WhatsApp's tail in its top corner. */
private class BubbleShape(private val fromMe: Boolean, private val tail: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = with(density) { BUBBLE_RADIUS.toPx() }
        val tailWidth = with(density) { TAIL_WIDTH.toPx() }
        val tailHeight = with(density) { TAIL_HEIGHT.toPx() }.coerceAtMost(size.height)
        // Outgoing bubbles sit at the end of the line: on the left in right-to-left layouts.
        val tailOnRight = fromMe == (layoutDirection == LayoutDirection.Ltr)
        val left = if (tailOnRight) 0f else tailWidth
        val right = if (tailOnRight) size.width - tailWidth else size.width
        val round = CornerRadius(radius)
        val path = Path()
        path.addRoundRect(
            RoundRect(
                left = left,
                top = 0f,
                right = right,
                bottom = size.height,
                topLeftCornerRadius = if (tail && !tailOnRight) CornerRadius.Zero else round,
                topRightCornerRadius = if (tail && tailOnRight) CornerRadius.Zero else round,
                bottomRightCornerRadius = round,
                bottomLeftCornerRadius = round,
            ),
        )
        if (tail) {
            if (tailOnRight) {
                path.moveTo(right, 0f)
                path.lineTo(size.width, 0f)
                path.lineTo(right, tailHeight)
            } else {
                path.moveTo(left, 0f)
                path.lineTo(0f, 0f)
                path.lineTo(left, tailHeight)
            }
            path.close()
        }
        return Outline.Generic(path)
    }
}
