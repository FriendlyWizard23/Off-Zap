package io.github.friendlywizard23.offzap.ui.media

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.data.db.ArchiveDatabase
import io.github.friendlywizard23.offzap.data.db.MessageEntity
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

/** Pages through the photos, videos and GIFs of one chat, starting at the one that was tapped. */
class MediaViewerViewModel(
    graph: AppGraph,
    archiveId: String,
    private val chatId: Long,
    messageId: Long,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        class Ready(val chatTitle: String, val initialPage: Int) : State
        class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private val database = CompletableDeferred<ArchiveDatabase>()
    private var initialKey: Int? = null

    private val mediaDirectory: File = graph.store.files(archiveId).mediaDirectory

    /** The chat's visual media that is in the archive, oldest first like WhatsApp's viewer. */
    val media: Flow<PagingData<MessageEntity>> = flow {
        val db = database.await()
        emitAll(Pager(PAGING, initialKey = initialKey) { db.dao().media(chatId) }.flow)
    }.cachedIn(viewModelScope)

    init {
        viewModelScope.launch {
            try {
                val db = graph.sessions.database(archiveId)
                val dao = db.dao()
                val title = dao.chat(chatId)?.title.orEmpty()
                val target = dao.message(messageId)?.takeIf { it.chatId == chatId }
                val position = if (target == null) 0 else dao.mediaPosition(chatId, target.sortKey, target.id)
                initialKey = (position - PAGING.initialLoadSize / 2).coerceAtLeast(0)
                _state.value = State.Ready(title, position)
                database.complete(db)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = State.Failed(archiveErrorMessage(e))
            }
        }
    }

    fun fileOf(message: MessageEntity): File? = message.mediaFile?.let { File(mediaDirectory, it) }

    private companion object {
        val PAGING = PagingConfig(pageSize = 20, initialLoadSize = 40, jumpThreshold = 120)
    }
}
