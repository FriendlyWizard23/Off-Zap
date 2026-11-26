package io.github.friendlywizard23.offzap.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Colors of the chat screens that Material's color scheme has no slot for. */
@Immutable
class ArchiveColors(
    val dark: Boolean,
    val topBar: Color,
    val onTopBar: Color,
    val chatBackground: Color,
    val outgoingBubble: Color,
    val incomingBubble: Color,
    val bubbleText: Color,
    val bubbleMeta: Color,
    val quoteBackground: Color,
    val chip: Color,
    val onChip: Color,
    val highlight: Color,
    val searchMatch: Color,
    val accent: Color,
    val avatarBackground: Color,
    val avatarForeground: Color,
    val warning: Color,
    /** Colors of sender names in group chats; a sender always gets the same one. */
    val senderColors: List<Color>,
) {
    fun senderColor(key: String?): Color {
        if (key == null) return accent
        val index = (key.hashCode() and Int.MAX_VALUE) % senderColors.size
        return senderColors[index]
    }
}

private val LightArchiveColors = ArchiveColors(
    dark = false,
    topBar = Color(0xFF008069),
    onTopBar = Color.White,
    chatBackground = Color(0xFFEFEAE2),
    outgoingBubble = Color(0xFFD9FDD3),
    incomingBubble = Color.White,
    bubbleText = Color(0xFF111B21),
    bubbleMeta = Color(0xFF667781),
    quoteBackground = Color(0x0F000000),
    chip = Color(0xFFFFFFFF),
    onChip = Color(0xFF54656F),
    highlight = Color(0x5525D366),
    searchMatch = Color(0xFFFFE082),
    accent = Color(0xFF008069),
    avatarBackground = Color(0xFFDFE5E7),
    avatarForeground = Color.White,
    warning = Color(0xFFB26A00),
    senderColors = listOf(
        Color(0xFF1F7AEC), Color(0xFFD62976), Color(0xFF02A698), Color(0xFFE26A00),
        Color(0xFF7F66FF), Color(0xFF5E8C00), Color(0xFFC13584), Color(0xFF0089B5),
        Color(0xFFA62C71), Color(0xFF00897B), Color(0xFF8E5B00), Color(0xFF3949AB),
    ),
)

private val DarkArchiveColors = ArchiveColors(
    dark = true,
    topBar = Color(0xFF1F2C34),
    onTopBar = Color(0xFFE9EDEF),
    chatBackground = Color(0xFF0B141A),
    outgoingBubble = Color(0xFF005C4B),
    incomingBubble = Color(0xFF202C33),
    bubbleText = Color(0xFFE9EDEF),
    bubbleMeta = Color(0xFF8696A0),
    quoteBackground = Color(0x26000000),
    chip = Color(0xFF182229),
    onChip = Color(0xFF8696A0),
    highlight = Color(0x5500A884),
    searchMatch = Color(0xFF7A5C00),
    accent = Color(0xFF00A884),
    avatarBackground = Color(0xFF6A7175),
    avatarForeground = Color(0xFFCFD4D6),
    warning = Color(0xFFFFB74D),
    senderColors = listOf(
        Color(0xFF53BDEB), Color(0xFFFF72A1), Color(0xFF06CF9C), Color(0xFFFC9775),
        Color(0xFFA791FF), Color(0xFFA5B337), Color(0xFFFA6533), Color(0xFF25D366),
        Color(0xFFE4A8FF), Color(0xFF42C7B8), Color(0xFFFFD279), Color(0xFF7F9CF5),
    ),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF008069),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9FDD3),
    onPrimaryContainer = Color(0xFF0A3D2E),
    secondary = Color(0xFF25D366),
    onSecondary = Color(0xFF0A3D2E),
    secondaryContainer = Color(0xFFE7FCE3),
    onSecondaryContainer = Color(0xFF0A3D2E),
    background = Color.White,
    onBackground = Color(0xFF111B21),
    surface = Color.White,
    onSurface = Color(0xFF111B21),
    surfaceVariant = Color(0xFFF0F2F5),
    onSurfaceVariant = Color(0xFF667781),
    surfaceContainer = Color(0xFFF7F8FA),
    surfaceContainerHigh = Color(0xFFF0F2F5),
    surfaceContainerHighest = Color(0xFFE9EDEF),
    outline = Color(0xFFD1D7DB),
    outlineVariant = Color(0xFFE9EDEF),
    error = Color(0xFFD32F2F),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF00A884),
    onPrimary = Color(0xFF0B141A),
    primaryContainer = Color(0xFF005C4B),
    onPrimaryContainer = Color(0xFFE9EDEF),
    secondary = Color(0xFF25D366),
    onSecondary = Color(0xFF0B141A),
    secondaryContainer = Color(0xFF103529),
    onSecondaryContainer = Color(0xFFE9EDEF),
    background = Color(0xFF111B21),
    onBackground = Color(0xFFE9EDEF),
    surface = Color(0xFF111B21),
    onSurface = Color(0xFFE9EDEF),
    surfaceVariant = Color(0xFF202C33),
    onSurfaceVariant = Color(0xFF8696A0),
    surfaceContainer = Color(0xFF1B262D),
    surfaceContainerHigh = Color(0xFF202C33),
    surfaceContainerHighest = Color(0xFF2A3942),
    outline = Color(0xFF3B4A54),
    outlineVariant = Color(0xFF2A3942),
    error = Color(0xFFF15C6D),
)

val LocalArchiveColors = staticCompositionLocalOf { LightArchiveColors }

/** The app theme; [darkTheme] can be forced for screens that are always dark, like the media viewer. */
@Composable
fun OffZapTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalArchiveColors provides if (darkTheme) DarkArchiveColors else LightArchiveColors) {
        MaterialTheme(colorScheme = if (darkTheme) DarkScheme else LightScheme, content = content)
    }
}

/** The colored WhatsApp-style app bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun archiveTopBarColors(): TopAppBarColors {
    val colors = LocalArchiveColors.current
    return TopAppBarDefaults.topAppBarColors(
        containerColor = colors.topBar,
        scrolledContainerColor = colors.topBar,
        navigationIconContentColor = colors.onTopBar,
        titleContentColor = colors.onTopBar,
        actionIconContentColor = colors.onTopBar,
    )
}
