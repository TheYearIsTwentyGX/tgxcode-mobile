package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.Ask
import com.twentygx.tgxcode.data.model.BoardCard
import com.twentygx.tgxcode.data.model.CardRunner
import com.twentygx.tgxcode.data.model.Overview
import com.twentygx.tgxcode.data.model.SessionSummary
import com.twentygx.tgxcode.widget.WIDGET_MAX_ROWS
import com.twentygx.tgxcode.widget.WIDGET_STALE_MILLIS
import com.twentygx.tgxcode.widget.WidgetModel
import com.twentygx.tgxcode.widget.WidgetRow
import com.twentygx.tgxcode.widget.WidgetSnapshot
import com.twentygx.tgxcode.widget.needsCaption
import com.twentygx.tgxcode.widget.needsRefresh
import com.twentygx.tgxcode.widget.updatedLabel
import com.twentygx.tgxcode.widget.widgetModelOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class WidgetModelTest {

    private fun busy(activity: String? = null) = CardRunner(state = "busy", activity = activity)

    private fun session(id: String, title: String?, runner: CardRunner?, lastTs: String? = null) =
        SessionSummary(sessionId = id, title = title, runner = runner, lastTs = lastTs)

    private fun card(id: String, title: String?, runner: CardRunner?, ask: Ask? = null, lastTs: String? = null) =
        BoardCard(sessionId = id, title = title, runner = runner, ask = ask, lastTs = lastTs)

    @Test
    fun `nothing yet is an empty model`() {
        assertEquals(WidgetModel(), widgetModelOf(null, emptyList()))
    }

    @Test
    fun `needs you is the boards own waiting count`() {
        val board = Overview(waiting = 2)
        assertEquals(2, widgetModelOf(board, emptyList()).needs)
    }

    @Test
    fun `rows are working sessions with the activity in display wording`() {
        val model = widgetModelOf(
            null,
            listOf(
                session("a", "Fix login", busy("Bash")),
                session("b", "Idle one", CardRunner(state = "idle")),
                session("c", "Starting one", CardRunner(state = "starting")),
            ),
        )
        assertEquals(listOf("a", "c"), model.rows.map { it.sessionId }.sorted())
        assertEquals("Fix login", model.rows.first { it.sessionId == "a" }.title)
    }

    @Test
    fun `a working session with no activity says Working`() {
        val row = widgetModelOf(null, listOf(session("a", "T", busy(null)))).rows.single()
        assertEquals("Working", row.activity)
        assertEquals("Working", widgetModelOf(null, listOf(session("a", "T", busy("  ")))).rows.single().activity)
    }

    @Test
    fun `an untitled session gets the apps own placeholder`() {
        assertEquals("Untitled session", widgetModelOf(null, listOf(session("a", null, busy()))).rows.single().title)
    }

    @Test
    fun `newest activity first, capped at three, with the rest counted`() {
        val sessions = (1..5).map { session("s$it", "S$it", busy(), lastTs = "2026-01-0${it}T00:00:00Z") }
        val model = widgetModelOf(null, sessions)
        assertEquals(WIDGET_MAX_ROWS, model.rows.size)
        assertEquals(listOf("s5", "s4", "s3"), model.rows.map { it.sessionId })
        assertEquals(2, model.more)
    }

    @Test
    fun `a session waiting on an ask is counted, not listed`() {
        val ask = Ask(requestId = "r1", tool = "Bash")
        val board = Overview(waiting = 1, sessions = listOf(card("a", "Asking", busy(), ask)))
        val model = widgetModelOf(board, listOf(session("a", "Asking", busy()), session("b", "Working", busy())))
        assertEquals(1, model.needs)
        assertEquals(listOf("b"), model.rows.map { it.sessionId })
    }

    @Test
    fun `a session on the board and in the list is listed once, from the board`() {
        val board = Overview(sessions = listOf(card("a", "Board title", busy("Edit"))))
        val model = widgetModelOf(board, listOf(session("a", "List title", busy("Bash"))))
        assertEquals(1, model.rows.size)
        assertEquals("Board title", model.rows.single().title)
    }

    @Test
    fun `an idle card on the board is not a row`() {
        val board = Overview(sessions = listOf(card("a", "Idle", CardRunner(state = "idle"))))
        assertTrue(widgetModelOf(board, emptyList()).rows.isEmpty())
    }

    @Test
    fun `the caption agrees with the count`() {
        assertEquals("Nothing needs you", needsCaption(0))
        assertEquals("Needs you", needsCaption(1))
        assertEquals("Need you", needsCaption(3))
    }

    @Test
    fun `the updated line is an absolute time in the given zone`() {
        // 2026-03-05T14:32:00Z
        val at = 1_772_721_120_000L
        assertEquals("updated 2:32 PM", updatedLabel(at, ZoneId.of("UTC"), Locale.US).replace(' ', ' '))
        assertEquals("updated 9:32 AM", updatedLabel(at, ZoneId.of("America/New_York"), Locale.US).replace(' ', ' '))
    }

    @Test
    fun `a fresh process that never fed the widget needs a refresh`() {
        assertTrue(needsRefresh(vouchedAt = 0L, now = 1_000_000_000L))
    }

    @Test
    fun `a recent feed is fresh, an old one is not`() {
        val now = 1_000_000_000L
        assertFalse(needsRefresh(now - WIDGET_STALE_MILLIS, now))
        assertTrue(needsRefresh(now - WIDGET_STALE_MILLIS - 1, now))
    }

    @Test
    fun `a snapshot survives the round trip through disk`() {
        val snapshot = WidgetSnapshot(WidgetModel(2, listOf(WidgetRow("a", "T", "Running tests")), 1), at = 42L)
        val back = AppJson.decodeFromString(
            WidgetSnapshot.serializer(),
            AppJson.encodeToString(WidgetSnapshot.serializer(), snapshot),
        )
        assertEquals(snapshot, back)
    }
}
