package com.twentygx.tgxcode.data.compose

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.AttachmentRef
import com.twentygx.tgxcode.data.repo.ConnState
import com.twentygx.tgxcode.data.repo.Delivery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.UnknownHostException
import java.util.UUID

/**
 * What the composer keeps on disk: each session's unsent draft, and the outbox of
 * messages written while the bridge could not be reached.
 *
 * The composer used to live only in the ViewModel. Its text was lost when the process
 * died, and when you opened another session. A send that never reached the bridge was
 * handed back with an error. Both ideas come from T3 Code's mobile app.
 */
@Serializable
data class ComposerState(
    val drafts: Map<String, SavedDraft> = emptyMap(),
    val outbox: List<OutboxItem> = emptyList(),
)

@Serializable
data class SavedDraft(
    val text: String = "",
    /** Files already uploaded to the session. Only ready ones are kept; see [SavedFile]. */
    val files: List<SavedFile> = emptyList(),
    val at: Long = 0,
) {
    val isEmpty: Boolean get() = text.isBlank() && files.isEmpty()
}

/**
 * A chip that was uploaded before the draft was put away. The file is already on the
 * desktop, so [ref] is all a send needs. The picked [uri] is kept only for the
 * thumbnail, which may no longer open once its grant has lapsed. The chip then shows
 * without a picture.
 */
@Serializable
data class SavedFile(
    val uri: String,
    val name: String,
    val size: Long? = null,
    val mediaType: String? = null,
    val ref: AttachmentRef,
)

/** A message waiting for the bridge, with everything its send needs. */
@Serializable
data class OutboxItem(
    val id: String,
    val sessionId: String,
    val text: String,
    val mode: String,
    val model: String = "",
    val effort: String? = null,
    val attachments: List<AttachmentRef> = emptyList(),
    val queuedAt: Long,
)

/** The decisions, kept free of Android and I/O so they can be tested on the JVM. */
object OutboxRules {

    /** How long an untouched draft is kept, and how many at most. */
    const val DRAFT_MAX_AGE_MILLIS = 30L * 24 * 60 * 60 * 1000
    const val MAX_DRAFTS = 50

    /**
     * A failure that proves the request never left the phone. Only these are queued.
     *
     * The bridge's send has no idempotency key. If a request timed out or its socket
     * reset after it was written, it may have been delivered. Sending it again could post
     * the message twice, so such a failure goes back to its author like any other.
     */
    fun neverReached(cause: Throwable): Boolean =
        cause is ConnectException || cause is UnknownHostException ||
            cause is NoRouteToHostException || cause is PortUnreachableException

    /** Whether the connection is up enough to try the outbox. */
    fun canFlush(state: ConnState): Boolean = state == ConnState.Live || state == ConnState.Polling

    /** Drops empty and stale drafts, and keeps at most [MAX_DRAFTS] of the newest. */
    fun prune(drafts: Map<String, SavedDraft>, now: Long): Map<String, SavedDraft> =
        drafts.filterValues { !it.isEmpty && now - it.at <= DRAFT_MAX_AGE_MILLIS }
            .entries
            .sortedByDescending { it.value.at }
            .take(MAX_DRAFTS)
            .associate { it.key to it.value }

