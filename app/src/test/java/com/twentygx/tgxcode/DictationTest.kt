package com.twentygx.tgxcode

import com.twentygx.tgxcode.ui.common.DictationEvent
import com.twentygx.tgxcode.ui.common.DictationFailure
import com.twentygx.tgxcode.ui.common.DictationPhase
import com.twentygx.tgxcode.ui.common.DictationState
import com.twentygx.tgxcode.ui.common.ERROR_LANGUAGE_NOT_SUPPORTED
import com.twentygx.tgxcode.ui.common.ERROR_NETWORK
import com.twentygx.tgxcode.ui.common.ERROR_NO_MATCH
import com.twentygx.tgxcode.ui.common.ERROR_RECOGNIZER_BUSY
import com.twentygx.tgxcode.ui.common.Merged
import com.twentygx.tgxcode.ui.common.MicDenial
import com.twentygx.tgxcode.ui.common.RecognizerChoice
import com.twentygx.tgxcode.ui.common.chooseRecognizer
import com.twentygx.tgxcode.ui.common.classifyRecognizerError
import com.twentygx.tgxcode.ui.common.mergeAtCursor
import com.twentygx.tgxcode.ui.common.micDenial
import com.twentygx.tgxcode.ui.common.reduceDictation
import com.twentygx.tgxcode.ui.common.shouldFallBack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationTest {

    private fun run(vararg events: DictationEvent, from: DictationState = DictationState()): DictationState =
        events.fold(from) { state, event -> reduceDictation(state, event) }

    // ------------------------------------------------------------------ merge

    @Test
    fun `speech lands at the cursor with a space on each side where a word would be glued`() {
        assertEquals(Merged("fix the bug now", "fix the bug ".length), mergeAtCursor("fix the", "bug", "now"))
    }

    @Test
    fun `no doubled spaces when the neighbours are already whitespace`() {
        assertEquals(Merged("hello world", 11), mergeAtCursor("hello ", "world", ""))
        assertEquals(Merged("hello world", 11), mergeAtCursor("hello", "world", ""))
        assertEquals(Merged("a b c", 3), mergeAtCursor("a ", "b", " c"))
        assertEquals("line one\nsecond", mergeAtCursor("line one\n", "second", "").text)
    }

    @Test
    fun `dictating into an empty box adds no leading space`() {
        assertEquals(Merged("run the tests", 13), mergeAtCursor("", "run the tests", ""))
    }

    @Test
    fun `a closing mark after the cursor stays against the phrase`() {
        assertEquals(Merged("(see this)", 9), mergeAtCursor("(see", "this", ")"))
        assertEquals(Merged("done.", 4), mergeAtCursor("", "done", "."))
    }

    @Test
    fun `the caret follows the phrase and the space after it`() {
        val merged = mergeAtCursor("one ", "two", "three")
        assertEquals("one two three", merged.text)
        assertEquals("one two ".length, merged.caret)
    }

    @Test
    fun `a blank phrase changes nothing and keeps the caret where it was`() {
        assertEquals(Merged("ab cd", 2), mergeAtCursor("ab", "  ", " cd"))
        assertEquals(Merged("abcd", 2), mergeAtCursor("ab", "", "cd"))
    }

    // ------------------------------------------------------------------ the machine

    @Test
    fun `start opens the mic and claims the box around the cursor`() {
        val s = run(DictationEvent.Start("hello world", 5, 5))
        assertEquals(DictationPhase.Listening, s.phase)
        assertEquals("hello", s.before)
        assertEquals(" world", s.after)
        assertEquals("Listening…", s.status)
        assertNull(s.edit)
    }

    @Test
    fun `a selection is replaced by what is said`() {
        val s = run(DictationEvent.Start("keep drop keep", 5, 10), DictationEvent.Partial("new"))
        assertEquals("keep new keep", s.edit?.text)
    }

    @Test
    fun `no selection appends`() {
        val s = run(DictationEvent.Start("existing", null, null), DictationEvent.Final("more"))
        assertEquals(Merged("existing more", 13), s.edit)
    }

    @Test
    fun `an out of range selection is clamped rather than crashing`() {
        val s = run(DictationEvent.Start("abc", 9, 12), DictationEvent.Partial("d"))
        assertEquals("abc d", s.edit?.text)
    }

    @Test
    fun `each partial replaces the last instead of piling up`() {
        val s1 = run(DictationEvent.Start("note:", 5, 5), DictationEvent.Partial("fix"))
        assertEquals("note: fix", s1.edit?.text)
        val s2 = run(DictationEvent.Partial("fix the"), from = s1)
        assertEquals("note: fix the", s2.edit?.text)
        val s3 = run(DictationEvent.Partial("fix the bug"), from = s2)
        assertEquals("note: fix the bug", s3.edit?.text)
        assertEquals(DictationPhase.Listening, s3.phase)
    }

    @Test
    fun `final text ends the session and is inserted at the same spot`() {
        val s = run(
            DictationEvent.Start("a c", 2, 2),
            DictationEvent.Partial("b"),
            DictationEvent.Final("bee"),
        )
        assertEquals(DictationPhase.Idle, s.phase)
        // "a " + "bee" + " " + "c": the caret is past the space added before "c".
        assertEquals(Merged("a bee c", "a bee ".length), s.edit)
        assertNull(s.status)
    }

    @Test
    fun `an empty final keeps the last partial`() {
        val s = run(DictationEvent.Start("", 0, 0), DictationEvent.Partial("keep me"), DictationEvent.Final(""))
        assertEquals("keep me", s.edit?.text)
        assertEquals(DictationPhase.Idle, s.phase)
    }

    @Test
    fun `stop waits for the final result instead of ending at once`() {
        val stopped = run(DictationEvent.Start("", 0, 0), DictationEvent.Partial("so far"), DictationEvent.Stop)
        assertEquals(DictationPhase.Finishing, stopped.phase)
        assertTrue(stopped.active)
        assertEquals("Finishing…", stopped.status)
        // The result that was already on its way still lands.
        val done = run(DictationEvent.Final("so far indeed"), from = stopped)
        assertEquals("so far indeed", done.edit?.text)
        assertEquals(DictationPhase.Idle, done.phase)
    }

    @Test
    fun `stop is only meaningful while listening`() {
        assertEquals(DictationPhase.Idle, run(DictationEvent.Stop).phase)
        val finishing = run(DictationEvent.Start("", 0, 0), DictationEvent.Stop)
        assertEquals(DictationPhase.Finishing, run(DictationEvent.Stop, from = finishing).phase)
    }

    @Test
    fun `an error ends the session and keeps what was already heard`() {
        val s = run(
            DictationEvent.Start("", 0, 0),
            DictationEvent.Partial("half a sentence"),
            DictationEvent.Failed(DictationFailure.Network),
        )
        assertEquals(DictationPhase.Idle, s.phase)
        assertEquals("Speech recognition needs a connection on this phone.", s.status)
        // Nothing is re-emitted: the box already holds the partial.
        assertNull(s.edit)
    }

    @Test
    fun `silence says so only when nothing was heard`() {
        val none = run(DictationEvent.Start("", 0, 0), DictationEvent.Failed(DictationFailure.NoSpeech))
        assertEquals("Didn't catch that.", none.status)
        val some = run(
            DictationEvent.Start("", 0, 0),
            DictationEvent.Partial("hello"),
            DictationEvent.Failed(DictationFailure.NoSpeech),
        )
        assertNull(some.status)
    }

    @Test
    fun `the next start clears the last failure`() {
        val failed = run(DictationEvent.Start("", 0, 0), DictationEvent.Failed(DictationFailure.Busy))
        val again = run(DictationEvent.Start("x", 1, 1), from = failed)
        assertNull(again.notice)
        assertEquals(DictationPhase.Listening, again.phase)
    }

    @Test
    fun `cancel stops without a notice`() {
        val s = run(DictationEvent.Start("", 0, 0), DictationEvent.Partial("typed over"), DictationEvent.Cancel)
        assertEquals(DictationPhase.Idle, s.phase)
        assertNull(s.status)
        assertNull(s.edit)
    }

    @Test
    fun `callbacks that arrive after the session ended are ignored`() {
        val ended = run(DictationEvent.Start("a", 1, 1), DictationEvent.Cancel)
        for (late in listOf(
            DictationEvent.Partial("ghost"),
            DictationEvent.Final("ghost"),
            DictationEvent.Failed(DictationFailure.Other),
        )) {
            val s = run(late, from = ended)
            assertNull("$late must not edit the box", s.edit)
            assertEquals(DictationPhase.Idle, s.phase)
            assertNull(s.status)
        }
    }

    @Test
    fun `a second start while listening does not move the anchor`() {
        val s = run(
            DictationEvent.Start("one", 3, 3),
            DictationEvent.Partial("two"),
            DictationEvent.Start("one two", 7, 7),
        )
        assertEquals("one", s.before)
        assertNull(s.edit)
    }

    // ------------------------------------------------------------------ engine and errors

    @Test
    fun `on device is preferred only where it exists and the phone can create it`() {
        assertEquals(RecognizerChoice.OnDevice, chooseRecognizer(33, onDeviceAvailable = true, standardAvailable = true))
        // API 30 has no on-device recognizer, whatever else is true.
        assertEquals(RecognizerChoice.Standard, chooseRecognizer(30, onDeviceAvailable = true, standardAvailable = true))
        assertEquals(RecognizerChoice.Standard, chooseRecognizer(34, onDeviceAvailable = false, standardAvailable = true))
        assertEquals(RecognizerChoice.OnDevice, chooseRecognizer(34, onDeviceAvailable = true, standardAvailable = false))
    }

    @Test
    fun `no recognizer at all hides the button`() {
        assertEquals(RecognizerChoice.None, chooseRecognizer(34, onDeviceAvailable = false, standardAvailable = false))
    }

    @Test
    fun `a missing on device language falls back to the system recognizer once`() {
        assertTrue(shouldFallBack(RecognizerChoice.OnDevice, ERROR_LANGUAGE_NOT_SUPPORTED, standardAvailable = true))
        assertFalse(shouldFallBack(RecognizerChoice.OnDevice, ERROR_LANGUAGE_NOT_SUPPORTED, standardAvailable = false))
        assertFalse(shouldFallBack(RecognizerChoice.Standard, ERROR_LANGUAGE_NOT_SUPPORTED, standardAvailable = true))
        assertFalse(shouldFallBack(RecognizerChoice.OnDevice, ERROR_NETWORK, standardAvailable = true))
    }

    @Test
    fun `recognizer error codes become the failure that is told`() {
        assertEquals(DictationFailure.NoSpeech, classifyRecognizerError(ERROR_NO_MATCH))
        assertEquals(DictationFailure.NoSpeech, classifyRecognizerError(6))
        assertEquals(DictationFailure.Busy, classifyRecognizerError(ERROR_RECOGNIZER_BUSY))
        assertEquals(DictationFailure.Network, classifyRecognizerError(ERROR_NETWORK))
        assertEquals(DictationFailure.Network, classifyRecognizerError(1))
        assertEquals(DictationFailure.Language, classifyRecognizerError(ERROR_LANGUAGE_NOT_SUPPORTED))
        assertEquals(DictationFailure.Permission, classifyRecognizerError(9))
        assertEquals(DictationFailure.Other, classifyRecognizerError(3))
        assertEquals(DictationFailure.Other, classifyRecognizerError(999))
    }

    // ------------------------------------------------------------------ permission

    @Test
    fun `a first refusal can be asked again and a permanent one goes to settings`() {
        assertEquals(MicDenial.AskAgain, micDenial(shouldShowRationale = true))
        assertEquals(MicDenial.OpenSettings, micDenial(shouldShowRationale = false))
    }
}
