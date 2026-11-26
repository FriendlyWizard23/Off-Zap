package io.github.friendlywizard23.offzap.ui.info

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.data.db.MessageEntity
import io.github.friendlywizard23.offzap.data.db.ParticipantEntity
import io.github.friendlywizard23.offzap.ui.common.archiveErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Details of one chat: who took part, its newest photos and videos, and what the archive holds of it. */
class ChatInfoViewModel(
    private val graph: AppGraph,
    private val archiveId: String,
    private val chatId: Long,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        class Ready(
            val chat: ChatEntity,
            val kind: ChatKind,
            val participants: List<ParticipantEntity>,
            /** The newest photos and videos, newest first. */
            val media: List<MessageEntity>,
            val mediaCount: Int,
            val firstMessageAt: Long?,
        ) : State
        class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private val mediaDirectory: File = graph.store.files(archiveId).mediaDirectory

    init {
        viewModelScope.launch {
            _state.value = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                State.Failed(archiveErrorMessage(e))
            }
        }
    }

    private suspend fun load(): State {
        val dao = graph.sessions.database(archiveId).dao()
        val chat = dao.chat(chatId) ?: return State.Failed("This chat is not in the archive.")
        return State.Ready(
            chat = chat,
            kind = StoredNames.chatKind(chat.kind),
            participants = dao.participants(chatId),
            media = dao.recentMedia(chatId, MEDIA_SHOWN),
            mediaCount = dao.mediaCount(chatId),
            firstMessageAt = dao.firstMessageAt(chatId),
        )
    }

    fun fileOf(message: MessageEntity): File? = message.mediaFile?.let { File(mediaDirectory, it) }

    private companion object {
        const val MEDIA_SHOWN = 15
    }
}
