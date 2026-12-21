package com.twentygx.tgxcode.ui.bubble

import androidx.compose.runtime.mutableStateSetOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.message
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.Conversation
import com.twentygx.tgxcode.data.repo.applyEvents
import com.twentygx.tgxcode.data.repo.applyLiveEvent
import com.twentygx.tgxcode.data.repo.conversationOf
import com.twentygx.tgxcode.di.AppContainer
import com.twentygx.tgxcode.service.RequestedChat
import com.twentygx.tgxcode.service.RequestedNotifier
import com.twentygx.tgxcode.ui.conversation.AskAnswers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The bubble: the shared feed of requested notifications, and one session's transcript
 * opened from it.
 *
 * **Its own copy of the conversation.** The bridge follows one session per client, and
 * [BridgeRepository.conversation] is the app's. Taking it over would blank the
 * conversation open behind the bubble. So this reads the session itself, and keeps up
 * with `/since` instead of the stream's tail:
 *
 * - when it comes to the front;
 * - when the session's board card or runner status moves, or a turn ends;
 * - every few seconds while the session is working and the bubble is showing.
 *
 * Asks are folded in by [applyLiveEvent] and answered through [AskAnswers], the
 * conversation screen's own rules and calls.
 */
class BubbleViewModel(private val container: AppContainer) : ViewModel() {

    val repo: BridgeRepository = container.repository
    val status = container.status
    private val api = container.api

    val asks = AskAnswers(repo, container.sudoDevices, viewModelScope)

    private val _feed = MutableStateFlow<List<NotificationRow>>(emptyList())
    val feed: StateFlow<List<NotificationRow>> = _feed.asStateFlow()

    private val _feedLoaded = MutableStateFlow(false)
    val feedLoaded: StateFlow<Boolean> = _feedLoaded.asStateFlow()

    /** The session open in the bubble, or null for the feed. */
    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()

    private val _conversation = MutableStateFlow<Conversation?>(null)
    val conversation: StateFlow<Conversation?> = _conversation.asStateFlow()

    /** Why the open session could not be read, if it could not. */
    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    /** Bumped when a mode is picked: the picks live in the repository, which Compose cannot see. */
    private val _picks = MutableStateFlow(0)
    val picks: StateFlow<Int> = _picks.asStateFlow()

    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now.asStateFlow()

    val expandedTools = mutableStateSetOf<String>()

    /** How many of your turns the bubble reads. Small: it is a glance. */
    private var turns = TURNS

    private val reading = Mutex()
    private var visibleJob: Job? = null

    init {
        viewModelScope.launch {
            repo.events.collect { event ->
                if (event is StreamEvent.NotificationFiled && event.row.type == RequestedNotifier.TYPE) {
                    _feed.value = RequestedChat.mergeFeed(_feed.value, listOf(event.row))
                }
                val open = _conversation.value ?: return@collect
                val next = open.applyLiveEvent(event)
                if (next !== open) _conversation.value = next
                val about = when (event) {
                    is StreamEvent.RunnerStatusChanged -> event.status.sessionId
                    is StreamEvent.TurnComplete -> event.sessionId
                    is StreamEvent.Reset -> event.sessionId
                    else -> null
                }
                if (about == open.sessionId) refresh()
            }
        }
        // The board is followed on every screen, so a card moving is the nudge for a
        // session the stream is not tailing here.
        viewModelScope.launch {
            _selected.collectLatest { id ->
                if (id == null) return@collectLatest
                repo.board
                    .map { board -> board?.sessions?.firstOrNull { it.sessionId == id } }
                    .distinctUntilChanged()
                    // The first is the card as it stands, which the open already read.
                    .drop(1)
                    .collect { refresh() }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                _now.value = System.currentTimeMillis()
                delay(30_000)
            }
        }
    }

