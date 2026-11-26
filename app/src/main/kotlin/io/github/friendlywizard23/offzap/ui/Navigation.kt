package io.github.friendlywizard23.offzap.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.friendlywizard23.offzap.ui.about.AboutScreen
import io.github.friendlywizard23.offzap.ui.archives.ArchiveInfoScreen
import io.github.friendlywizard23.offzap.ui.archives.ArchivesScreen
import io.github.friendlywizard23.offzap.ui.chat.ChatScreen
import io.github.friendlywizard23.offzap.ui.chats.ChatsScreen
import io.github.friendlywizard23.offzap.ui.info.ChatInfoScreen
import io.github.friendlywizard23.offzap.ui.media.MediaViewerScreen
import io.github.friendlywizard23.offzap.ui.search.SearchScreen
import io.github.friendlywizard23.offzap.ui.wizard.WizardScreen

/** Navigation routes. Archive ids are UUIDs, so they need no escaping. */
object Routes {
    const val ARCHIVES = "archives"
    const val WIZARD = "wizard"
    const val ABOUT = "about"
    const val CHATS = "chats/{archiveId}"
    const val CHAT = "chat/{archiveId}/{chatId}?focus={focus}"
    const val MEDIA = "media/{archiveId}/{chatId}/{messageId}"
    const val SEARCH = "search/{archiveId}?chat={chat}"
    const val CHAT_INFO = "chatinfo/{archiveId}/{chatId}"
    const val ARCHIVE_INFO = "archiveinfo/{archiveId}"

    fun chats(archiveId: String) = "chats/$archiveId"

    fun chat(archiveId: String, chatId: Long, focus: Long? = null) =
        "chat/$archiveId/$chatId" + (if (focus != null) "?focus=$focus" else "")

    fun media(archiveId: String, chatId: Long, messageId: Long) = "media/$archiveId/$chatId/$messageId"

    fun search(archiveId: String, chatId: Long? = null) =
        "search/$archiveId" + (if (chatId != null) "?chat=$chatId" else "")

    fun chatInfo(archiveId: String, chatId: Long) = "chatinfo/$archiveId/$chatId"

    fun archiveInfo(archiveId: String) = "archiveinfo/$archiveId"
}

private const val NONE = -1L

private fun NavHostController.back() {
    popBackStack()
}

@Composable
fun OffZapNavHost() {
    val nav = rememberNavController()
    val archiveArg = navArgument("archiveId") { type = NavType.StringType }
    val chatArg = navArgument("chatId") { type = NavType.LongType }

    NavHost(navController = nav, startDestination = Routes.ARCHIVES) {
        composable(Routes.ARCHIVES) {
            ArchivesScreen(
                onOpenArchive = { id -> nav.navigate(Routes.chats(id)) { launchSingleTop = true } },
                onImport = { nav.navigate(Routes.WIZARD) { launchSingleTop = true } },
                onArchiveInfo = { id -> nav.navigate(Routes.archiveInfo(id)) },
                onAbout = { nav.navigate(Routes.ABOUT) },
            )
        }

        composable(Routes.WIZARD) {
            WizardScreen(
                onBack = { nav.back() },
                onOpenArchive = { id ->
                    nav.navigate(Routes.chats(id)) { popUpTo(Routes.ARCHIVES) }
                },
            )
        }

        composable(Routes.ABOUT) {
            AboutScreen(onBack = { nav.back() })
        }

        composable(Routes.CHATS, arguments = listOf(archiveArg)) { entry ->
            val archiveId = entry.arguments?.getString("archiveId").orEmpty()
            ChatsScreen(
                archiveId = archiveId,
                onBack = { nav.back() },
                onOpenChat = { chatId -> nav.navigate(Routes.chat(archiveId, chatId)) },
                onSearch = { nav.navigate(Routes.search(archiveId)) },
                onArchiveInfo = { nav.navigate(Routes.archiveInfo(archiveId)) },
            )
        }

        composable(
            Routes.CHAT,
            arguments = listOf(
                archiveArg,
                chatArg,
                navArgument("focus") {
                    type = NavType.LongType
                    defaultValue = NONE
                },
            ),
        ) { entry ->
            val args = entry.arguments
            val archiveId = args?.getString("archiveId").orEmpty()
            val chatId = args?.getLong("chatId") ?: NONE
            val focus = args?.getLong("focus", NONE) ?: NONE
            ChatScreen(
                archiveId = archiveId,
                chatId = chatId,
                focusMessageId = focus.takeIf { it != NONE },
                onBack = { nav.back() },
                onOpenMedia = { messageId -> nav.navigate(Routes.media(archiveId, chatId, messageId)) },
                onSearch = { nav.navigate(Routes.search(archiveId, chatId)) },
                onChatInfo = { nav.navigate(Routes.chatInfo(archiveId, chatId)) },
            )
        }

        composable(
            Routes.MEDIA,
            arguments = listOf(archiveArg, chatArg, navArgument("messageId") { type = NavType.LongType }),
        ) { entry ->
            val args = entry.arguments
            val archiveId = args?.getString("archiveId").orEmpty()
            val chatId = args?.getLong("chatId") ?: NONE
            MediaViewerScreen(
                archiveId = archiveId,
                chatId = chatId,
                messageId = args?.getLong("messageId") ?: NONE,
                onBack = { nav.back() },
                onShowInChat = { messageId ->
                    nav.navigate(Routes.chat(archiveId, chatId, messageId)) {
                        popUpTo(Routes.CHAT) { inclusive = true }
                    }
                },
            )
        }

        composable(
            Routes.SEARCH,
            arguments = listOf(
                archiveArg,
                navArgument("chat") {
                    type = NavType.LongType
                    defaultValue = NONE
                },
            ),
        ) { entry ->
            val args = entry.arguments
            val archiveId = args?.getString("archiveId").orEmpty()
            val chat = args?.getLong("chat", NONE) ?: NONE
            SearchScreen(
                archiveId = archiveId,
                chatId = chat.takeIf { it != NONE },
                onBack = { nav.back() },
                onOpenMessage = { chatId, messageId -> nav.navigate(Routes.chat(archiveId, chatId, messageId)) },
                onOpenChat = { chatId -> nav.navigate(Routes.chat(archiveId, chatId)) },
            )
        }

        composable(Routes.CHAT_INFO, arguments = listOf(archiveArg, chatArg)) { entry ->
            val args = entry.arguments
            val archiveId = args?.getString("archiveId").orEmpty()
            val chatId = args?.getLong("chatId") ?: NONE
            ChatInfoScreen(
                archiveId = archiveId,
                chatId = chatId,
                onBack = { nav.back() },
                onOpenMedia = { messageId -> nav.navigate(Routes.media(archiveId, chatId, messageId)) },
                onSearch = { nav.navigate(Routes.search(archiveId, chatId)) },
            )
        }

        composable(Routes.ARCHIVE_INFO, arguments = listOf(archiveArg)) { entry ->
            val archiveId = entry.arguments?.getString("archiveId").orEmpty()
            ArchiveInfoScreen(
                archiveId = archiveId,
                onBack = { nav.back() },
                onDeleted = { nav.popBackStack(Routes.ARCHIVES, inclusive = false) },
            )
        }
    }
}
