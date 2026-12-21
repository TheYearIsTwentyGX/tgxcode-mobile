package com.twentygx.tgxcode.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.ConnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the home-screen widget in step with [BridgeRepository], from inside the app's
 * own process: no WorkManager, no alarm. When the process is gone nothing feeds the
 * widget and it keeps the last [WidgetSnapshot] it was given, plus a note to open the
 * app. While the foreground service holds the process, the widget stays fresh.
 */
class WidgetFeeder(
    context: Context,
    private val repository: BridgeRepository,
    private val scope: CoroutineScope,
) {
    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun start() {
        // The board is null until the first load; pushing that would overwrite the last
        // real state with an empty one.
        scope.launch {
            // Nor a cached board: the widget keeps its own last state already, and the
            // cache has its asks taken out, so it would claim "nothing waiting".
            combine(repository.board, repository.sessions, repository.cachedAt) { board, sessions, cachedAt ->
                board?.takeIf { cachedAt == null }?.let { widgetModelOf(it, sessions) }
            }
                .distinctUntilChanged()
                // Throttle: render the first change now, then at most every 15 s, the
                // latest of whatever arrived in between.
                .conflate()
                .collect { model ->
                    if (model != null) {
                        push(model)
                        delay(WIDGET_THROTTLE_MILLIS)
                    }
                }
        }
        // Re-vouches for an unchanged state while the stream is up, so a quiet board does
        // not read as a dead app.
        scope.launch {
            while (true) {
                delay(WIDGET_HEARTBEAT_MILLIS)
                val live = repository.connection.value.let { it == ConnState.Live || it == ConnState.Polling }
                val stored = snapshot()
                if (live && stored != null) push(stored.model)
                else if (stored != null) render()
            }
        }
    }

    private suspend fun push(model: WidgetModel) {
        val now = System.currentTimeMillis()
        vouchedAt = now
        prefs.edit().putString(KEY, AppJson.encodeToString(WidgetSnapshot.serializer(), WidgetSnapshot(model, now))).apply()
        render()
    }

    private suspend fun render() {
        runCatching { TgxWidget().updateAll(context) }.onFailure { Tgx.d("widget update failed: ${it.message}") }
    }

    companion object {
        private const val PREFS = "widget"
        private const val KEY = "snapshot"

        /** When this process last fed the widget; 0 in a process that has not. */
        @Volatile
        var vouchedAt: Long = 0L
            private set

        fun snapshot(context: Context): WidgetSnapshot? =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, null)
                ?.let { runCatching { AppJson.decodeFromString(WidgetSnapshot.serializer(), it) }.getOrNull() }
    }

    private fun snapshot(): WidgetSnapshot? = snapshot(context)
}
