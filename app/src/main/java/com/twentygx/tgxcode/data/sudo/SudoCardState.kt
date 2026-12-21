package com.twentygx.tgxcode.data.sudo

import com.twentygx.tgxcode.data.model.SudoAsk

/**
 * What a sudo card offers on this phone. Every state but [Approve] is read-only with
 * Deny, and says what to do at the computer. There is no password field in any of them:
 * the bridge refuses a typed password from off its machine.
 */
sealed interface SudoCardState {
    /** Hold to approve, with the password saved on the computer. */
    data object Approve : SudoCardState

    /** The saved password was handed to sudo and refused; the bridge has removed it everywhere. */
    data object SavedFailed : SudoCardState

    /** `sudo.allowRemote` is off: a phone may deny but not approve. */
    data object PhoneApprovalOff : SudoCardState

    /** No password is saved on the computer, so there is nothing for any key to open. */
    data object NothingSaved : SudoCardState

    /** This phone holds no key for this bridge. [removed] is why one was just dropped. */
    data class NotLinked(val removed: String? = null, val otherBridge: Boolean = false) : SudoCardState
}

/**
 * Which [SudoCardState] a card is in — `docs/api.md`'s "Can this client approve?":
 * phone approval on, a key held, and its id in the latest device list (a key whose id is
 * not is dropped by [SudoDevices] before this ever sees it).
 *
 * @param remote whether the bridge sees this phone as remote (`/api/health`). Null before
 *   the first read, which counts as remote. A local caller needs no `allowRemote`.
 * @param allowRemote the latest `sudo.allowRemote` from prefs; it is pushed on every
 *   change, so it outranks the [SudoAsk.remoteApprove] the ask was sent with.
 */
fun sudoCardState(ask: SudoAsk, remote: Boolean?, allowRemote: Boolean?, link: SudoLinkState): SudoCardState {
    val saved = link.vault?.saved ?: ask.saved
    return when {
        ask.savedFailed -> SudoCardState.SavedFailed
        remote != false && !(allowRemote ?: ask.remoteApprove) -> SudoCardState.PhoneApprovalOff
        link.link == null -> SudoCardState.NotLinked(link.dropped, otherBridge = link.otherBridge != null)
        !saved -> SudoCardState.NothingSaved
        else -> SudoCardState.Approve
    }
}

/** What a read-only card says, as one or two sentences: what happened, and what to do at the computer. */
fun SudoCardState.explanation(): String? = when (this) {
    SudoCardState.Approve -> null
    SudoCardState.SavedFailed ->
        "The saved password was not accepted and has been removed from every device, this phone's " +
            "too. Type it at the computer; you can save it again there, then link this phone again."
    SudoCardState.PhoneApprovalOff ->
        "Approve at the computer. Phone approval is off: turn on Settings › Sudo › Let a linked " +
            "phone approve there to approve from here."
    SudoCardState.NothingSaved ->
        "Approve at the computer. No password is saved there: save it in Settings › Sudo, then " +
            "link this phone."
    is SudoCardState.NotLinked -> {
        val why = when {
            removed != null -> "$removed. "
            otherBridge -> "This phone was linked on another bridge. "
            else -> "This phone is not linked. "
        }
        why + "Approve at the computer, or link this phone: on the computer choose Settings › Sudo › " +
            "Link a phone…, then Show a code, and type the code into Settings › Sudo here."
    }
}
