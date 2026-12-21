package com.twentygx.tgxcode.data.model

/**
 * The bodies a tool ask is answered with, kept apart from the cards so what is sent can
 * be tested without a screen.
 *
 * An ask with [Ask.decisions] is answered by `choice`, the id of one entry: it says the
 * answer by itself, and the bridge refuses an old-style `decision` the list has no entry
 * for. An ask without a list (every Claude ask) is answered by `decision` alone.
 */

/** The entry that allows for the rest of this session, if the runtime offers one. */
val Ask.sessionDecision: AskDecision?
    get() = decisions.firstOrNull { it.behavior == "allow" && it.scope == "session" }

/**
 * Whether to draw "Allow for this session". An ask carrying a list offers it only when
 * the list has a session-scoped allow — a plain `allow-always` on one that does not is
 * refused `400`. An ask with no list (Claude's) takes `allow-always` straight.
 */
val Ask.offersAllowForSession: Boolean
    get() = decisions.isEmpty() || sessionDecision != null

/**
 * The body for [decision] (one of [Decision]) on this tool ask, or null when the ask
 * does not offer it — only `allow-always`, per [offersAllowForSession].
 *
 * With a list, `choice` is the matching entry's id and [decision] rides beside it for a
 * bridge that does not know `choice`. When the list has no entry for `allow` or `deny`
 * the body goes without a `choice` and the bridge decides, as it does for any
 * old-style answer.
 *
 * [feedback] is trimmed, blank means none, and it is sent only with a deny: it is what
 * the model reads as the reason. A bridge from before that ignores it and denies
 * plainly.
 */
fun Ask.toolBody(decision: String, feedback: String? = null): PermissionRequestBody? {
    val entry = when (decision) {
        Decision.ALLOW -> decisions.firstOrNull { it.behavior == "allow" && it.scope == "once" }
        Decision.ALLOW_ALWAYS -> sessionDecision ?: if (decisions.isEmpty()) null else return null
        Decision.DENY -> decisions.firstOrNull { it.behavior == "deny" && !it.endsTurn }
            ?: decisions.firstOrNull { it.behavior == "deny" }
        else -> null
    }
    return PermissionRequestBody(
        requestId = requestId,
        decision = decision,
        choice = entry?.id,
        feedback = if (decision == Decision.DENY) feedback?.trim()?.takeIf { it.isNotEmpty() } else null,
    )
}
