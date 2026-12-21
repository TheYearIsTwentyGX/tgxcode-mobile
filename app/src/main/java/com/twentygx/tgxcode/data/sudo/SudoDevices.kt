package com.twentygx.tgxcode.data.sudo

import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.core.getOrNull
import com.twentygx.tgxcode.core.message
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.model.SudoAsk
import com.twentygx.tgxcode.data.model.SudoVault
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.repo.BridgeRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What is said when the bridge no longer knows this phone's key. `docs/api.md`'s wording. */
const val SUDO_LINK_REMOVED = "Linked phone removed — link again from the computer"

/**
 * Whether this phone can approve a sudo, and why not. Never the key.
 *
 * @property link this phone's link to the bridge in use; null when it has none, or only
 *   one made on another bridge ([otherBridge]).
 * @property dropped why a key was just thrown away, said on the card and in Settings
 *   until the phone is linked again.
 * @property vault the latest `GET /api/sudo` or `sudo-devices`.
 */
data class SudoLinkState(
    val link: SudoLinkInfo? = null,
    val otherBridge: SudoLinkInfo? = null,
    val dropped: String? = null,
    val vault: SudoVault? = null,
) {
    /** This phone's own row in [vault], when it is there: its lock and last use. */
    val device get() = link?.let { l -> vault?.devices?.firstOrNull { it.id == l.deviceId } }
}

sealed interface SudoClaimResult {
    data class Linked(val link: SudoLinkInfo) : SudoClaimResult

    /** [locked]: the fifth wrong code voided the link; start again on the computer. */
    data class Refused(val message: String, val locked: Boolean = false) : SudoClaimResult
}

/**
 * This phone's sudo device: linking it with a code from the computer, approving with
 * its key, forgetting it, and dropping the key the moment the bridge stops knowing it.
 * `docs/api.md` §*Approving sudo*, §*Linking a phone*.
 *
 * The key lives in [store] (sealed by the Keystore) and in [key] while the process
 * runs. Nothing outside this class and `BridgeApi.approveSudo` sees it; [state] is what
 * everything else reads, and it has no field that could carry it.
 */
