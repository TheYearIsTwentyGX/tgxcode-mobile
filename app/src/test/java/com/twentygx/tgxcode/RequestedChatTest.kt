package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.model.Ask
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.data.model.RunnerStatus
import com.twentygx.tgxcode.data.model.SessionSummary
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.model.SudoAsk
import com.twentygx.tgxcode.data.repo.Conversation
import com.twentygx.tgxcode.data.repo.applyLiveEvent
import com.twentygx.tgxcode.service.RequestedChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared "TGXCode" chat: who a message is from, what it says, and where a reply goes. */
class RequestedChatTest {

    private fun row(id: String, at: Long, title: String? = "t", summary: String? = "m", type: String = "requested") =
        NotificationRow(id = id, at = at, type = type, sessionId = "s1", title = title, summary = summary)

    @Test
    fun `one shortcut for every agent, so Priority is set once`() {
        assertEquals("requested", RequestedChat.SHORTCUT_ID)
    }

    @Test
    fun `a sender key is stable per session and reads back to it`() {
        assertEquals(RequestedChat.personKeyFor("abc"), RequestedChat.personKeyFor("abc"))
        assertNotEquals(RequestedChat.personKeyFor("abc"), RequestedChat.personKeyFor("abd"))
        assertEquals("abc", RequestedChat.sessionIdOf(RequestedChat.personKeyFor("abc")))
        assertNull(RequestedChat.sessionIdOf(null))
        assertNull(RequestedChat.sessionIdOf("someone-else"))
    }

    @Test
    fun `the agent is named by its session's title, else a short id`() {
        assertEquals("Fix the build", RequestedChat.agentName("  Fix   the build ", "0123456789"))
        assertEquals("Session 012345", RequestedChat.agentName(" ", "0123456789"))
        assertEquals("Session 012345", RequestedChat.agentName(null, "0123456789"))
        val long = RequestedChat.agentName("x".repeat(80), "s")
        assertEquals(40, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun `a message keeps the agent's headline and what it said`() {
        assertEquals("Run done — Loss 0.12", RequestedChat.agentMessageText(row("a", 1, "Run done", "Loss 0.12")))
        assertEquals("Run done", RequestedChat.agentMessageText(row("a", 1, "Run done", " ")))
        assertEquals("Loss 0.12", RequestedChat.agentMessageText(row("a", 1, null, "Loss 0.12")))
        assertEquals("Requested notification", RequestedChat.agentMessageText(row("a", 1, null, null)))
        assertEquals(200, RequestedChat.agentMessageText(row("a", 1, "T", "m".repeat(300))).length)
    }

    @Test
    fun `the reply action names the agent it goes to`() {
        assertEquals("Reply to Fix the build", RequestedChat.replyLabel("Fix the build"))
        assertTrue(RequestedChat.replyLabel("y".repeat(60)).length <= "Reply to ".length + 24)
    }

    @Test
    fun `a reply's mode is the first one known, and never a guess`() {
        assertEquals("plan", RequestedChat.replyMode(null, "plan", "auto"))
        assertEquals("acceptEdits", RequestedChat.replyMode("", "acceptEdits"))
        assertNull(RequestedChat.replyMode(null, " ", null))
    }

    @Test
    fun `an avatar wears its project's colour, else a stable one of its own`() {
        val colors = mapOf("/home/u/proj" to "#ff0000")
        val inWorktree = RequestedChat.avatarFor("s1", "fix it", "/home/u/proj/.claude/worktrees/w", colors)
        assertEquals("F", inWorktree.initial)
        assertEquals(0xFFFF0000.toInt(), inWorktree.argb)
        val a = RequestedChat.avatarFor("s2", "Build", "/elsewhere", colors)
        assertEquals(a, RequestedChat.avatarFor("s2", "Build", "/elsewhere", colors))
        assertEquals("?", RequestedChat.avatarFor("s3", "—", null, emptyMap()).initial)
        assertEquals(0xFF000000.toInt(), RequestedChat.Avatar("A", 0xFFFFFF00.toInt()).inkArgb)
        assertEquals(0xFFFFFFFF.toInt(), RequestedChat.Avatar("A", 0xFF202040.toInt()).inkArgb)
    }

    @Test
    fun `the bubble's feed is requested rows once each, newest last`() {
        val merged = RequestedChat.mergeFeed(
            listOf(row("b", 20), row("a", 10)),
            listOf(row("c", 30), row("b", 20), row("x", 25, type = "finished")),
        )
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
        val many = RequestedChat.mergeFeed(emptyList(), (1..80).map { row("r$it", it.toLong()) })
        assertEquals(RequestedChat.MAX_FEED, many.size)
        assertEquals("r80", many.last().id)
    }

    // ------------------------------------------------- one session's live events

    private val open = Conversation(sessionId = "s1", summary = SessionSummary(sessionId = "s1"))

    @Test
    fun `an ask for this session goes up, and its resolution takes it down`() {
        val ask = Ask(requestId = "r1", sessionId = "s1", tool = "Bash")
        val up = open.applyLiveEvent(StreamEvent.PermissionRequested(ask))
        assertEquals("r1", up.ask?.requestId)
        val down = up.applyLiveEvent(StreamEvent.PermissionResolved(sessionId = "s1", requestId = "r1", outcome = "allow"))
        assertNull(down.ask)
        assertEquals("allow", down.lastOutcome)
    }

    @Test
    fun `a late resolution of an older ask leaves the newer card up`() {
        val up = open.applyLiveEvent(StreamEvent.PermissionRequested(Ask(requestId = "r2", sessionId = "s1")))
        assertSame(up, up.applyLiveEvent(StreamEvent.PermissionResolved(sessionId = "s1", requestId = "r1")))
    }

    @Test
    fun `another session's events change nothing here`() {
        assertSame(open, open.applyLiveEvent(StreamEvent.PermissionRequested(Ask(requestId = "r", sessionId = "s2"))))
        assertSame(open, open.applyLiveEvent(StreamEvent.SudoAsked(SudoAsk(id = "q", sessionId = "s2"))))
        assertSame(open, open.applyLiveEvent(StreamEvent.RunnerStatusChanged(RunnerStatus(sessionId = "s2", state = "busy"))))
    }

    @Test
    fun `a runner status brings the state and an ask raised before we looked`() {
        val ask = Ask(requestId = "r9")
        val next = open.applyLiveEvent(
            StreamEvent.RunnerStatusChanged(RunnerStatus(sessionId = "s1", state = "busy", pendingPermission = ask)),
        )
        assertEquals("busy", next.runner?.state)
        assertEquals("s1", next.ask?.sessionId)
    }

    @Test
    fun `a sudo ask is resolved by its own id only`() {
        val up = open.applyLiveEvent(StreamEvent.SudoAsked(SudoAsk(id = "q2", sessionId = "s1")))
        assertSame(up, up.applyLiveEvent(StreamEvent.SudoResolved(id = "q1", sessionId = "s1", outcome = "denied")))
        assertNull(up.applyLiveEvent(StreamEvent.SudoResolved(id = "q2", sessionId = "s1", outcome = "denied")).sudoAsk)
    }
}
