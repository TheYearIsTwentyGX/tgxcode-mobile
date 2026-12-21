package com.twentygx.tgxcode.widget

import com.twentygx.tgxcode.core.parseIso
import com.twentygx.tgxcode.core.toolDisplayText
import com.twentygx.tgxcode.data.model.Overview
import com.twentygx.tgxcode.data.model.SessionSummary
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** How many working sessions the widget has room to list. */
const val WIDGET_MAX_ROWS = 3

/**
 * How long the last push counts as fresh. The feeder re-stamps every
 * [WIDGET_HEARTBEAT_MILLIS] while the connection is up, so a stamp older than this means
 * nothing in this process is watching the bridge any more.
 */
const val WIDGET_STALE_MILLIS = 5 * 60_000L
const val WIDGET_HEARTBEAT_MILLIS = 2 * 60_000L

/** At most one push this often; the widget is a glance, not a live view. */
const val WIDGET_THROTTLE_MILLIS = 15_000L

/** One working session on the widget. */
@Serializable
data class WidgetRow(
    val sessionId: String,
    val title: String,
    /** What it is doing right now, already in display wording. */
    val activity: String,
)

/**
 * Everything the widget draws that comes from the bridge. Persisted as JSON between
 * pushes, so it stays small and holds no timestamps: equal models are not re-pushed.
 */
@Serializable
data class WidgetModel(
    /** Asks waiting on you — the headline. */
    val needs: Int = 0,
    /** Working sessions, newest activity first, at most [WIDGET_MAX_ROWS]. */
    val rows: List<WidgetRow> = emptyList(),
    /** Working sessions beyond [rows], for a "+N more" line. */
    val more: Int = 0,
)

/** What is stored: the model and when the app last vouched for it. */
@Serializable
data class WidgetSnapshot(val model: WidgetModel, val at: Long)

private data class Candidate(
    val sessionId: String,
    val title: String,
    val activity: String?,
    val lastTs: Long,
)

private fun working(state: String?) = state == "busy" || state == "starting"

/**
 * The board and the session list in, the widget out.
 *
 * "Needs you" is the board's own [Overview.waiting] — the number on the Sessions tab, so
 * the two never disagree. Rows are the sessions with a turn running that are *not*
 * waiting on an ask (those are already in that count). The board's cards and the
 * session list overlap and each knows things the other does not, so both are read and
 * a session seen twice is taken from the board.
 */
fun widgetModelOf(board: Overview?, sessions: List<SessionSummary>): WidgetModel {
    val asking = board?.sessions.orEmpty().filter { it.ask != null }.map { it.sessionId }.toSet()
    val seen = LinkedHashMap<String, Candidate>()

    for (card in board?.sessions.orEmpty()) {
        if (card.sessionId in asking || !working(card.runner?.state)) continue
        seen[card.sessionId] = Candidate(
            card.sessionId, card.displayTitle, card.runner?.activity, millisOf(card.lastTs),
        )
    }
    for (s in sessions) {
        if (s.sessionId in asking || s.sessionId in seen || !working(s.runner?.state)) continue
        seen[s.sessionId] = Candidate(s.sessionId, s.displayTitle, s.runner?.activity, millisOf(s.lastTs))
    }

    val ordered = seen.values.sortedByDescending { it.lastTs }
    return WidgetModel(
        needs = board?.waiting ?: 0,
        rows = ordered.take(WIDGET_MAX_ROWS).map {
            WidgetRow(
                sessionId = it.sessionId,
                title = it.title,
                activity = it.activity?.takeIf { a -> a.isNotBlank() }?.let(::toolDisplayText)
                    ?.takeIf { a -> a.isNotBlank() } ?: "Working",
            )
        },
        more = (ordered.size - WIDGET_MAX_ROWS).coerceAtLeast(0),
    )
}

private fun millisOf(ts: String?): Long = parseIso(ts)?.toEpochMilli() ?: 0L

/** "1 needs you", "3 need you" — the line under the big number. */
fun needsCaption(needs: Int): String = when (needs) {
    0 -> "Nothing needs you"
    1 -> "Needs you"
    else -> "Need you"
}

/**
 * "updated 14:32" in the phone's own style. An absolute time rather than "3m ago":
 * the widget is not redrawn on a clock, so a relative age would be wrong the moment it
 * was drawn and stay wrong while the app is closed.
 */
fun updatedLabel(
    at: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String =
    "updated " + DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)
        .format(Instant.ofEpochMilli(at))

/**
 * Whether nothing has vouched for the widget lately. [vouchedAt] is when *this
 * process* last fed it: zero in a process that was only started to redraw the widget,
 * so a cold redraw always says to open the app.
 */
fun needsRefresh(vouchedAt: Long, now: Long): Boolean = now - vouchedAt > WIDGET_STALE_MILLIS
