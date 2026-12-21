package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.data.model.SudoAsk
import com.twentygx.tgxcode.data.model.SudoClaimBody
import com.twentygx.tgxcode.data.model.SudoClaimed
import com.twentygx.tgxcode.data.model.SudoDeviceInfo
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.net.BridgeClients
import com.twentygx.tgxcode.data.net.BridgeConfig
import com.twentygx.tgxcode.data.net.BridgeSse
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.UserMessage
import com.twentygx.tgxcode.data.settings.Sealer
import com.twentygx.tgxcode.data.sudo.SUDO_DEVICE_HEADER
import com.twentygx.tgxcode.data.sudo.SUDO_LINK_REMOVED
import com.twentygx.tgxcode.data.sudo.SecureSlot
import com.twentygx.tgxcode.data.sudo.SudoClaimResult
import com.twentygx.tgxcode.data.sudo.SudoDeviceKey
import com.twentygx.tgxcode.data.sudo.SudoDevices
import com.twentygx.tgxcode.data.sudo.SudoKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * This phone's sudo device key, against `docs/api.md` §*Approving sudo*: it goes in one
 * header and nowhere else — not a log line, a message, a URL, a body, the stored file or
 * any state the UI reads — and the phone lets go of it the moment the bridge does.
 *
 * Driven through the real [BridgeApi], [BridgeRepository] and [SudoDevices] against a
 * MockWebServer, with [Tgx.tap] reading every line that would reach logcat. The key is
 * sealed by a real AES-GCM cipher standing in for the AndroidKeyStore one.
 */
class SudoDeviceTest {

    private val deviceId = "Xq0Tn3c9mZ2L"
    private val key = "q8Vb3-rT0mZ_k2LxP9wE4yH1nJ6sD5fG7aQcUoIeR0w" // 43 chars of base64url
    private val code = "Q73C-BA6V"

    private val server = MockWebServer()
    private val logged: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var config: BridgeConfig
    private var activeConfig: BridgeConfig? = null
    private lateinit var api: BridgeApi
    private lateinit var repo: BridgeRepository
    private val slot = MemorySlot()
    private val sealer = AesSealer()
    private var clock = 10_000L

    @Before
    fun setUp() {
        server.start()
        config = BridgeConfig(server.url("/"), "t".repeat(43))
        activeConfig = config
        val clients = BridgeClients({ activeConfig?.token })
        api = BridgeApi(clients) { activeConfig }
        repo = BridgeRepository(api, BridgeSse(clients) { activeConfig }, scope)
        Tgx.tap = { logged += it }
        assertTrue("the mock server must count as encrypted (loopback)", config.encryptedOrigin)
    }

    @After
    fun tearDown() {
        Tgx.tap = null
        scope.cancel()
        server.close()
    }

    // ------------------------------------------------------------------ helpers

    private fun linkedKey(linkedAt: Long = 1_000L, origin: String = config.origin) =
        SudoDeviceKey.of(deviceId, key, "Pixel 8", origin, linkedAt)!!

    /** A [SudoDevices] over [slot], which holds [held] sealed, as a phone linked before this run would. */
    private fun devices(held: SudoDeviceKey? = linkedKey()): SudoDevices {
        val store = SudoKeyStore(slot, sealer)
        if (held != null) store.save(held)
        return SudoDevices(api, repo, store, scope, origin = { activeConfig?.origin }, now = { clock })
    }

    private fun answer(code: Int, json: String) = server.enqueue(
        MockResponse.Builder().code(code).setHeader("Content-Type", "application/json").body(json).build(),
    )

