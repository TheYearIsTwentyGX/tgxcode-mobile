package com.twentygx.tgxcode.ui.sessions

import com.twentygx.tgxcode.data.model.SessionSummary

/**
 * What the Sessions list says when it has nothing to show.
 *
 * Pure, so the wording can be pinned by a test: these sentences are the only thing
 * telling someone *why* the list is blank, and "Nothing matches" over a filter box
 * that is also hiding the archived sessions was not telling them enough.
 */
data class EmptyWording(val headline: String, val detail: String? = null)

/** A pasted paragraph in the filter box would otherwise become the headline. */
private const val QUERY_SHOWN_CHARS = 40

/**
 * @param query the filter box as typed; trimmed here, and blank means not searching.
 * @param showArchived the Archived chip is on, so only archived sessions were searched.
 * @param bridgeHeard false until the first board has arrived — a blank list before then
 *   is "not loaded yet", not "you have none".
 * @param hiddenByBoard how many sessions the board says it left out, for the plain
 *   no-filter case only.
 */
fun emptySessionsWording(
    query: String,
    showArchived: Boolean,
    bridgeHeard: Boolean,
    hiddenByBoard: Int = 0,
): EmptyWording {
    val q = query.trim()
    if (q.isNotEmpty()) {
        val shown = if (q.length > QUERY_SHOWN_CHARS) q.take(QUERY_SHOWN_CHARS).trimEnd() + "…" else q
        return if (showArchived) {
            EmptyWording(
                "No archived sessions matching '$shown'",
                "Only archived sessions were searched.",
            )
        } else {
            EmptyWording("No sessions matching '$shown'", "Clear the filter to see everything.")
        }
    }
    return when {
        showArchived -> EmptyWording("Nothing archived")
        !bridgeHeard -> EmptyWording("Waiting for the bridge…")
        else -> EmptyWording(
            "No sessions yet",
            if (hiddenByBoard > 0) {
                "$hiddenByBoard archived or idle session${if (hiddenByBoard == 1) "" else "s"}."
            } else {
                null
            },
        )
    }
}

/** What a swipe on a session row does. */
enum class SwipeAction { Pin, Unpin, Archive, Unarchive }

/** Which way the row was dragged; mirrors M3's `SwipeToDismissBoxValue` without its dependency. */
enum class SwipeSide { StartToEnd, EndToStart }

/**
 * Start→end toggles the pin and end→start toggles the archive — the same two flags
 * the long-press sheet flips, so a swipe is only ever a shortcut to a sheet item.
 */
fun swipeActionFor(session: SessionSummary, side: SwipeSide): SwipeAction = when (side) {
    SwipeSide.StartToEnd -> if (session.pinned) SwipeAction.Unpin else SwipeAction.Pin
    SwipeSide.EndToStart -> if (session.archived) SwipeAction.Unarchive else SwipeAction.Archive
}

/** The words behind the row while it is being dragged. */
val SwipeAction.label: String
    get() = when (this) {
        SwipeAction.Pin -> "Pin"
        SwipeAction.Unpin -> "Unpin"
        SwipeAction.Archive -> "Archive"
        SwipeAction.Unarchive -> "Unarchive"
    }

/** The snackbar after archiving. Delete has no counterpart: the bridge cannot restore one. */
fun archivedMessage(title: String): String = "Archived “$title”"
