package com.twentygx.tgxcode.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonPrimitive

/**
 * A `sudo -A` an agent ran, waiting on a password — `docs/api.md` §*Approving sudo*.
 *
 * Its own thing, not an [Ask]: it is answered to `/api/sudo/:id/…`, never to
 * `/permission`, where its [id] means nothing, and it can be up while a permission ask
 * is. It arrives as `sudo-ask`, on `runner.sudoAsk`, and on a board card's `ask` (with
 * `kind: "sudo"`) when that is all the session is waiting on.
 *
 * **Nothing here can carry a password.** The bridge has no event that does, and this
 * class has no field that could.
 */
@Serializable
data class SudoAsk(
    /** Equal to [requestId]; the routes take it. */
    val id: String,
    val requestId: String? = null,
    val sessionId: String? = null,
    /** What sudo will run, shell-quoted. Empty for `sudo -s`/`-i` with no command. */
    val command: String = "",
    /**
     * The waiting sudo process's own command line, read from `/proc` by the bridge — not
     * anything the agent said. This is the thing being approved, so it is drawn whole.
     */
    val sudoLine: String = "",
    val argv: List<String> = emptyList(),
    val cwd: String? = null,
    /** A `-D`/`--chdir` sudo will move to first. */
    val chdir: String? = null,
    val user: String? = null,
    val group: String? = null,
    /** `run`, `shell`, `login`, `edit`, `list` or `validate`. */
    val mode: String? = null,
    /** Approving it approves whatever that shell goes on to run, which is not shown. */
    val runsShell: Boolean = false,
    /**
     * The whole Bash command the sudo is part of. sudo caches the password for the rest
     * of it, so `sudo -A true && sudo rm …` is approved by approving `true`.
     */
    val context: String? = null,
    /** 1, then one higher each time the same sudo asks again after a wrong password. */
    val attempt: Int = 1,
    /** Epoch ms. No expiry: it lasts as long as sudo waits. */
    val askedAt: Long? = null,
    /**
     * Always false now: no remote caller may send a password. Kept only so the field
     * decodes; nothing reads it.
     */
    val remoteAnswer: Boolean = false,
    /** `sudo.allowRemote` when this was sent: whether a linked phone may approve. */
    val remoteApprove: Boolean = false,
    /** Some device has a saved password. Whether *this* phone can use it is [SudoLinkState]'s. */
    val saved: Boolean = false,
    /**
     * sudo asking again right after a saved password was handed to it: that password is
     * wrong, and the bridge has already removed it from every device, this phone's too.
     */
    val savedFailed: Boolean = false,
) {
    /** Who it runs as, `user:group` when a group was asked for. */
    val runsAs: String get() = (user?.takeIf { it.isNotBlank() } ?: "root") + (group?.let { ":$it" } ?: "")

    /** Where it runs: the `-D` directory, saying where it was given from. */
    val where: String
        get() = chdir?.let { "$it (from ${cwd ?: "unknown"})" } ?: (cwd ?: "unknown")

    /** The Bash command, when it says more than the sudo line does; else null. */
    val wholeCommand: String?
        get() = context?.takeIf { it.isNotBlank() && it.trim() != sudoLine.trim() }

    /** What is drawn as the thing approved: the sudo line, else the argv joined. */
    val line: String get() = sudoLine.ifBlank { argv.joinToString(" ") }
}

/** `{id, requestId, sessionId, outcome, reason?}` — take the card down. */
object SudoOutcome {
    fun word(outcome: String?, reason: String? = null): String = "sudo — " + when (outcome) {
        "approved" -> "Approved."
        "denied" -> "Denied."
        "cancelled" -> "Withdrawn" + (reason?.takeIf { it.isNotBlank() }?.let { " — $it." } ?: ".")
        else -> "Answered."
    }
}

/** The `sudo` slice of the user-level prefs. */
@Serializable
data class SudoPrefs(
    val enabled: Boolean = false,
    /** Whether a linked phone may approve with its device key (and be linked at all). */
    val allowRemote: Boolean = false,
)

/**
 * One device that can approve with the saved password — `GET /api/sudo`'s `devices`.
 * **No key**: the bridge never sends one here.
 */
@Serializable
data class SudoDeviceInfo(
    val id: String,
    /** `window` or `phone`. */
    val kind: String = "",
    val label: String = "",
    val createdAt: Long? = null,
    val lastUsedAt: Long? = null,
    val refusedKeys: Int = 0,
    val lockedUntil: Long? = null,
)

/** `{expiresAt}` while a link code waits on the desktop. Never the code. */
@Serializable
data class SudoLinkPending(val expiresAt: Long? = null)

/**
 * `GET /api/sudo`, and the `sudo-devices` event, which carries the same three vault
 * fields without [enabled], [allowRemote] and [asks]. None of it is a key, a code or a
 * password.
 */
@Serializable
data class SudoVault(
    val enabled: Boolean? = null,
    val allowRemote: Boolean? = null,
    val saved: Boolean = false,
    val devices: List<SudoDeviceInfo> = emptyList(),
    val linkPending: SudoLinkPending? = null,
)

/**
 * `POST /api/sudo/devices/claim`'s body. The code is single-use and five minutes long,
 * but it is still what turns into a key, so [toString] does not print it.
 */
@Serializable
data class SudoClaimBody(val code: String, val label: String) {
    override fun toString(): String = "SudoClaimBody(code=•••, label=$label)"
}

/**
 * `201 {device, key}` — the only time this phone's key crosses the network. Not a data
 * class, and [toString] redacted, so it cannot print the key by accident.
 */
@Serializable
class SudoClaimed(val device: SudoDeviceInfo, val key: String) {
    override fun toString(): String = "SudoClaimed(device=${device.id}, key=•••)"
}

/**
 * A board card's `ask`, which is a [SudoAsk] when `kind` is `sudo` and a [SecretAsk] when
 * it is `secret`.
 *
 * The board has one `ask` slot for every kind, so their own fields would otherwise be
 * dropped by [Ask]'s decoder. This copies the whole object into [Ask.sudo] or [Ask.secret]
 * before decoding, so a card keeps everything its card draws.
 */
object BoardAskSerializer : JsonTransformingSerializer<Ask>(Ask.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element !is JsonObject) return element
        val kind = runCatching { element["kind"]?.jsonPrimitive?.content }.getOrNull()
        if ((kind != "sudo" && kind != "secret") || kind in element) return element
        return JsonObject(element + (kind to element))
    }

    override fun transformSerialize(element: JsonElement): JsonElement =
        if (element is JsonObject) JsonObject(element - "sudo" - "secret") else element
}