    fun loadFeed() = viewModelScope.launch {
        when (val result = api.notifications(scope = "all", limit = RequestedChat.MAX_FEED, type = RequestedNotifier.TYPE)) {
            is ApiResult.Ok -> _feed.value = RequestedChat.mergeFeed(_feed.value, result.value.notifications)
            else -> Unit
        }
        _feedLoaded.value = true
    }

    fun open(sessionId: String) {
        if (_selected.value == sessionId) return
        _selected.value = sessionId
        _conversation.value = null
        _loadError.value = null
        _draft.value = ""
        expandedTools.clear()
        turns = TURNS
        viewModelScope.launch { load(sessionId) }
    }

    fun back() {
        _selected.value = null
        _conversation.value = null
        _loadError.value = null
    }

    /** While the bubble is on screen: keep up, faster while the session is working. */
    fun setVisible(visible: Boolean) {
        visibleJob?.cancel()
        if (!visible) return
        visibleJob = viewModelScope.launch {
            loadFeed()
            refresh()
            while (isActive) {
                val working = _conversation.value?.runner?.state.let { it == "busy" || it == "starting" }
                delay(if (working) WORKING_POLL_MILLIS else IDLE_POLL_MILLIS)
                refresh()
            }
        }
    }

    private suspend fun load(sessionId: String) = reading.withLock {
        when (val result = api.session(sessionId, turns = turns)) {
            is ApiResult.Ok -> if (_selected.value == sessionId) {
                _conversation.value = conversationOf(sessionId, result.value)
                _loadError.value = null
            }
            is ApiResult.Http -> if (_selected.value == sessionId) {
                _loadError.value = if (result.status == 404) "That session is gone." else result.message()
            }
            else -> if (_selected.value == sessionId && _conversation.value == null) {
                _loadError.value = result.message()
            }
        }
    }

    /** Whatever was written since the last read. */
    private fun refresh() = viewModelScope.launch {
        val open = _conversation.value
        if (open == null) {
            _selected.value?.let { load(it) }
            return@launch
        }
        val result = reading.withLock { api.since(open.sessionId, open.offset) }
        if (result !is ApiResult.Ok) return@launch
        if (result.value.reset) return@launch load(open.sessionId)
        val current = _conversation.value?.takeIf { it.sessionId == open.sessionId } ?: return@launch
        _conversation.value = current.applyEvents(result.value.events, result.value.offset)
    }

    /** "Load earlier", in a glance: read more turns. */
    fun loadMore() {
        val id = _selected.value ?: return
        turns += TURNS
        viewModelScope.launch { load(id) }
    }

    fun setDraft(text: String) {
        _draft.value = text
    }

    /** The mode the composer shows and a send carries: a pick first, then the session's own. */
    fun modeFor(sessionId: String): String =
        repo.pendingMode(sessionId)
            ?: _conversation.value?.takeIf { it.sessionId == sessionId }?.let {
                it.runner?.permissionMode ?: it.summary.permissionMode
            }
            ?: "auto"

    fun setMode(sessionId: String, mode: String) {
        repo.setPendingMode(sessionId, mode)
        _picks.value++
    }

    /** The app's send: [BridgeRepository.send], which reports a failure and hands the text back. */
    fun send(sessionId: String) = viewModelScope.launch {
        val text = _draft.value.trim()
        if (text.isEmpty() || _sending.value) return@launch
        _sending.value = true
        _draft.value = ""
        val back = repo.send(sessionId, text, modeFor(sessionId))
        if (back != null) _draft.value = listOf(back, _draft.value).filter { it.isNotBlank() }.joinToString("\n\n")
        _sending.value = false
        refresh()
    }

    fun stop(sessionId: String) = viewModelScope.launch { repo.stop(sessionId) }

    fun toggleTool(id: String) {
        if (!expandedTools.add(id)) expandedTools.remove(id)
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = BubbleViewModel(container) as T
    }

    companion object {
        const val TURNS = 3
        const val WORKING_POLL_MILLIS = 3_000L
        const val IDLE_POLL_MILLIS = 15_000L
    }
}
