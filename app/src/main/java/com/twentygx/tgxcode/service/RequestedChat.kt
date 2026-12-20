package com.twentygx.tgxcode.service

import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.ui.theme.projectColor
import androidx.compose.ui.graphics.toArgb

/**
 * The rules for the one shared conversation every requested notification goes into, the
 * "TGXCode" chat. It has no Android types, so it can be tested on the JVM. The posting
 * itself is in [RequestedConversation].
 *
 * **Why one chat and not one per agent.** Android stores Priority and the bubble per
 * conversation. With one per session, each new agent would need marking again. With
 * one chat, marking it once covers every agent, and each message still says which agent
 * sent it: the sender is a `Person` per session.
 */
object RequestedChat {

    /** The chat's long-lived shortcut, and its locus. */
    const val SHORTCUT_ID = "requested"

    /** What the chat is called in the shade, the Conversations settings and the bubble. */
    const val LABEL = "TGXCode"

    /** How many messages the notification keeps. The bubble's feed keeps more. */
    const val MAX_MESSAGES = 8

    /** How many rows the bubble's feed keeps. */
    const val MAX_FEED = 50

    private const val KEY_PREFIX = "session:"

    /** A session's sender key: stable, so the system can tell one agent from another. */
    fun personKeyFor(sessionId: String): String = KEY_PREFIX + sessionId

    /** The session a sender key names, or null for the user and anything else. */
    fun sessionIdOf(personKey: String?): String? =
        personKey?.takeIf { it.startsWith(KEY_PREFIX) }?.removePrefix(KEY_PREFIX)?.takeIf { it.isNotBlank() }

    /** The agent's name: its session's title, or a short id when there is none yet. */
    fun agentName(sessionTitle: String?, sessionId: String): String =
        sessionTitle?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }?.let { clip(it, 40) }
            ?: "Session ${sessionId.take(6)}"

    /**
     * The message: the agent's own headline and what it said. A row's `title` is the
     * agent's, not the session's (api.md §Requested notifications), so both are kept.
     */
    fun agentMessageText(row: NotificationRow): String {
        val title = row.title?.trim()?.takeIf { it.isNotEmpty() }
        val summary = row.summary?.trim()?.takeIf { it.isNotEmpty() }
        val text = when {
            title != null && summary != null -> "$title — $summary"
            else -> title ?: summary ?: "Requested notification"
        }
        return clip(text, 200)
    }

    /** The inline reply goes to the agent of the newest message, and says so. */
    fun replyLabel(agentName: String): String = "Reply to ${clip(agentName, 24)}"

    /**
     * The mode to send a reply in: the session's own. **Null when it is not known.** A
     * send has to carry `permissionMode`, and an absent one is read as `auto`, so a
     * guess could quietly take a session out of `plan` or `acceptEdits`. The caller
     * looks it up, or refuses.
     */
    fun replyMode(vararg known: String?): String? = known.firstOrNull { !it.isNullOrBlank() }

    /** An agent's avatar: its initial, on its project's colour or a stable one of its own. */
    data class Avatar(val initial: String, val argb: Int) {
        /** Black or white, whichever reads on [argb]. */
        val inkArgb: Int get() {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            return if (0.299 * r + 0.587 * g + 0.114 * b > 160) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }

    fun avatarFor(sessionId: String, name: String, cwd: String?, projectColors: Map<String, String>): Avatar {
        val initial = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        val argb = projectColor(cwd, projectColors)?.toArgb()
            ?: PALETTE[Math.floorMod(sessionId.hashCode(), PALETTE.size)]
        return Avatar(initial, argb)
    }

    /** Muted, distinct, and legible under white or black. */
    private val PALETTE = intArrayOf(
        0xFF5B7DB1.toInt(), 0xFF3E8E7E.toInt(), 0xFFB5674D.toInt(), 0xFF8A6BB8.toInt(),
        0xFFC09A3C.toInt(), 0xFF4F8FB8.toInt(), 0xFFB85B7A.toInt(), 0xFF6E8B3D.toInt(),
    )

    /**
     * The bubble's feed: requested rows only, each once, oldest first so the newest is
     * at the bottom like any chat, and at most [MAX_FEED].
     */
    fun mergeFeed(existing: List<NotificationRow>, incoming: List<NotificationRow>): List<NotificationRow> =
        (existing + incoming).asSequence()
            .filter { it.type == RequestedNotifier.TYPE }
            .distinctBy { it.id }
            .sortedBy { it.at }
            .toList()
            .takeLast(MAX_FEED)

    private fun clip(text: String, max: Int): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
