package io.github.friendlywizard23.offzap.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.friendlywizard23.offzap.AppGraph
import io.github.friendlywizard23.offzap.core.archive.SearchQuery
import io.github.friendlywizard23.offzap.core.archive.StoredNames
import io.github.friendlywizard23.offzap.core.msgstore.ChatKind
import io.github.friendlywizard23.offzap.core.msgstore.MessageKind
import io.github.friendlywizard23.offzap.core.msgstore.MessagePreview
import io.github.friendlywizard23.offzap.data.db.ArchiveDao
import io.github.friendlywizard23.offzap.data.db.ChatEntity
import io.github.friendlywizard23.offzap.data.db.SearchHit
import io.github.friendlywizard23.offzap.ui.common.Highlighted
import io.github.friendlywizard23.offzap.ui.common.Highlights
import io.github.friendlywizard23.offzap.ui.common.archiveErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.Normalizer

/**
 * Searches the messages of an archive, or of one chat when [chatId] is set. Everything runs as
 * queries on the local archive database; see SearchQuery for how input becomes a query.
 */
class SearchViewModel(
    private val graph: AppGraph,
    private val archiveId: String,
    private val chatId: Long?,
) : ViewModel() {

    /** A message that matched, with what is needed to show it in the result list. */
    class MessageResult(
        val messageId: Long,
        val chatId: Long,
        val chatTitle: String,
        val chatKind: ChatKind,
        val hasAvatar: Boolean,
        val fromMe: Boolean,
        val senderName: String?,
        val timestamp: Long,
        val excerpt: Highlighted,
    )

    sealed interface State {
        /** Nothing to search for yet. */
        data object Idle : State
        data object Searching : State
        class Results(
            val query: String,
            val chats: List<ChatEntity>,
            val messages: List<MessageResult>,
            /** True when there were more matches than [LIMIT]; the newest are shown. */
            val truncated: Boolean,
        ) : State
        class Failed(val message: String) : State
    }

    /** What the search field shows; held here so it survives rotation and navigating to a result. */
    var query by mutableStateOf("")
        private set

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** True while a search runs; earlier results stay visible meanwhile. */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** The chat searched in, once loaded; always null for a search of the whole archive. */
    private val _chat = MutableStateFlow<ChatEntity?>(null)
    val chat: StateFlow<ChatEntity?> = _chat.asStateFlow()

    private val chatCache = HashMap<Long, ChatEntity>()
    private var listedChats: List<ChatEntity>? = null
    private var job: Job? = null
    private var generation = 0

    init {
        if (chatId != null) {
            viewModelScope.launch {
                try {
                    _chat.value = dao().chat(chatId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Only used for the placeholder text; a search would report the problem.
                }
            }
        }
    }

    fun onQuery(text: String) {
        if (text == query) return
        query = text
        schedule(text, DEBOUNCE_MS)
    }

    /** Searches without waiting, e.g. when the keyboard's search key is pressed. */
    fun searchNow() = schedule(query, 0)

    private fun schedule(text: String, delayMs: Long) {
        job?.cancel()
        val current = ++generation
        if (text.isBlank()) {
            _busy.value = false
            _state.value = State.Idle
            return
        }
        job = viewModelScope.launch {
            delay(delayMs)
            _busy.value = true
            if (_state.value !is State.Results) _state.value = State.Searching
            val result = try {
                search(text.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                State.Failed(archiveErrorMessage(e))
            }
            // A newer search may have started while the database was busy with this one.
            if (current == generation) {
                _state.value = result
                _busy.value = false
            }
        }
    }

    private suspend fun dao(): ArchiveDao = graph.sessions.database(archiveId).dao()

    private suspend fun search(text: String): State {
        val dao = dao()
        val query = SearchQuery.parse(text) ?: return State.Idle
        val terms = Highlights.terms(text)
        val messages = when (query) {
            is SearchQuery.FullText -> try {
                fullText(dao, query.match, terms)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // FtsQuery quotes every word, so this should not happen; a slower search still answers.
                substring(dao, likePattern(terms), terms)
            }
            is SearchQuery.Substring -> substring(dao, query.pattern, terms)
        }
        val chats = if (chatId == null) matchingChats(dao, text) else emptyList()
        return State.Results(text, chats, messages, truncated = messages.size >= LIMIT)
    }

    private suspend fun fullText(dao: ArchiveDao, match: String, terms: List<String>): List<MessageResult> {
        val hits = dao.searchFullText(match, chatId, LIMIT)
        val snippets = HashMap<Long, String>()
        for (ids in hits.map { it.id }.chunked(CHUNK)) {
            for (row in dao.snippets(match, ids)) row.snippet?.let { snippets[row.id] = it }
        }
        return hits.map { hit ->
            val snippet = snippets[hit.id]
            val excerpt = if (snippet != null) {
                withIcon(hit, Highlights.oneLine(Highlights.parseSnippet(snippet)))
            } else {
                Highlights.excerpt(hit.preview, terms)
            }
            result(dao, hit, excerpt)
        }
    }

    private suspend fun substring(dao: ArchiveDao, pattern: String, terms: List<String>): List<MessageResult> {
        val hits = dao.searchSubstring(pattern, chatId, LIMIT)
        val texts = HashMap<Long, String>()
        for (ids in hits.map { it.id }.chunked(CHUNK)) {
            for (row in dao.searchTexts(ids)) row.snippet?.let { texts[row.id] = it }
        }
        return hits.map { hit ->
            val text = texts[hit.id]
            val excerpt = if (text != null) {
                withIcon(hit, Highlights.excerpt(text, terms))
            } else {
                Highlights.excerpt(hit.preview, terms)
            }
            result(dao, hit, excerpt)
        }
    }

    /** Media and other non-text results get the icon the chat list uses ("📄 report.pdf"). */
    private fun withIcon(hit: SearchHit, excerpt: Highlighted): Highlighted {
        val kind = StoredNames.messageKind(hit.kind)
        if (kind == MessageKind.TEXT) return excerpt
        val icon = MessagePreview.icon(kind) ?: return excerpt
        return Highlights.prefixed("$icon ", excerpt)
    }

    private suspend fun result(dao: ArchiveDao, hit: SearchHit, excerpt: Highlighted): MessageResult {
        val chat = chatOf(dao, hit.chatId)
        return MessageResult(
            messageId = hit.id,
            chatId = hit.chatId,
            chatTitle = chat?.title ?: "Unknown chat",
            chatKind = StoredNames.chatKind(chat?.kind),
            hasAvatar = chat?.hasAvatar == true,
            fromMe = hit.fromMe,
            senderName = hit.senderName,
            timestamp = hit.timestamp,
            excerpt = excerpt,
        )
    }

    private suspend fun chatOf(dao: ArchiveDao, id: Long): ChatEntity? {
        chatCache[id]?.let { return it }
        val chat = dao.chat(id) ?: return null
        chatCache[id] = chat
        return chat
    }

    /** Chats whose name (ignoring case and accents) or phone number contains the query. */
    private suspend fun matchingChats(dao: ArchiveDao, text: String): List<ChatEntity> {
        val chats = listedChats ?: dao.chats().also { list ->
            listedChats = list
            for (chat in list) chatCache[chat.id] = chat
        }
        val folded = fold(text)
        val digits = text.filter { it.isDigit() }
        val phoneQuery = digits.length >= 3 && text.all { it.isDigit() || it in PHONE_PUNCTUATION }
        return chats.filter { chat ->
            fold(chat.title).contains(folded) ||
                (phoneQuery && chat.phone?.filter { it.isDigit() }?.contains(digits) == true)
        }.take(MAX_CHATS)
    }

    private fun likePattern(terms: List<String>): String =
        terms.joinToString("%", prefix = "%", postfix = "%") { SearchQuery.escapeLike(it) }

    companion object {
        /** Matching messages shown, newest first; more words narrow a search down. */
        const val LIMIT = 300
        private const val MAX_CHATS = 50
        private const val CHUNK = 200
        private const val DEBOUNCE_MS = 300L
        private const val PHONE_PUNCTUATION = " +-()."
        private val MARKS = Regex("\\p{Mn}+")

        private fun fold(text: String): String =
            MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()
    }
}