    /** [returned] put back into [draft], after what is already there. */
    fun withReturned(draft: SavedDraft?, returned: OutboxItem, now: Long): SavedDraft {
        val text = listOf(draft?.text?.trim().orEmpty(), returned.text.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
        val back = returned.attachments.map { SavedFile(uri = "", name = it.name, mediaType = it.mediaType, ref = it) }
        return SavedDraft(text, draft?.files.orEmpty() + back, now)
    }
}

/** Where [ComposerStore] keeps its one JSON document. */
interface ComposerPersistence {
    suspend fun read(): String?
    suspend fun write(json: String)
}

/**
 * The composer's state, in memory and written through to disk on every change.
 *
 * Reads wait for the first load, so a draft asked for at cold start is the saved one
 * and not an empty placeholder.
 */
class ComposerStore(
    private val persistence: ComposerPersistence,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(ComposerState())
    val state: StateFlow<ComposerState> = _state.asStateFlow()

    private val loaded = CompletableDeferred<Unit>()
    private val lock = Mutex()

    init {
        scope.launch {
            val saved = runCatching { persistence.read() }.getOrNull()
                ?.let { runCatching { AppJson.decodeFromString(ComposerState.serializer(), it) }.getOrNull() }
            if (saved != null) {
                _state.value = saved.copy(drafts = OutboxRules.prune(saved.drafts, clock()))
            }
            loaded.complete(Unit)
        }
    }

    suspend fun draft(sessionId: String): SavedDraft? {
        loaded.await()
        return _state.value.drafts[sessionId]
    }

    /** Keep [sessionId]'s draft as it stands. An empty one is forgotten. */
    suspend fun saveDraft(sessionId: String, text: String, files: List<SavedFile>) = update { state ->
        val draft = SavedDraft(text, files, clock())
        val drafts = if (draft.isEmpty) state.drafts - sessionId else state.drafts + (sessionId to draft)
        state.copy(drafts = OutboxRules.prune(drafts, clock()))
    }

    suspend fun enqueue(
        sessionId: String,
        text: String,
        mode: String,
        model: String,
        effort: String?,
        attachments: List<AttachmentRef>,
    ): OutboxItem {
        val item = OutboxItem(UUID.randomUUID().toString(), sessionId, text, mode, model, effort, attachments, clock())
        update { it.copy(outbox = it.outbox + item) }
        return item
    }

    suspend fun remove(id: String) = update { state -> state.copy(outbox = state.outbox.filterNot { it.id == id }) }

    /** Take [item] off the outbox and add it to the end of its session's saved draft, in one write. */
    suspend fun returnToDraft(item: OutboxItem) = update { state ->
        val draft = OutboxRules.withReturned(state.drafts[item.sessionId], item, clock())
        state.copy(
            outbox = state.outbox.filterNot { it.id == item.id },
            drafts = state.drafts + (item.sessionId to draft),
        )
    }

    private suspend fun update(change: (ComposerState) -> ComposerState) {
        loaded.await()
        lock.withLock {
            val next = change(_state.value)
            if (next == _state.value) return
            _state.value = next
            runCatching { persistence.write(AppJson.encodeToString(ComposerState.serializer(), next)) }
        }
    }
}

/**
 * Sends what [ComposerStore] has queued once the bridge is reachable again, oldest
 * first. It runs in the app's scope, so a queue still drains when no screen is open
 * and the background service keeps the connection up.
 *
 * Where a queued message can end up:
 * - **Sent**: it leaves the outbox.
 * - **Still unreachable**: it stays, and so does everything after it. The order you
 *   wrote them in is kept.
 * - **Refused**: it goes back to its author. [claim] lets the open composer take it.
 *   Otherwise it is added to the session's saved draft. [onReturned] is told either way.
 */
class Outbox(
    private val store: ComposerStore,
    private val deliver: suspend (OutboxItem) -> Delivery,
    connection: StateFlow<ConnState>,
    scope: CoroutineScope,
    private val onReturned: suspend (OutboxItem, String) -> Unit = { _, _ -> },
) {
    /** Set by the composer that is on screen. True means it took the message back itself. */
    @Volatile
    var claim: ((OutboxItem) -> Boolean)? = null

    private val flushing = Mutex()

    val items: List<OutboxItem> get() = store.state.value.outbox

    init {
        scope.launch {
            combine(connection, store.state) { conn, state -> OutboxRules.canFlush(conn) && state.outbox.isNotEmpty() }
                .distinctUntilChanged()
                .collect { ready -> if (ready) flush() }
        }
    }

    /** Try everything queued now. Also the strip's Retry now. */
    suspend fun flush() {
        if (!flushing.tryLock()) return
        try {
            while (true) {
                val next = store.state.value.outbox.firstOrNull() ?: return
                when (val outcome = deliver(next)) {
                    Delivery.Sent -> store.remove(next.id)
                    is Delivery.Failed -> {
                        if (outcome.unreached) return
                        giveBack(next, outcome.why)
                    }
                }
            }
        } finally {
            flushing.unlock()
        }
    }

    /** Take a message off the queue and put it back in its draft: the strip's Edit, or a refusal. */
    suspend fun giveBack(item: OutboxItem, why: String? = null) {
        if (claim?.invoke(item) == true) store.remove(item.id) else store.returnToDraft(item)
        if (why != null) onReturned(item, why)
    }
}

