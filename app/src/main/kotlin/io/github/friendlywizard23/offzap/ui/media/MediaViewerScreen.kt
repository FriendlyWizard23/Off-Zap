package io.github.friendlywizard23.offzap.ui.media

import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.ui.chat.formatted
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.FileOpener
import io.github.friendlywizard23.offzap.ui.common.LoadingBox
import io.github.friendlywizard23.offzap.ui.common.MessageBox
import io.github.friendlywizard23.offzap.ui.common.archiveErrorMessage
import io.github.friendlywizard23.offzap.ui.common.rememberAppGraph
import io.github.friendlywizard23.offzap.ui.theme.OffZapTheme
import io.github.friendlywizard23.offzap.util.Format
import kotlinx.coroutines.launch
import java.io.File

private const val DOUBLE_TAP_SCALE = 2.5f
private const val MAX_SCALE = 5f

/** Photos are decoded at up to twice the screen size so that zooming in stays sharp. */
private const val MAX_DECODE_PX = 4096
private val BAR_BACKGROUND = Color.Black.copy(alpha = 0.55f)

/**
 * Full-screen viewer for the photos, videos and GIFs of a chat. Swipe between them, pinch or
 * double-tap photos to zoom, and tap a photo to hide the bars.
 */
@Composable
fun MediaViewerScreen(
    archiveId: String,
    chatId: Long,
    messageId: Long,
    onBack: () -> Unit,
    onShowInChat: (Long) -> Unit,
) {
    val graph = rememberAppGraph()
    val vm = viewModel { MediaViewerViewModel(graph, archiveId, chatId, messageId) }
    val state by vm.state.collectAsStateWithLifecycle()

    OffZapTheme(darkTheme = true) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                when (val s = state) {
                    MediaViewerViewModel.State.Loading -> {
                        LoadingBox()
                        ViewerTopBar(title = "", subtitle = null, onBack = onBack)
                    }
                    is MediaViewerViewModel.State.Failed -> {
                        MessageBox(title = "The media cannot be shown", text = s.message, icon = Icons.Filled.ErrorOutline)
                        ViewerTopBar(title = "", subtitle = null, onBack = onBack)
                    }
                    is MediaViewerViewModel.State.Ready -> MediaPages(vm, s, onBack, onShowInChat)
                }
            }
        }
    }
}

