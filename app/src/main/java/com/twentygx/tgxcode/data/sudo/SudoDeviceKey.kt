package com.twentygx.tgxcode.data.sudo

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.settings.Sealer
import kotlinx.serialization.Serializable

/** The header a linked phone approves with — `docs/api.md` §*Approving sudo*. */
const val SUDO_DEVICE_HEADER = "X-TGXCode-Sudo-Device"

/**
 * This phone's key to the password saved on the computer: what it was given when it was
 * linked (`POST /api/sudo/devices/claim`), and the only thing it sends to approve a sudo.
 * The password itself never reaches the phone.
 *
 * The key leaves this object one way, [headerValue], which only `BridgeApi.approveSudo`
 * calls. It is not a data class and [toString] is redacted, so it cannot print the key
 * into a log, a crash report or a state dump by accident. `SudoDeviceTest` holds that.
 */
class SudoDeviceKey private constructor(
    val deviceId: String,
    private val key: String,
    /** The name the computer shows for this phone. */
    val label: String,
    /** The bridge it was linked on. The key goes to that origin and no other. */
    val origin: String,
    /** Epoch ms, this phone's clock. A device list read before this is not believed. */
    val linkedAt: Long,
) {
    /** `<deviceId>.<key>`: the value of [SUDO_DEVICE_HEADER]. */
    fun headerValue(): String = "$deviceId.$key"

    /** Everything about the link but the key, for the UI. */
    fun info(): SudoLinkInfo = SudoLinkInfo(deviceId, label, origin, linkedAt)

    override fun toString(): String = "SudoDeviceKey(deviceId=$deviceId, key=•••)"

    /** The plaintext [SudoKeyStore] seals. Never stored or shown as it is. */
    internal fun toStored(): String =
        AppJson.encodeToString(Stored.serializer(), Stored(deviceId, key, label, origin, linkedAt))

    @Serializable
    private class Stored(
        val deviceId: String,
        val key: String,
        val label: String,
        val origin: String,
        val linkedAt: Long,
    ) {
        override fun toString(): String = "Stored(deviceId=$deviceId, key=•••)"
    }

    companion object {
        /** The bridge's own `parseDeviceHeader` rule for the id. */
        private val ID = Regex("^[A-Za-z0-9_-]{1,40}$")

        /** 32 bytes of base64url without padding, exactly as the bridge gives it. */
        private val KEY = Regex("^[A-Za-z0-9_-]{43}$")

        /** Null when either half is not of the form the bridge accepts. */
        fun of(deviceId: String, key: String, label: String, origin: String, linkedAt: Long): SudoDeviceKey? =
            if (ID.matches(deviceId) && KEY.matches(key) && origin.isNotBlank()) {
                SudoDeviceKey(deviceId, key, label, origin, linkedAt)
            } else {
                null
            }

        internal fun fromStored(text: String): SudoDeviceKey? = runCatching {
            val s = AppJson.decodeFromString(Stored.serializer(), text)
            of(s.deviceId, s.key, s.label, s.origin, s.linkedAt)
        }.getOrNull()
    }
}

/** A linked phone, minus its key: safe to draw, log or keep in state. */
data class SudoLinkInfo(
    val deviceId: String,
    val label: String,
    val origin: String,
    val linkedAt: Long,
)

/** One string, wherever it lives. Null removes it. */
interface SecureSlot {
    fun read(): String?
    fun write(value: String?)
}

/**
 * The device key at rest: sealed whole by [sealer] (an AndroidKeyStore AES-GCM key on
 * the phone, `SudoKeyCipher`) into [slot]. What is in the slot is ciphertext only, and the
 * file it lives in is excluded from backup and device transfer.
 */
class SudoKeyStore(private val slot: SecureSlot, private val sealer: Sealer) {

    /**
     * Null when nothing is stored, or when it cannot be opened — a Keystore key lost to
     * a reset. That blob is cleared: it will never open again, and the phone has to be
     * linked again either way.
     */
    fun load(): SudoDeviceKey? {
        val sealed = slot.read() ?: return null
        val key = sealer.open(sealed)?.let(SudoDeviceKey::fromStored)
        if (key == null) slot.write(null)
        return key
    }

    fun save(key: SudoDeviceKey) = slot.write(sealer.seal(key.toStored()))

    fun clear() = slot.write(null)
}
