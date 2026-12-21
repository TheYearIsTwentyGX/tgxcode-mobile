package com.twentygx.tgxcode.service

import com.twentygx.tgxcode.data.model.RunnerState
import com.twentygx.tgxcode.data.settings.NotifyMode

/** A turn ending, worth saying aloud. */
enum class TurnNotice { Finished, Failed }

/**
 * The decisions behind the notifications, apart from the code that posts them, so they
 * can be tested on the JVM: whether to post, how asks group, and what the summary says.
 */
object NotifyRules {

    /**
     * Whether [sessionId] is the conversation the user is reading right now: the app is in
     * the foreground *and* that session's screen is the one up. A backgrounded app with a
     * conversation still open does not count — nobody is looking.
     */
    fun onScreen(foreground: Boolean, openSession: String?, sessionId: String): Boolean =
        foreground && openSession != null && openSession == sessionId

    /**
     * Whether an ask for [sessionId] gets a notification now. Not when its card is already
     * in front of the user. Held back rather than dropped: when the app goes to the
     * background or the conversation is left, the service posts whatever is still pending.
     */
    fun shouldPostAsk(foreground: Boolean, openSession: String?, sessionId: String): Boolean =
        !onScreen(foreground, openSession, sessionId)

    /** What every notification for one session's asks shares, so the shade stacks them. */
    fun groupKey(sessionId: String): String = "tgxcode.asks.$sessionId"

    /** Two or more notifications for a session are worth a summary; one stands alone. */
    const val SUMMARY_FROM = 2

    fun needsSummary(count: Int): Boolean = count >= SUMMARY_FROM

    /** The summary's headline: the session, which is the whole point of grouping by it. */
    fun summaryTitle(sessionTitle: String?): String = sessionTitle?.takeIf { it.isNotBlank() } ?: "A session"

    fun summaryText(count: Int): String =
        if (count == 1) "1 thing needs you" else "$count things need you"

    /**
     * Whether a turn changing state is worth a notification, and which.
     *
     * Only a *transition* seen here counts — a session found already idle or already
     * errored, as on connecting, is not news. [prev] is what this client last heard.
     * A failure is told in either [mode]; a clean finish only in
     * [NotifyMode.AlsoFinished]. Nothing for a session that is [onScreen]: it is in front
     * of the user.
     */
    fun turnNotice(prev: RunnerState?, now: RunnerState, mode: NotifyMode, onScreen: Boolean): TurnNotice? {
        if (onScreen) return null
        val wasWorking = prev == RunnerState.Busy || prev == RunnerState.Starting
        return when {
            wasWorking && now == RunnerState.Error -> TurnNotice.Failed
            prev == RunnerState.Busy && now == RunnerState.Idle && mode == NotifyMode.AlsoFinished -> TurnNotice.Finished
            else -> null
        }
    }

    fun turnText(notice: TurnNotice, error: String?): String = when (notice) {
        TurnNotice.Finished -> "Finished — waiting for you"
        TurnNotice.Failed -> error?.takeIf { it.isNotBlank() }?.take(160) ?: "The turn ended with an error"
    }
}
