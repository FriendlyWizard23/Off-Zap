package io.github.friendlywizard23.offzap.ui.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.ui.common.archiveErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Which chats the list shows, like WhatsApp's filter chips. */
enum class ChatFilter { ALL, GROUPS, ARCHIVED }

class ChatsViewModel(private val graph: AppGraph, private val archiveId: String) : ViewModel() {

    sealed interface State {
        data object Loading : State
        class Ready(val chats: List<ChatEntity>) : State
        class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    val archiveName: StateFlow<String?> = graph.store.archives
        .map { list -> list?.firstOrNull { it.id == archiveId }?.name }
        .stateIn(viewModelScope, SharingStarted.Eagerly, graph.store.entry(archiveId)?.name)

    init {
        load()
    }

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            _state.value = try {
                State.Ready(graph.sessions.database(archiveId).dao().chats())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                State.Failed(archiveErrorMessage(e))
            }
        }
    }
}
