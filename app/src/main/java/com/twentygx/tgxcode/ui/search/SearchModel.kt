package com.twentygx.tgxcode.ui.search

import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.message
import com.twentygx.tgxcode.data.model.SearchHit
import com.twentygx.tgxcode.data.model.SearchResponse
import com.twentygx.tgxcode.data.model.SearchSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/** Typing pauses this long before a request is made. */
const val SEARCH_DEBOUNCE_MILLIS = 300L

/** The bridge's own cap; a longer query is a 400, so the field stops at it. */
const val SEARCH_MAX_QUERY = 200

/** What the results area shows. */
sealed interface SearchState {
    /** Nothing typed: the recent searches. */
    data object Idle : SearchState

    data object Loading : SearchState

    data class Results(val response: SearchResponse) : SearchState

    data class Empty(val query: String) : SearchState

    data class Failed(val message: String) : SearchState
}

/** The field's text, and a [nonce] that makes "Try again" a different request from the last. */
data class SearchRequest(val query: String, val nonce: Int = 0)

/**
 * Requests in, states out. Debounced so a burst of typing is one request, and
 * `transformLatest` so a newer request cancels the one still in flight — which, with
 * [com.twentygx.tgxcode.data.net.BridgeApi.search] aborting its call, really stops it.
 * Clearing the field answers at once rather than after the pause.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
fun searchStates(
    requests: Flow<SearchRequest>,
    run: suspend (String) -> ApiResult<SearchResponse>,
): Flow<SearchState> = requests
    .map { it.copy(query = it.query.trim()) }
    .distinctUntilChanged()
    .debounce { if (it.query.isEmpty()) 0L else SEARCH_DEBOUNCE_MILLIS }
    .transformLatest { request ->
        if (request.query.isEmpty()) {
            emit(SearchState.Idle)
            return@transformLatest
        }
        emit(SearchState.Loading)
        emit(
            when (val result = run(request.query)) {
                is ApiResult.Ok ->
                    if (result.value.sessions.isEmpty()) SearchState.Empty(request.query) else SearchState.Results(result.value)
                else -> SearchState.Failed(result.message())
            },
        )
    }

/** Who spoke: you, the agent by name (not always "Claude"), or a tool. */
fun hitSpeaker(session: SearchSession, hit: SearchHit): String = when (hit.kind) {
    "user" -> "You"
    "tool" -> "Tool"
    else -> session.agent?.name?.takeIf { it.isNotBlank() } ?: "Claude"
}

/** "You · turn 3": the speaker, and the turn when there is one (0 is text before your first message). */
fun hitLabel(session: SearchSession, hit: SearchHit): String =
    listOfNotNull(hitSpeaker(session, hit), "turn ${hit.turnNo}".takeIf { hit.turnNo > 0 }).joinToString(" · ")

/**
 * What to say beneath the list so it is not mistaken for complete: sessions left out
 * by the limit, and sessions the bridge's index had not yet caught up with.
 */
fun searchNotes(response: SearchResponse): List<String> {
    val notes = mutableListOf<String>()
    if (response.truncated) {
        notes += "Showing ${response.sessions.size} of ${response.matched} sessions — add a word to narrow it."
    }
    if (response.pending > 0) {
        val sessions = "session${if (response.pending == 1) "" else "s"}"
        notes += "Still indexing ${response.pending} $sessions; search again in a moment for more."
    }
    return notes
}
