package com.twentygx.tgxcode.service

import android.content.Context
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.core.getOrNull
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.settings.SettingsStore
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Puts requested notifications (`type: "requested"` rows, docs/api.md §Requested
 * notifications) on their own channel.
 *
 * Two ways in, because `/api/events` does not replay:
 *
 * - **Live**: the `notification` event, the moment it is filed.
 * - **Catch-up**: `GET /api/notifications?type=requested` after every reconnect, and on
 *   the index tier while polling — so one sent while the phone had no signal still
 *   arrives, once it does.
 *
 * Both go through [post], which keeps a watermark (the newest `at` shown, persisted) and
 * the ids shown this process, so a row seen both ways is shown once. The watermark starts
 * at the first catch-up's "now", so installing the app never replays History.
 */
class RequestedNotifier(
    private val context: Context,
    private val repo: BridgeRepository,
    private val api: BridgeApi,
    private val settings: SettingsStore,
    /** The desktop's project colours, for each agent's avatar. */
    private val projectColors: () -> Map<String, String> = { emptyMap() },
) {
    private val lock = Mutex()
    private val posted = LinkedHashSet<String>()

    suspend fun run() = coroutineScope {
        launch {
            repo.events.collect { event ->
                if (event is StreamEvent.NotificationFiled && event.row.type == TYPE) post(listOf(event.row), live = true)
            }
        }
        launch { repo.resyncs.collect { catchUp() } }
        launch {
            repo.pollRounds.collect { round ->
                if (round % BridgeRepository.INDEX_EVERY == 0) catchUp()
            }
        }
    }

    private suspend fun catchUp() {
        val rows = api.notifications(scope = "all", limit = 50, type = TYPE).getOrNull()?.notifications ?: return
        post(rows, live = false)
    }

    private suspend fun post(rows: List<NotificationRow>, live: Boolean) = lock.withLock {
        val watermark = settings.requestedSeenAt.first()
        if (watermark == null) {
            // First run: everything already in History is old news. A live row is new by
            // definition, so it is shown, and sets the mark.
            val start = if (live) rows.maxOf { it.at } - 1 else rows.maxOfOrNull { it.at } ?: System.currentTimeMillis()
            settings.setRequestedSeenAt(maxOf(start, 1))
            if (!live) return@withLock
        }
        val show = selectRequested(rows, settings.requestedSeenAt.first() ?: 0, posted)
        for (row in show) {
            val session = row.sessionId?.let { id -> repo.sessions.value.firstOrNull { it.sessionId == id } }
            AskNotifications.showRequested(
                context,
                row,
                sessionTitle = row.sessionId?.let(repo::titleOf),
                cwd = session?.cwd,
                projectColors = projectColors(),
            )
            posted += row.id
            if (posted.size > MAX_REMEMBERED) posted.remove(posted.first())
        }
        show.maxOfOrNull { it.at }?.let { settings.setRequestedSeenAt(it) }
        if (show.isNotEmpty()) Tgx.d("requested notifications shown: ${show.size}${if (live) "" else " (catch-up)"}")
    }

    companion object {
        const val TYPE = "requested"
        /** A phone off the network all day should not come back to a wall of them. */
        const val MAX_CATCH_UP = 5
        private const val MAX_REMEMBERED = 200
    }
}

/**
 * Which of [rows] to show: requested rows newer than [watermark] and not already
 * [posted], oldest first so the newest ends on top, and at most [cap] — the newest ones.
 */
fun selectRequested(
    rows: List<NotificationRow>,
    watermark: Long,
    posted: Set<String>,
    cap: Int = RequestedNotifier.MAX_CATCH_UP,
): List<NotificationRow> =
    rows.asSequence()
        .filter { it.type == RequestedNotifier.TYPE && it.at > watermark && it.id !in posted }
        .distinctBy { it.id }
        .sortedBy { it.at }
        .toList()
        .takeLast(cap)
