package com.twentygx.tgxcode.data.settings

/**
 * What, beyond an ask, is worth a notification for a session that is not on screen.
 *
 * An ask is always notified (it is the whole reason the app holds a connection), and so
 * is a turn that failed. The only real choice is whether a turn that simply *finished*
 * is too — a lot of notifications for someone running several sessions, so off by default.
 */
enum class NotifyMode(val stored: String, val label: String, val hint: String) {
    AsksAndFailures(
        "asks",
        "Asks and failures only",
        "A session waiting on you, or a turn that failed.",
    ),
    AlsoFinished(
        "finished",
        "Also when a turn finishes",
        "As well as those, a note when a session you aren't looking at goes idle.",
    ),
    ;

    companion object {
        val Default = AsksAndFailures

        /** An unset or unrecognised value reads as the default, so a newer build's choice cannot break an older one. */
        fun from(stored: String?): NotifyMode = entries.firstOrNull { it.stored == stored } ?: Default
    }
}