    private fun taken(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

    private fun vaultJson(vararg ids: String) =
        """{"enabled":true,"allowRemote":true,"saved":true,"devices":[""" +
            ids.joinToString(",") { """{"id":"$it","kind":"phone","label":"x","createdAt":1}""" } +
            """],"linkPending":null,"asks":[]}"""

    /** The key, and the code, in nothing anyone could read. */
    private fun assertNeverLeaked(vararg also: Any?) {
        synchronized(logged) {
            for (line in logged) {
                assertFalse("key in a log line: $line", key in line)
                assertFalse("code in a log line: $line", code in line || "Q73CBA6V" in line)
            }
        }
        for (thing in also) assertFalse("key in $thing", key in thing.toString())
        slot.value?.let { assertFalse("key stored in the clear", key in it) }
    }

    private fun messages(block: suspend () -> Unit): List<UserMessage> = runBlocking {
        val said = Collections.synchronizedList(mutableListOf<UserMessage>())
        val collecting = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { repo.messages.collect { said += it } }
        block()
        Thread.sleep(50)
        collecting.cancel()
        said.toList()
    }

    // ------------------------------------------------------------------ the header

    @Test
    fun `the header is the device id, a dot, and the key exactly`() {
        assertEquals("$deviceId.$key", linkedKey().headerValue())
        assertEquals("X-TGXCode-Sudo-Device", SUDO_DEVICE_HEADER)
    }

    @Test
    fun `a key or id the bridge would not accept is refused before it is kept`() {
        assertNull(SudoDeviceKey.of(deviceId, key.drop(1), "p", config.origin, 1)) // 42 chars
        assertNull(SudoDeviceKey.of(deviceId, "$key=", "p", config.origin, 1)) // padded
        assertNull(SudoDeviceKey.of(deviceId, key.replaceFirst('q', '+'), "p", config.origin, 1)) // not url-safe
        assertNull(SudoDeviceKey.of("bad.id", key, "p", config.origin, 1))
        assertNull(SudoDeviceKey.of("", key, "p", config.origin, 1))
        assertNull(SudoDeviceKey.of(deviceId, key, "p", "", 1))
    }

    @Test
    fun `approve sends the key in the header only — no body, no URL`() = runBlocking {
        answer(200, """{"ok":true}""")
        val result = api.approveSudo("SF46dju6Stzl", linkedKey())
        assertTrue(result is ApiResult.Ok)
        val sent = taken()
        assertEquals("POST", sent.method)
        assertEquals("/api/sudo/SF46dju6Stzl/approve", sent.url.encodedPath)
        assertNull(sent.url.encodedQuery)
        assertEquals("$deviceId.$key", sent.headers[SUDO_DEVICE_HEADER])
        assertEquals(0L, sent.bodySize)
        assertFalse(key in sent.url.toString())
        assertNeverLeaked(result)
    }

    @Test
    fun `the key is never sent to a bridge other than the one it was linked on`() = runBlocking {
        val elsewhere = linkedKey(origin = "https://another.example")
        val result = api.approveSudo("SF46dju6Stzl", elsewhere)
        assertTrue(result is ApiResult.Http && result.status == 0)
        assertEquals(0, server.requestCount)
        assertNeverLeaked(result)
    }

    @Test
    fun `nor over a connection that is not encrypted`() = runBlocking {
        val lan = BridgeConfig("http://192.168.1.20:7777/".toHttpUrl(), "t".repeat(43))
        activeConfig = lan
        val result = api.approveSudo("SF46dju6Stzl", linkedKey(origin = lan.origin))
        assertTrue(result is ApiResult.Http && result.status == 0)
        assertTrue(api.claimSudoDevice("Q73CBA6V", "Pixel 8") is ApiResult.Http)
        assertEquals(0, server.requestCount)
    }

    // ------------------------------------------------------------------ logs and state

    @Test
    fun `nothing logs the key, on every outcome the bridge documents`() = runBlocking {
        for ((status, json) in listOf(
            200 to """{"ok":true}""",
            401 to """{"error":"approving needs this device's key","device":"missing"}""",
            403 to """{"error":"phone approval is off","remote":true}""",
            409 to """{"error":"that sudo ask was already answered or has gone"}""",
            429 to """{"error":"locked","device":"locked","retryAfter":1797786999999}""",
            500 to """{"error":"boom"}""",
        )) {
            logged.clear()
            answer(status, json)
            val result = api.approveSudo("SF46dju6Stzl", linkedKey())
            assertEquals("$deviceId.$key", taken().headers[SUDO_DEVICE_HEADER])
            if (status != 200) {
                assertEquals(status, (result as ApiResult.Http).status)
                // The failure *was* logged — the tap sees lines — just not the header.
                assertTrue(logged.toString(), logged.any { "/api/sudo/SF46dju6Stzl/approve -> $status" in it })
            }
            assertNeverLeaked(result)
        }
    }

    @Test
    fun `an unreachable bridge logs its exception without the key`() = runBlocking {
        val gone = MockWebServer().apply { start() }
        val goneConfig = BridgeConfig(gone.url("/"), "t".repeat(43))
        gone.close()
        val offline = BridgeApi(BridgeClients({ goneConfig.token })) { goneConfig }
        val result = offline.approveSudo("SF46dju6Stzl", linkedKey(origin = goneConfig.origin))
        assertTrue(result.toString(), result is ApiResult.Offline)
        assertTrue(logged.toString(), logged.any { it.startsWith("request failed") })
        assertNeverLeaked(result, (result as ApiResult.Offline).cause.stackTraceToString())
    }

    @Test
    fun `the key is never in a toString, the stored blob, or the state the UI reads`() = runBlocking {
        val held = linkedKey()
        assertFalse(key in held.toString())
        assertFalse(key in held.info().toString())
        assertFalse(key in SudoClaimed(SudoDeviceInfo(deviceId), key).toString())
        assertFalse("Q73C" in SudoClaimBody(code, "Pixel 8").toString())

        val sudo = devices(held)
        answer(200, vaultJson(deviceId))
        sudo.refresh()
        taken()
        val state = sudo.state.value
        assertEquals(deviceId, state.link?.deviceId)
        assertFalse(key in state.toString())
        // Sealed at rest: what is in the slot opens only with the sealer, and holds no key.
        assertNotNull(slot.value)
        assertFalse(key in slot.value!!)
        assertTrue(key in sealer.open(slot.value!!)!!)
        assertNeverLeaked(state)
    }

    @Test
    fun `a blob that will not open is cleared, and the phone reads as not linked`() = runBlocking {
        slot.value = "not ciphertext"
        val store = SudoKeyStore(slot, sealer)
        assertNull(store.load())
        assertNull(slot.value)
    }

    // ------------------------------------------------------------------ approving

    @Test
    fun `approving through SudoDevices sends this phone's header`() {
        val sudo = devices()
        answer(200, """{"ok":true}""")
        val said = messages { assertTrue(sudo.approve(SudoAsk(id = "SF46dju6Stzl"))) }
        assertEquals("$deviceId.$key", taken().headers[SUDO_DEVICE_HEADER])
        assertTrue(said.toString(), said.isEmpty())
        assertNotNull(sudo.state.value.link)
    }

    @Test
    fun `401 device unknown drops the stored key and says so`() {
        val sudo = devices()
        answer(401, """{"error":"this device's key does not open a saved password","device":"unknown"}""")
        val said = messages { assertFalse(sudo.approve(SudoAsk(id = "SF46dju6Stzl"))) }
        taken()
        assertNull("key still stored", slot.value)
        assertNull(sudo.state.value.link)
        assertEquals(SUDO_LINK_REMOVED, sudo.state.value.dropped)
        assertTrue(said.toString(), said.any { it.isError && it.text == SUDO_LINK_REMOVED })
        assertTrue(logged.toString(), logged.any { "dropped this phone's device key ($deviceId)" in it })
        assertNeverLeaked(*said.toTypedArray())

        // And nothing is sent with it afterwards.
        val again = messages { assertFalse(sudo.approve(SudoAsk(id = "next"))) }
        assertEquals(1, server.requestCount)
        assertTrue(again.toString(), again.any { it.text == SUDO_LINK_REMOVED })
    }

    @Test
    fun `401 device missing drops it too, but a 401 without a device field does not`() {
        val sudo = devices()
        answer(401, """{"error":"not paired"}""")
        messages { assertFalse(sudo.approve(SudoAsk(id = "a"))) }
        assertNotNull("a bridge-token 401 says nothing about the device key", slot.value)

        answer(401, """{"error":"approving needs this device's key","device":"missing"}""")
        messages { assertFalse(sudo.approve(SudoAsk(id = "a"))) }
        assertNull(slot.value)
        assertEquals(SUDO_LINK_REMOVED, sudo.state.value.dropped)
    }

    @Test
    fun `locked, phone approval off and a server error keep the key`() {
        val sudo = devices()
        answer(429, """{"error":"locked","device":"locked","retryAfter":1797786999999}""")
        answer(403, """{"error":"phone approval is off","remote":true}""")
        answer(500, """{"error":"boom"}""")
        val said = messages { repeat(3) { assertFalse(sudo.approve(SudoAsk(id = "a"))) } }
        assertNotNull(slot.value)
        assertNotNull(sudo.state.value.link)
        assertTrue(said[0].text, "locked" in said[0].text)
        assertTrue(said[1].text, "Approve at the computer" in said[1].text)
        assertNeverLeaked(*said.toTypedArray())
    }

    @Test
    fun `already answered is an ordinary outcome`() {
        val sudo = devices()
        answer(409, """{"error":"gone"}""")
        val said = messages { assertTrue(sudo.approve(SudoAsk(id = "a"))) }
        assertEquals("Already answered somewhere else", said.single().text)
        assertFalse(said.single().isError)
    }

    // ------------------------------------------------------------------ the device list

    @Test
    fun `a device list without this phone drops the key`() = runBlocking {
        val sudo = devices()
        answer(200, vaultJson("kAh4p4rMoMDH"))
        sudo.refresh()
        assertNull(slot.value)
        assertEquals(SUDO_LINK_REMOVED, sudo.state.value.dropped)
    }

    @Test
    fun `a list asked for before this phone was linked is not believed`() = runBlocking {
        clock = 500 // before linkedAt = 1000
        val sudo = devices()
        answer(200, vaultJson("kAh4p4rMoMDH"))
        sudo.refresh()
        assertNotNull(slot.value)
        assertNotNull(sudo.state.value.link)
    }

    @Test
    fun `pairing another bridge leaves the link unused, not sent`() = runBlocking {
        val sudo = devices()
        activeConfig = BridgeConfig("https://another.example/".toHttpUrl(), "t".repeat(43))
        sudo.originChanged()
        assertNull(sudo.state.value.link)
        assertEquals(deviceId, sudo.state.value.otherBridge?.deviceId)
        messages { assertFalse(sudo.approve(SudoAsk(id = "a"))) }
        assertEquals(0, server.requestCount)
    }

    // ------------------------------------------------------------------ linking and forgetting

    @Test
    fun `claiming a code stores the key sealed, and logs neither`() = runBlocking {
        val sudo = devices(held = null)
        answer(
            201,
            """{"device":{"id":"$deviceId","kind":"phone","label":"Pixel 8","createdAt":1,"lastUsedAt":null},"key":"$key"}""",
        )
        val result = sudo.claim(" q73c-ba6v ", "Pixel 8\nInjected")
        assertTrue(result.toString(), result is SudoClaimResult.Linked)
        val sent = taken()
        assertEquals("/api/sudo/devices/claim", sent.url.encodedPath)
        val body = sent.body!!.utf8()
        assertTrue(body, "\"code\":\"q73cba6v\"" in body)
        assertTrue(body, "\"label\":\"Pixel 8 Injected\"" in body)
        assertNull(sent.headers[SUDO_DEVICE_HEADER])

        assertEquals(deviceId, sudo.state.value.link?.deviceId)
        assertEquals("$deviceId.$key", SudoDeviceKey.fromStored(sealer.open(slot.value!!)!!)?.headerValue())
        assertNeverLeaked(result, sudo.state.value)
    }

    @Test
    fun `a wrong code, and the fifth, say what to do`() = runBlocking {
        val sudo = devices(held = null)
        answer(403, """{"error":"that code is wrong or has expired"}""")
        val wrong = sudo.claim("Q73CBA6V", "p") as SudoClaimResult.Refused
        assertEquals("that code is wrong or has expired", wrong.message)
        assertFalse(wrong.locked)
        answer(403, """{"error":"too many wrong codes: start linking again on the computer","locked":true}""")
        assertTrue((sudo.claim("Q73CBA6V", "p") as SudoClaimResult.Refused).locked)
        assertNull(slot.value)
        assertTrue(sudo.claim("short", "p") is SudoClaimResult.Refused)
        assertEquals(2, server.requestCount)
        assertNeverLeaked()
    }

    @Test
    fun `an answer that will not decode does not log what it said`() = runBlocking {
        val sudo = devices(held = null)
        answer(201, """{"device":"garbled","key":"$key"}""")
        val result = sudo.claim("Q73CBA6V", "p")
        assertTrue(result is SudoClaimResult.Refused)
        assertNull(slot.value)
        assertNeverLeaked(result)
    }

    @Test
    fun `forget tells the computer, then deletes the key here`() = runBlocking {
        val sudo = devices()
        answer(200, """{"ok":true}""")
        val said = sudo.forget()
        val sent = taken()
        assertEquals("DELETE", sent.method)
        assertEquals("/api/sudo/devices/$deviceId", sent.url.encodedPath)
        assertNull("forgetting needs no key", sent.headers[SUDO_DEVICE_HEADER])
        assertEquals("Forgotten on this phone and on the computer", said)
        assertNull(slot.value)
        assertNull(sudo.state.value.link)
        assertNull(sudo.state.value.dropped)
    }

    @Test
    fun `forget deletes the key here even when the computer cannot be told`() = runBlocking {
        val sudo = devices()
        answer(500, """{"error":"boom"}""")
        val said = sudo.forget()
        assertNull(slot.value)
        assertTrue(said, "forget “Pixel 8” in Settings › Sudo there too" in said)
    }
}

/** The slot in memory, so a test can read exactly what would be on disk. */
private class MemorySlot : SecureSlot {
    var value: String? = null
    override fun read(): String? = value
    override fun write(value: String?) {
        this.value = value
    }
}

/** AES-256-GCM with a key in memory: the AndroidKeyStore cipher's shape, on the JVM. */
private class AesSealer : Sealer {
    private val secret = KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()

    override fun seal(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()))
    }

    override fun open(sealed: String): String? = runCatching {
        val packed = Base64.getDecoder().decode(sealed)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, packed.copyOfRange(0, 12))) }
        String(cipher.doFinal(packed.copyOfRange(12, packed.size)))
    }.getOrNull()
}
