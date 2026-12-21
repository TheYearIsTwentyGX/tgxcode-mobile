package com.twentygx.tgxcode.data.repo

import com.twentygx.tgxcode.core.Tgx
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Seeds [BridgeRepository]'s sessions and board from disk on start, and keeps the disk
 * copy current while the bridge talks.
 *
 * Everything hangs off [origins], one block per paired bridge, so that a block can
 * only ever read or write *its* bridge's snapshot: when the origin changes the old
 * block is cancelled — taking any throttled write with it — before the new one runs.
 *
 * @param origins the **stored** origin, straight from the settings DataStore — not a
 *   `stateIn` copy with a placeholder `null` in front, which would read as "Forget this
 *   bridge" on every cold start and delete the very snapshot about to be painted.
 */
class SnapshotKeeper(
    private val repository: BridgeRepository,
    private val persistence: SnapshotPersistence,
    private val origins: Flow<String?>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val throttleMillis: Long = SAVE_THROTTLE_MILLIS,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        /**
         * At most one write per ten seconds. The board moves on every tool call while a
         * session is busy, and a snapshot only has to be close enough to paint from —
         * the bridge replaces it within a second or two of the next start anyway.
         */
        const val SAVE_THROTTLE_MILLIS = 10_000L
    }

    fun start(): Job = scope.launch {
        var previous: String? = null
        origins.distinctUntilChanged().collectLatest { origin ->
            val had = previous
            previous = origin
            if (origin == null) {
                // Forgotten (or never paired): nothing of the last bridge stays, on
                // screen or on disk.
                repository.dropData()
                withContext(io) { runCatching { persistence.delete() } }
                return@collectLatest
            }
            // Paired somewhere else: what is in memory is the old bridge's.
            if (had != null) repository.dropData()

            val cached = withContext(io) { SnapshotRules.decode(persistence.read(), origin) }
            if (cached != null && repository.seed(cached)) {
                Tgx.d("painted ${cached.sessions.size} cached sessions from ${cached.savedAt}")
            }

            repository.freshData
                .filterNotNull()
                .distinctUntilChanged()
                // Write the first change now, then at most one per throttle: the latest
                // of whatever arrived in between.
                .conflate()
                .collect { (sessions, board) ->
                    val text = SnapshotRules.encode(SessionSnapshot(origin, clock(), sessions, board))
                    withContext(io) {
                        runCatching { persistence.write(text) }
                            .onFailure { Tgx.w("snapshot not saved: ${it.message}") }
                    }
                    delay(throttleMillis)
                }
        }
    }
}
