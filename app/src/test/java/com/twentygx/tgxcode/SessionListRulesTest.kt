package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.model.SessionSummary
import com.twentygx.tgxcode.ui.sessions.SwipeAction
import com.twentygx.tgxcode.ui.sessions.SwipeSide
import com.twentygx.tgxcode.ui.sessions.archivedMessage
import com.twentygx.tgxcode.ui.sessions.emptySessionsWording
import com.twentygx.tgxcode.ui.sessions.label
import com.twentygx.tgxcode.ui.sessions.swipeActionFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionListRulesTest {
    private fun session(pinned: Boolean = false, archived: Boolean = false) =
        SessionSummary(sessionId = "s1", pinned = pinned, archived = archived)

    @Test fun `filter names the query`() {
        val w = emptySessionsWording("  deploy ", showArchived = false, bridgeHeard = true)
        assertEquals("No sessions matching 'deploy'", w.headline)
    }

    @Test fun `filter in the archived view says archived`() {
        val w = emptySessionsWording("deploy", showArchived = true, bridgeHeard = true)
        assertEquals("No archived sessions matching 'deploy'", w.headline)
    }

    @Test fun `a long query is cut so it cannot become the headline`() {
        val w = emptySessionsWording("x".repeat(200), showArchived = false, bridgeHeard = true)
        assertTrue(w.headline.length < 80)
        assertTrue(w.headline.contains("…'"))
    }

    @Test fun `a blank filter is not a search`() {
        assertEquals("Nothing archived", emptySessionsWording("   ", true, true).headline)
        assertEquals("No sessions yet", emptySessionsWording("", false, true).headline)
        assertEquals("Waiting for the bridge…", emptySessionsWording("", false, false).headline)
    }

    @Test fun `hidden count only shows with no filter`() {
        assertEquals(
            "2 archived or idle sessions.",
            emptySessionsWording("", false, true, hiddenByBoard = 2).detail,
        )
        assertEquals(
            "1 archived or idle session.",
            emptySessionsWording("", false, true, hiddenByBoard = 1).detail,
        )
        assertNull(emptySessionsWording("", false, true, hiddenByBoard = 0).detail)
        assertTrue(emptySessionsWording("q", false, true, hiddenByBoard = 2).detail!!.contains("Clear"))
    }

    @Test fun `start to end toggles the pin`() {
        assertEquals(SwipeAction.Pin, swipeActionFor(session(), SwipeSide.StartToEnd))
        assertEquals(SwipeAction.Unpin, swipeActionFor(session(pinned = true), SwipeSide.StartToEnd))
    }

    @Test fun `end to start toggles the archive`() {
        assertEquals(SwipeAction.Archive, swipeActionFor(session(), SwipeSide.EndToStart))
        assertEquals(
            SwipeAction.Unarchive,
            swipeActionFor(session(archived = true), SwipeSide.EndToStart),
        )
    }

    @Test fun `labels and the archive message`() {
        assertEquals("Unpin", SwipeAction.Unpin.label)
        assertEquals("Archived “Fix login”", archivedMessage("Fix login"))
    }
}
