package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.model.RunnerState
import com.twentygx.tgxcode.data.settings.NotifyMode
import com.twentygx.tgxcode.service.NotifyRules
import com.twentygx.tgxcode.service.TurnNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether to notify, how asks group, and what the header says. */
class NotifyRulesTest {

    // ------------------------------------------------------------ hold back

    @Test
    fun `an ask for the conversation on screen is held back`() {
        assertFalse(NotifyRules.shouldPostAsk(foreground = true, openSession = "a", sessionId = "a"))
    }

    @Test
    fun `an ask for another session is posted while the app is up`() {
        assertTrue(NotifyRules.shouldPostAsk(foreground = true, openSession = "a", sessionId = "b"))
        assertTrue(NotifyRules.shouldPostAsk(foreground = true, openSession = null, sessionId = "b"))
    }

    @Test
    fun `an open conversation does not hold anything back once the app is backgrounded`() {
        assertTrue(NotifyRules.shouldPostAsk(foreground = false, openSession = "a", sessionId = "a"))
    }

    // ------------------------------------------------------------ grouping

    @Test
    fun `one session's notifications share a group and two sessions do not`() {
        assertEquals(NotifyRules.groupKey("a"), NotifyRules.groupKey("a"))
        assertNotEquals(NotifyRules.groupKey("a"), NotifyRules.groupKey("b"))
    }

    @Test
    fun `a summary is only for two or more`() {
        assertFalse(NotifyRules.needsSummary(0))
        assertFalse(NotifyRules.needsSummary(1))
        assertTrue(NotifyRules.needsSummary(2))
    }

    @Test
    fun `the summary names the session, or says a session when it has no title`() {
        assertEquals("Fix the build", NotifyRules.summaryTitle("Fix the build"))
        assertEquals("A session", NotifyRules.summaryTitle(null))
        assertEquals("A session", NotifyRules.summaryTitle("  "))
        assertEquals("1 thing needs you", NotifyRules.summaryText(1))
        assertEquals("3 things need you", NotifyRules.summaryText(3))
    }

    // ------------------------------------------------------------ turns

    private fun notice(prev: RunnerState?, now: RunnerState, mode: NotifyMode, onScreen: Boolean = false) =
        NotifyRules.turnNotice(prev, now, mode, onScreen)

    @Test
    fun `a finished turn is told only when asked for`() {
        assertNull(notice(RunnerState.Busy, RunnerState.Idle, NotifyMode.AsksAndFailures))
        assertEquals(TurnNotice.Finished, notice(RunnerState.Busy, RunnerState.Idle, NotifyMode.AlsoFinished))
    }

    @Test
    fun `a failed turn is told in either mode`() {
        for (mode in NotifyMode.entries) {
            assertEquals(TurnNotice.Failed, notice(RunnerState.Busy, RunnerState.Error, mode))
        }
    }

    @Test
    fun `nothing for a session on screen`() {
        assertNull(notice(RunnerState.Busy, RunnerState.Idle, NotifyMode.AlsoFinished, onScreen = true))
        assertNull(notice(RunnerState.Busy, RunnerState.Error, NotifyMode.AlsoFinished, onScreen = true))
    }

    @Test
    fun `only a transition counts`() {
        // First sight of a session, or one that was already idle or errored.
        assertNull(notice(null, RunnerState.Idle, NotifyMode.AlsoFinished))
        assertNull(notice(null, RunnerState.Error, NotifyMode.AlsoFinished))
        assertNull(notice(RunnerState.Idle, RunnerState.Idle, NotifyMode.AlsoFinished))
        assertNull(notice(RunnerState.Error, RunnerState.Error, NotifyMode.AlsoFinished))
        // A process coming up is not a turn finishing.
        assertNull(notice(RunnerState.Starting, RunnerState.Idle, NotifyMode.AlsoFinished))
        assertNull(notice(RunnerState.Busy, RunnerState.Stopped, NotifyMode.AlsoFinished))
    }

    @Test
    fun `a turn's text is the error when there is one`() {
        assertEquals("Finished — waiting for you", NotifyRules.turnText(TurnNotice.Finished, null))
        assertEquals("rate limited", NotifyRules.turnText(TurnNotice.Failed, "rate limited"))
        assertEquals("The turn ended with an error", NotifyRules.turnText(TurnNotice.Failed, " "))
    }

    // ------------------------------------------------------------ setting

    @Test
    fun `the setting defaults to asks and failures and survives an unknown value`() {
        assertEquals(NotifyMode.AsksAndFailures, NotifyMode.Default)
        assertEquals(NotifyMode.AsksAndFailures, NotifyMode.from(null))
        assertEquals(NotifyMode.AsksAndFailures, NotifyMode.from("something-newer"))
        for (mode in NotifyMode.entries) assertEquals(mode, NotifyMode.from(mode.stored))
    }
}