class SudoDevices(
    private val api: BridgeApi,
    private val repo: BridgeRepository,
    private val store: SudoKeyStore,
    private val scope: CoroutineScope,
    /** The origin of the bridge in use, or null when none is paired. */
    private val origin: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(SudoLinkState())
    val state: StateFlow<SudoLinkState> = _state.asStateFlow()

    @Volatile
    private var key: SudoDeviceKey? = null
    private var dropped: String? = null
    private var vault: SudoVault? = null
    private val lock = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    init {
        scope.launch {
            withContext(Dispatchers.IO) { key = store.load() }
            publish()
            loaded.complete(Unit)
        }
        scope.launch { repo.resyncs.collect { refresh() } }
        scope.launch {
            repo.events.collect { event ->
                if (event is StreamEvent.SudoDevicesChanged) applyVault(event.vault, now())
            }
        }
        // A card is about to be drawn: know whether this phone can approve it. From
        // [BridgeRepository.askEvents], which polling feeds as well as the stream.
        scope.launch {
            repo.askEvents.collect { event -> if (event is StreamEvent.SudoAsked) refresh() }
        }
    }

    /** Re-read the origin: a different bridge paired makes the link [SudoLinkState.otherBridge]. */
    suspend fun originChanged() {
        loaded.await()
        publish()
    }

    /** Read `GET /api/sudo` and believe its device list. */
    suspend fun refresh() {
        val askedAt = now()
        api.sudoVault().getOrNull()?.let { applyVault(it, askedAt) }
    }

    /**
     * Approve [ask] with the saved password. True when the card should stay down:
     * handed to sudo, or answered somewhere else.
     */
    suspend fun approve(ask: SudoAsk): Boolean {
        loaded.await()
        val key = usableKey() ?: run {
            repo.report(_state.value.dropped ?: "Link this phone first: Settings › Sudo on the computer", true)
            return false
        }
        val result = api.approveSudo(ask.id, key)
        return when {
            result is ApiResult.Ok -> true
            result is ApiResult.Http && result.status == 409 -> {
                repo.report("Already answered somewhere else")
                true
            }
            result is ApiResult.Http && result.status == 401 && deviceRefusal(result.body) != null -> {
                drop(key, SUDO_LINK_REMOVED)
                repo.report(SUDO_LINK_REMOVED, true)
                false
            }
            result is ApiResult.Http && result.status == 429 -> {
                repo.report(
                    "This phone's key is locked after five wrong tries in ten minutes. " +
                        "Someone may be trying keys; check Settings › Sudo on the computer.",
                    true,
                )
                false
            }
            result is ApiResult.Http && result.status == 403 -> {
                repo.report("Approve at the computer — phone approval is off in Settings › Sudo there", true)
                false
            }
            else -> {
                repo.report("Could not approve: ${result.message()}", true)
                false
            }
        }
    }

    /**
     * Redeem the eight-character [code] the computer shows, naming this phone [label].
     * The key is sealed and on disk before this returns [SudoClaimResult.Linked].
     */
    suspend fun claim(code: String, label: String): SudoClaimResult {
        loaded.await()
        val origin = origin() ?: return SudoClaimResult.Refused("Pair with a bridge first")
        val cleanCode = code.filterNot { it.isWhitespace() || it == '-' }
        if (cleanCode.length != 8) return SudoClaimResult.Refused("The code is eight characters, as the computer shows it")
        val cleanLabel = label.replace(Regex("[\\r\\n\\u0000]+"), " ").trim().take(60).ifBlank { "Phone" }
        return when (val result = api.claimSudoDevice(cleanCode, cleanLabel)) {
            is ApiResult.Ok -> {
                val made = SudoDeviceKey.of(
                    result.value.device.id,
                    result.value.key,
                    result.value.device.label.ifBlank { cleanLabel },
                    origin,
                    now(),
                ) ?: return SudoClaimResult.Refused("The bridge's link answer could not be read")
                lock.withLock {
                    withContext(Dispatchers.IO) { store.save(made) }
                    key = made
                    dropped = null
                }
                Tgx.d("sudo: this phone is linked as ${made.deviceId}")
                publish()
                SudoClaimResult.Linked(made.info())
            }
            is ApiResult.Http -> SudoClaimResult.Refused(
                result.message(),
                locked = result.body?.let(::field)?.get("locked")?.jsonPrimitive?.content == "true",
            )
            else -> SudoClaimResult.Refused(result.message())
        }
    }

    /**
     * Forget this phone here and on the computer. The key is deleted here whatever the
     * computer says: a key the phone does not hold approves nothing. The result says
     * whether the computer heard, so the user knows to forget it there too.
     */
    suspend fun forget(): String {
        loaded.await()
        val held = key ?: return "This phone is not linked"
        val told = if (held.origin == origin()) api.forgetSudoDevice(held.deviceId) else null
        lock.withLock {
            withContext(Dispatchers.IO) { store.clear() }
            if (key === held) key = null
            dropped = null
        }
        publish()
        return when {
            told is ApiResult.Ok -> "Forgotten on this phone and on the computer"
            told is ApiResult.Http && told.status == 404 -> "Forgotten on this phone; the computer had already let it go"
            else -> "Forgotten on this phone. The computer could not be told — forget “${held.label}” " +
                "in Settings › Sudo there too"
        }
    }

    /** Drop the key here only: the bridge this phone was paired with is being forgotten. */
    suspend fun forgetLocally() {
        lock.withLock {
            withContext(Dispatchers.IO) { store.clear() }
            key = null
            dropped = null
        }
        publish()
    }

    /** The key, when it belongs to the bridge in use. */
    private fun usableKey(): SudoDeviceKey? = key?.takeIf { it.origin == origin() }

    /**
     * A device list from the bridge. If this phone's id is not in it, its key opens
     * nothing and is deleted — unless the list was asked for before the phone was linked,
     * when it simply predates this device.
     */
    private suspend fun applyVault(next: SudoVault, observedAt: Long) {
        loaded.await()
        vault = next
        val held = usableKey()
        if (held != null && observedAt >= held.linkedAt && next.devices.none { it.id == held.deviceId }) {
            drop(held, SUDO_LINK_REMOVED)
        } else {
            publish()
        }
    }

    private suspend fun drop(which: SudoDeviceKey, reason: String) {
        lock.withLock {
            // Only the key that was refused: one linked meanwhile is left alone.
            if (key !== which) return@withLock
            withContext(Dispatchers.IO) { store.clear() }
            key = null
            dropped = reason
            Tgx.w("sudo: dropped this phone's device key (${which.deviceId}): the bridge no longer knows it")
        }
        publish()
    }

    private fun publish() {
        val held = key
        val here = origin()
        _state.value = SudoLinkState(
            link = held?.takeIf { it.origin == here }?.info(),
            otherBridge = held?.takeIf { it.origin != here }?.info(),
            dropped = dropped,
            vault = vault,
        )
    }

    private fun field(body: String): JsonObject? =
        runCatching { AppJson.parseToJsonElement(body) as JsonObject }.getOrNull()

    /** `unknown` or `missing` from a 401's `device`: the key opens nothing. Null for any other 401. */
    private fun deviceRefusal(body: String?): String? =
        body?.let(::field)?.get("device")?.jsonPrimitive?.content?.takeIf { it == "unknown" || it == "missing" }
}
