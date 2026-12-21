package com.twentygx.tgxcode.ui.conversation

import com.twentygx.tgxcode.data.model.AssistantEvent
import com.twentygx.tgxcode.data.model.TranscriptEvent
import com.twentygx.tgxcode.data.model.UserEvent

// Small pure rules behind the transcript's polish: long prompts folding, quoting into
// the composer, TalkBack announcements and the streaming haptic tick. Kept apart from
// the composables so each decision can be tested without a screen.

// ----------------------------------------------------------------- long prompts

/** A prompt taller than this many lines folds. */
const val PROMPT_FOLD_LINES = 12

/** …or longer than this many characters, for the one long line that wraps for ever. */
const val PROMPT_FOLD_CHARS = 700

/** Whether a user turn is long enough to show clipped, behind a "Show more". */
fun shouldFoldPrompt(
    text: String,
    maxLines: Int = PROMPT_FOLD_LINES,
    maxChars: Int = PROMPT_FOLD_CHARS,
): Boolean = text.length > maxChars || text.trimEnd().lines().size > maxLines

// ----------------------------------------------------------------- quote in reply

/**
 * [draft] with [message] appended as a Markdown blockquote and a blank line after it, so
 * the reply is typed under the quote. Existing draft text stays where it is, separated
 * from the quote by a blank line.
 */
fun quoteIntoDraft(draft: String, message: String): String {
    val body = message.trim('\n', '\r').trimEnd()
    if (body.isBlank()) return draft
    val quote = body.lines().joinToString("\n") { line ->
        // A bare ">" for an empty line keeps the quote one block and leaves no trailing space.
        if (line.isBlank()) ">" else "> ${line.trimEnd()}"
    }
    val head = draft.trimEnd()
    return (if (head.isEmpty()) "" else "$head\n\n") + quote + "\n\n"
}

// ----------------------------------------------------------------- announcements

/**
 * What TalkBack needs to hear about: whether the runner is working, and which ask (if
 * any) is waiting. [askKey] is the request id, so a second ask right after the first is
 * still news.
 */
data class StatusSnapshot(val working: Boolean, val askKey: String?)

/**
 * The line to announce for a change from [before] to [now], or null.
 *
 * Only transitions: a null [before] is the first look at a session, which announces
 * nothing however busy it is, and an ask that was already up when you arrived is not new.
 * An ask outranks "finished" if both happened between two looks.
 */
fun statusAnnouncement(before: StatusSnapshot?, now: StatusSnapshot): String? {
    if (before == null) return null
    if (now.askKey != null && now.askKey != before.askKey) return "Claude needs your approval"
    if (before.working && !now.working) return "Claude finished"
    return null
}

// ----------------------------------------------------------------- haptic tick

/** The newest thing in a transcript, enough to tell whether more has arrived. */
data class TranscriptMark(val lastId: String?, val lastTextLength: Int)

fun transcriptMark(events: List<TranscriptEvent>): TranscriptMark {
    val last = events.lastOrNull()
    val length = when (last) {
        is AssistantEvent -> last.text?.length ?: 0
        is UserEvent -> last.text?.length ?: 0
        else -> 0
    }
    return TranscriptMark(last?.id, length)
}

/**
 * Whether [now] is newer than [before]. A null [before], or one of an empty transcript,
 * is the session still opening: whatever turns up is history, not Claude writing.
 * Earlier turns loaded above leave the newest event alone, so they never tick.
 */
fun transcriptAdvanced(before: TranscriptMark?, now: TranscriptMark): Boolean {
    if (before == null || before.lastId == null) return false
    if (now.lastId != before.lastId) return true
    return now.lastTextLength > before.lastTextLength
}

/** At most one tick per [minIntervalMs]; the caller supplies the clock. */
class TickLimiter(private val minIntervalMs: Long = TICK_INTERVAL_MS) {
    private var lastAt: Long? = null

    /** True, and starts a new interval, when a tick is allowed at [nowMs]. */
    fun tryTick(nowMs: Long): Boolean {
        val last = lastAt
        if (last != null && nowMs - last < minIntervalMs) return false
        lastAt = nowMs
        return true
    }

    companion object {
        const val TICK_INTERVAL_MS = 320L
    }
}