@Composable
private fun MediaPages(
    vm: MediaViewerViewModel,
    ready: MediaViewerViewModel.State.Ready,
    onBack: () -> Unit,
    onShowInChat: (Long) -> Unit,
) {
    val items = vm.media.collectAsLazyPagingItems()
    if (items.itemCount > 0) {
        Pages(vm, items, ready, onBack, onShowInChat)
    } else {
        when (val refresh = items.loadState.refresh) {
            is LoadState.Error -> MessageBox(
                title = "The media could not be loaded",
                text = archiveErrorMessage(refresh.error),
                icon = Icons.Filled.ErrorOutline,
                action = { Button(onClick = items::retry) { Text("Try again") } },
            )
            is LoadState.Loading -> LoadingBox()
            is LoadState.NotLoading -> MessageBox(
                title = "No media",
                text = "The photos and videos of this chat were not found in the media folder during the import.",
                icon = Icons.Filled.BrokenImage,
            )
        }
        ViewerTopBar(title = ready.chatTitle, subtitle = null, onBack = onBack)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pages(
    vm: MediaViewerViewModel,
    items: LazyPagingItems<MessageEntity>,
    ready: MediaViewerViewModel.State.Ready,
    onBack: () -> Unit,
    onShowInChat: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var chrome by rememberSaveable { mutableStateOf(true) }
    val pagerState = rememberPagerState(initialPage = ready.initialPage.coerceIn(0, items.itemCount - 1)) { items.itemCount }

    val page = pagerState.currentPage
    val current = if (page < items.itemCount) items.peek(page) else null
    // Videos have their own controls that take the taps, so their bars always stay visible.
    val showChrome = chrome || current == null || isMotion(StoredNames.messageKind(current.kind))
    SystemBars(visible = showChrome)

    fun openWith(message: MessageEntity) {
        val file = vm.fileOf(message) ?: return
        scope.launch {
            when (FileOpener.open(context, file, message.mediaName ?: file.name, message.mediaMime)) {
                FileOpener.Result.OPENED -> Unit
                FileOpener.Result.NO_APP -> snackbar.showSnackbar("No app on this device can open this file.")
                FileOpener.Result.FAILED -> snackbar.showSnackbar("The file could not be opened.")
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            key = items.itemKey { it.id },
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { index ->
            val message = items[index]
            val file = message?.let(vm::fileOf)
            if (message == null || file == null) {
                LoadingBox()
            } else {
                val kind = StoredNames.messageKind(message.kind)
                if (isMotion(kind)) {
                    MotionPage(
                        file = file,
                        caption = captionOf(message),
                        loop = kind == MessageKind.GIF,
                        current = index == pagerState.settledPage,
                        onOpenWith = { openWith(message) },
                    )
                } else {
                    PhotoPage(file, captionOf(message), showCaption = chrome, onTap = { chrome = !chrome })
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ViewerTopBar(
                title = when {
                    current == null -> ready.chatTitle
                    current.fromMe -> "You"
                    else -> current.senderName ?: ready.chatTitle
                },
                subtitle = current?.let {
                    "${Format.dateTime(it.timestamp)}  ·  ${Format.count(page + 1)} of ${Format.count(items.itemCount)}"
                },
                onBack = onBack,
                actions = {
                    if (current != null) {
                        ViewerMenu(onShowInChat = { onShowInChat(current.id) }, onOpenWith = { openWith(current) })
                    }
                },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

private fun isMotion(kind: MessageKind): Boolean =
    kind == MessageKind.VIDEO || kind == MessageKind.VIDEO_NOTE || kind == MessageKind.GIF

private fun captionOf(message: MessageEntity): String? = message.text?.takeIf { it.isNotBlank() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerTopBar(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        navigationIcon = { BackButton(onBack) },
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) {
                    Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = BAR_BACKGROUND,
            scrolledContainerColor = BAR_BACKGROUND,
            navigationIconContentColor = Color.White,
            titleContentColor = Color.White,
            actionIconContentColor = Color.White,
        ),
    )
}

@Composable
private fun ViewerMenu(onShowInChat: () -> Unit, onOpenWith: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "More options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Show in chat") },
                leadingIcon = { Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null) },
                onClick = {
                    open = false
                    onShowInChat()
                },
            )
            DropdownMenuItem(
                text = { Text("Open with another app") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                onClick = {
                    open = false
                    onOpenWith()
                },
            )
        }
    }
}

/** Hides the status and navigation bars while the viewer's own bars are hidden. */
@Composable
private fun SystemBars(visible: Boolean) {
    val window = LocalActivity.current?.window
    if (window != null) {
        val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
        LaunchedEffect(controller, visible) {
            if (visible) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        DisposableEffect(controller) {
            onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) {
    val content = remember(text) { formatted(text) }
    Surface(color = BAR_BACKGROUND, contentColor = Color.White, modifier = modifier.fillMaxWidth()) {
        Text(
            text = content,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .navigationBarsPadding()
                .heightIn(max = 160.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun PhotoPage(file: File, caption: String?, showCaption: Boolean, onTap: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        ZoomableImage(file, contentDescription = caption ?: "Photo", onTap = onTap)
        if (showCaption && caption != null) {
            Caption(caption, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun ZoomableImage(file: File, contentDescription: String, onTap: () -> Unit) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var failed by remember(file) { mutableStateOf(false) }
    val currentOnTap by rememberUpdatedState(onTap)
    val request = remember(file) {
        val metrics = context.resources.displayMetrics
        ImageRequest.Builder(context)
            .data(file)
            .size((metrics.widthPixels * 2).coerceAtMost(MAX_DECODE_PX), (metrics.heightPixels * 2).coerceAtMost(MAX_DECODE_PX))
            .build()
    }

    // Keeps the zoomed photo covering the screen instead of sliding away.
    fun clamp(value: Offset, zoom: Float): Offset {
        val maxX = size.width * (zoom - 1f) / 2f
        val maxY = size.height * (zoom - 1f) / 2f
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = { tap ->
                        // Zoom in on the tapped point, or back out.
                        val zoomIn = scale <= 1f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        offset = if (zoomIn) clamp((center - tap) * (DOUBLE_TAP_SCALE - 1f), DOUBLE_TAP_SCALE) else Offset.Zero
                        scale = if (zoomIn) DOUBLE_TAP_SCALE else 1f
                    },
                )
            }
            .pointerInput(Unit) {
                // Pinches always zoom; single-finger drags pan only while zoomed in, so that
                // they swipe to the next photo otherwise.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || scale > 1f) {
                            val newScale = (scale * event.calculateZoom()).coerceIn(1f, MAX_SCALE)
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            offset = when {
                                newScale <= 1f -> Offset.Zero
                                !centroid.isSpecified -> clamp(offset + pan, newScale)
                                else -> {
                                    // Keep the point between the fingers where it is.
                                    val focus = centroid - Offset(size.width / 2f, size.height / 2f)
                                    clamp(focus + pan - (focus - offset) * (newScale / scale), newScale)
                                }
                            }
                            scale = newScale
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            onState = { failed = it is AsyncImagePainter.State.Error },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        if (failed) {
            MessageBox(
                title = "This photo cannot be displayed",
                text = "The file may be damaged or in a format this device does not support.",
                icon = Icons.Filled.BrokenImage,
            )
        }
    }
}

@Composable
private fun MotionPage(file: File, caption: String?, loop: Boolean, current: Boolean, onOpenWith: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (current) {
                VideoPlayer(file, loop, onOpenWith)
            } else {
                // A still frame until the page is selected: only one player exists at a time.
                AsyncImage(
                    model = file,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!loop) {
                    Box(
                        Modifier.size(64.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                }
            }
        }
        if (caption != null) {
            Caption(caption)
        } else {
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

/** Plays a video with controls, or a WhatsApp GIF (a short MP4) as a silent loop. */
@Composable
private fun VideoPlayer(file: File, loop: Boolean, onOpenWith: () -> Unit) {
    val context = LocalContext.current
    var failed by remember(file) { mutableStateOf(false) }
    var playing by remember(file) { mutableStateOf(false) }
    val player = remember(file) {
        ExoPlayer.Builder(context)
            // Silent GIFs must not pause the user's music.
            .setAudioAttributes(AudioAttributes.DEFAULT, !loop)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                if (loop) volume = 0f
                playWhenReady = true
                prepare()
            }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }

    if (failed) {
        MessageBox(
            title = "This video cannot be played",
            text = "The file may be damaged or in a format this device does not support.",
            icon = Icons.Filled.ErrorOutline,
            action = { Button(onClick = onOpenWith) { Text("Open with another app", textAlign = TextAlign.Center) } },
        )
    } else {
        AndroidView(
            factory = { viewContext -> PlayerView(viewContext).apply { useController = !loop } },
            update = { view ->
                view.player = player
                view.keepScreenOn = playing
            },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
