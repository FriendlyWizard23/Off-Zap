package io.github.friendlywizard23.offzap.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.data.db.ArchiveDatabase
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.export.ExportNames
import io.github.friendlywizard23.offzap.export.TaskState
import io.github.friendlywizard23.offzap.ui.common.archiveErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.io.File

/** A message to scroll to and highlight. */
class Focus(val messageId: Long, val position: Int)

class ChatViewModel(
    private val graph: AppGraph,
    private val archiveId: String,
    private val chatId: Long,
    focusMessageId: Long?,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        class Ready(val chat: ChatEntity, val kind: ChatKind) : State
        class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Where the chat opens: the message from a search result or "Show in chat", if any. */
    private val _focus = MutableStateFlow<Focus?>(null)
    val focus: StateFlow<Focus?> = _focus.asStateFlow()

    val taskState: StateFlow<TaskState> = graph.tasks.state

    private val database = CompletableDeferred<ArchiveDatabase>()
    private var initialKey: Int? = null

    val mediaDirectory: File = graph.store.files(archiveId).mediaDirectory

    val audio = AudioPlayback(graph.context, viewModelScope)

    /** Messages, newest first: the list is laid out bottom-up like WhatsApp's. */
    val messages: Flow<PagingData<MessageEntity>> = flow {
        val db = database.await()
        emitAll(Pager(PAGING, initialKey = initialKey) { db.dao().messages(chatId) }.flow)
    }.cachedIn(viewModelScope)

    init {
        viewModelScope.launch {
            try {
                val db = graph.sessions.database(archiveId)
                val dao = db.dao()
                val chat = dao.chat(chatId)
                if (chat == null) {
                    _state.value = State.Failed("This chat is not in the archive.")
                    return@launch
                }
                val target = focusMessageId?.let { dao.message(it) }?.takeIf { it.chatId == chatId && it.visible }
                if (target != null) {
                    val position = dao.positionOf(chatId, target.sortKey, target.id)
                    // Start loading around the message so that it is on screen right away.
                    initialKey = (position - PAGING.initialLoadSize / 2).coerceAtLeast(0)
                    _focus.value = Focus(target.id, position)
                }
                _state.value = State.Ready(chat, StoredNames.chatKind(chat.kind))
                database.complete(db)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = State.Failed(archiveErrorMessage(e))
            }
        }
    }

    /** Finds the message a reply quotes; null when it is not in the archive. */
    suspend fun locateQuote(keyId: String): Focus? {
        val dao = database.await().dao()
        val id = dao.idForKey(chatId, keyId) ?: return null
        val message = dao.message(id) ?: return null
        return Focus(id, dao.positionOf(chatId, message.sortKey, message.id))
    }

    fun focusShown() {
        _focus.value = null
    }

    fun fileOf(message: MessageEntity): File? = message.mediaFile?.let { File(mediaDirectory, it) }

    fun exportFileName(chat: ChatEntity, includeMedia: Boolean): String {
        val extension = if (includeMedia) "zip" else "txt"
        return ExportNames.fileName("WhatsApp Chat - ${chat.title}.$extension", "WhatsApp Chat.$extension")
    }

    /** Returns false when another export, check or deletion is still running. */
    fun export(chat: ChatEntity, target: Uri, includeMedia: Boolean): Boolean =
        graph.tasks.exportChat(archiveId, chat.id, chat.title, target, includeMedia)

    fun cancelTask() = graph.tasks.cancel()

    fun acknowledgeTask() = graph.tasks.acknowledge()

    override fun onCleared() {
        audio.release()
    }

    companion object {
        val PAGING = PagingConfig(pageSize = 60, initialLoadSize = 120, jumpThreshold = 240)
    }
}
