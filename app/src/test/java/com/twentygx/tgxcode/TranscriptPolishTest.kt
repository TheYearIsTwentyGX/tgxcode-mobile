package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.model.AssistantEvent
import com.twentygx.tgxcode.ui.conversation.StatusSnapshot
import com.twentygx.tgxcode.ui.conversation.TickLimiter
import com.twentygx.tgxcode.ui.conversation.TranscriptMark
import com.twentygx.tgxcode.ui.conversation.quoteIntoDraft
import com.twentygx.tgxcode.ui.conversation.shouldFoldPrompt
import com.twentygx.tgxcode.ui.conversation.statusAnnouncement
import com.twentygx.tgxcode.ui.conversation.transcriptAdvanced
import com.twentygx.tgxcode.ui.conversation.transcriptMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptPolishTest {

    // ------------------------------------------------------------ folding

    @Test
    fun `a short prompt does not fold`() {
        assertFalse(shouldFoldPrompt("fix the build"))
        assertFalse(shouldFoldPrompt((1..12).joinToString("\n") { "line $it" }))
    }

    @Test
    fun `a prompt over twelve lines folds`() {
        assertTrue(shouldFoldPrompt((1..13).joinToString("\n") { "line $it" }))
    }

    @Test
    fun `trailing blank lines do not count`() {
        assertFalse(shouldFoldPrompt((1..12).joinToString("\n") { "l$it" } + "\n\n\n"))
    }

    @Test
    fun `one very long line folds on characters`() {
        assertTrue(shouldFoldPrompt("x".repeat(701)))
        assertFalse(shouldFoldPrompt("x".repeat(700)))
    }

    // ------------------------------------------------------------ quote

    @Test
    fun `quoting into an empty draft`() {
        assertEquals("> hello\n\n", quoteIntoDraft("", "hello"))
    }

    @Test
    fun `every line of a multi-line message is quoted, blank ones too`() {
        assertEquals("> one\n> two\n>\n> three\n\n", quoteIntoDraft("", "one\ntwo\n\nthree\n"))
    }

    @Test
    fun `an existing draft stays and the quote follows a blank line`() {
        assertEquals("my note\n\n> hello\n\n", quoteIntoDraft("my note", "hello"))
        assertEquals("my note\n\n> hello\n\n", quoteIntoDraft("my note\n\n", "hello"))
    }

    @Test
    fun `quoting twice stacks two quotes`() {
        val once = quoteIntoDraft("", "a")
        assertEquals("> a\n\n> b\n\n", quoteIntoDraft(once, "b"))
    }

    @Test
    fun `a blank message leaves the draft alone`() {
        assertEquals("keep", quoteIntoDraft("keep", "  \n"))
    }

    @Test
    fun `markdown inside the message is preserved behind the marker`() {
        assertEquals("> ```kt\n> val x = 1\n> ```\n\n", quoteIntoDraft("", "```kt\nval x = 1\n```"))
    }

    // ------------------------------------------------------------ announcements

    private val idle = StatusSnapshot(working = false, askKey = null)
    private val busy = StatusSnapshot(working = true, askKey = null)

    @Test
    fun `nothing is announced on first load`() {
        assertNull(statusAnnouncement(null, idle))
        assertNull(statusAnnouncement(null, busy))
        assertNull(statusAnnouncement(null, StatusSnapshot(false, "r1")))
    }

    @Test
    fun `working to idle announces finished`() {
        assertEquals("Claude finished", statusAnnouncement(busy, idle))
    }

    @Test
    fun `idle to working and steady states are silent`() {
        assertNull(statusAnnouncement(idle, busy))
        assertNull(statusAnnouncement(busy, busy))
        assertNull(statusAnnouncement(idle, idle))
    }

    @Test
    fun `a new ask announces approval, an old one does not`() {
        val asked = StatusSnapshot(true, "r1")
        assertEquals("Claude needs your approval", statusAnnouncement(busy, asked))
        assertNull(statusAnnouncement(asked, asked))
        assertEquals("Claude needs your approval", statusAnnouncement(asked, StatusSnapshot(true, "r2")))
        // Answering it is not an announcement.
        assertNull(statusAnnouncement(asked, busy))
    }

    @Test
    fun `an ask outranks finishing`() {
        assertEquals("Claude needs your approval", statusAnnouncement(busy, StatusSnapshot(false, "r1")))
    }

    // ------------------------------------------------------------ haptics

    private fun mark(id: String?, len: Int = 0) = TranscriptMark(id, len)

    @Test
    fun `the first look and an empty transcript never tick`() {
        assertFalse(transcriptAdvanced(null, mark("a", 5)))
        assertFalse(transcriptAdvanced(mark(null), mark("a", 5)))
    }

    @Test
    fun `a new last event or more text ticks`() {
        assertTrue(transcriptAdvanced(mark("a", 5), mark("b", 0)))
        assertTrue(transcriptAdvanced(mark("a", 5), mark("a", 9)))
    }

    @Test
    fun `an unchanged tail does not tick, as when earlier turns load above`() {
        assertFalse(transcriptAdvanced(mark("a", 5), mark("a", 5)))
    }

    @Test
    fun `the mark follows the last assistant text`() {
        val events = listOf(AssistantEvent(id = "x", text = "hello"))
        assertEquals(TranscriptMark("x", 5), transcriptMark(events))
        assertEquals(TranscriptMark(null, 0), transcriptMark(emptyList()))
    }

    @Test
    fun `at most one tick per 320 ms`() {
        val limiter = TickLimiter()
        assertTrue(limiter.tryTick(1_000))
        assertFalse(limiter.tryTick(1_100))
        assertFalse(limiter.tryTick(1_319))
        assertTrue(limiter.tryTick(1_320))
        // A refused tick does not push the window out.
        assertFalse(limiter.tryTick(1_400))
        assertTrue(limiter.tryTick(1_640))
    }
}
