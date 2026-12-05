package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.net.BridgeClients
import com.twentygx.tgxcode.data.net.BridgeConfig
import com.twentygx.tgxcode.data.preview.PREVIEW_OFF_MESSAGE
import com.twentygx.tgxcode.data.preview.PreviewFlow
import com.twentygx.tgxcode.data.preview.PreviewStep
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit

/** The ticket flow, through the real [BridgeApi] against a mock bridge. */
class PreviewTicketTest {

    private val token = "t".repeat(43)
    private val secret = "fake-ticket-Zm9vYmFyYmF6cXV4"
    private val root = "https://5173.tgxcode.com/"
    private val enter = "${root}__tgx/enter?t=$secret"
    private val server = MockWebServer()
    private val logged: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private var now = 1_000_000L
    private lateinit var api: BridgeApi
    private lateinit var flow: PreviewFlow

    @Before
    fun setUp() {
        server.start()
        val config = BridgeConfig(server.url("/"), token)
        val clients = BridgeClients({ config.token })
        api = BridgeApi(clients) { config }
        flow = PreviewFlow(5173, "sess-1", api::previewTicket, clock = { now })
        Tgx.tap = { logged += it }
    }

    @After
    fun tearDown() {
        Tgx.tap = null
        server.close()
    }

    private fun answer(code: Int, json: String) = server.enqueue(
        MockResponse.Builder().code(code)
            .setHeader("Content-Type", "application/json")
            .body(json)
            .build(),
    )

    private fun ticket(url: String = enter) =
        answer(200, """{"port":5173,"ticket":"$secret","url":"$url","expiresAt":1787000000000}""")

    private fun load(step: PreviewStep?) = (step as PreviewStep.Load).url
    private fun fail(step: PreviewStep?) = (step as PreviewStep.Fail).problem

    private fun assertNeverLogged() {
        synchronized(logged) {
            for (line in logged) assertFalse("ticket in a log line: $line", secret in line)
        }
    }

    @Test
    fun `a ticket is asked for with the normal auth, and its url is what loads`() = runBlocking {
        ticket()
        val step = flow.open()
        assertEquals(enter, load(step))
        assertEquals(root, flow.origin.toString())

        val sent = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", sent.method)
        assertEquals("/api/preview/proxy/ticket", sent.url.encodedPath)
        assertNull(sent.url.query)
        assertEquals("""{"port":5173,"sessionId":"sess-1"}""", sent.body!!.utf8())
        assertEquals("Bearer $token", sent.headers["Authorization"])
        assertEquals("1", sent.headers["X-TGXCode-Client"])
        // The WebView is given the ticket's url, and the token is no part of it.
        assertFalse(token in load(step))
        assertFalse(secret in step.toString())
        assertNeverLogged()
    }

    @Test
    fun `an address that is not this port's, or not https, is not opened`() = runBlocking {
        for (url in listOf(
            "http://5173.tgxcode.com/__tgx/enter?t=$secret",
            "https://5174.tgxcode.com/__tgx/enter?t=$secret",
            "https://tgxcode.com/__tgx/enter?t=$secret",
            "not a url",
        )) {
            ticket(url)
            assertTrue(url, flow.open() is PreviewStep.Fail)
        }
        assertNeverLogged()
    }

    @Test
    fun `access turned off says where to turn it on`() = runBlocking {
        answer(403, """{"error":"opening dev servers from the phone is turned off","off":true}""")
        assertEquals(PREVIEW_OFF_MESSAGE, fail(flow.open()).title)
        assertEquals(
            "Phone access is off — turn it on in Settings → Browser preview at your desk",
            PREVIEW_OFF_MESSAGE,
        )
    }

    @Test
    fun `another 403 is not called turned off`() = runBlocking {
        answer(403, """{"error":"not available remotely","remote":true}""")
        val problem = fail(flow.open())
        assertEquals("Couldn't open :5173", problem.title)
        assertEquals("not available remotely", problem.detail)
    }

    @Test
    fun `a port that is gone, and a bridge with no hostname, say so`() = runBlocking {
        answer(404, """{"error":"port 5173 is not a dev server"}""")
        assertEquals("Nothing to open on :5173", fail(flow.open()).title)
        answer(503, """{"error":"no proxy hostname is configured"}""")
        assertEquals("no proxy hostname is configured", fail(flow.open()).detail)
    }

    @Test
    fun `an unreadable answer is a failure that logs nothing of it`() = runBlocking {
        answer(200, """{"ticket":"$secret","url":{"broken":"$secret"}""")
        val problem = fail(flow.open())
        assertFalse(secret in problem.toString())
        assertNeverLogged()
    }

    @Test
    fun `a 401 gets a new ticket and goes back to the page`() = runBlocking {
        ticket()
        flow.open()
        // The first ticket's redirect lands on the root, with nowhere else to go.
        assertNull(flow.takeReturn(root))

        ticket()
        assertEquals(enter, load(flow.onHttpError(401, "${root}settings?tab=2")))
        assertNull(flow.takeReturn(enter))
        assertEquals("${root}settings?tab=2", flow.takeReturn(root))
        // Taken once: going to the root afterwards is going to the root.
        assertNull(flow.takeReturn(root))
        assertEquals(2, server.requestCount)
        assertNeverLogged()
    }

    @Test
    fun `a page that still answers 401 is left alone`() = runBlocking {
        ticket()
        assertNotNull(flow.onHttpError(401, "${root}admin"))
        assertNull(flow.onHttpError(401, "${root}admin"))
        assertEquals(1, server.requestCount)
        // Much later it is a cookie that ran out, and worth another.
        now += PreviewFlow.RETRY_WINDOW_MILLIS
        ticket()
        assertNotNull(flow.onHttpError(401, "${root}admin"))
    }

    @Test
    fun `automatic tickets run out however many pages answer 401`() = runBlocking {
        repeat(PreviewFlow.MAX_RETRIES) {
            ticket()
            assertNotNull(flow.onHttpError(401, "${root}p$it"))
        }
        assertNull(flow.onHttpError(401, "${root}another"))
        assertEquals(PreviewFlow.MAX_RETRIES, server.requestCount)
    }

    @Test
    fun `a refused ticket url is replaced once, keeping where it was going`() = runBlocking {
        ticket()
        flow.open("${root}docs")
        ticket()
        assertNotNull(flow.onHttpError(401, enter))
        // Refused again, so no redirect came: the destination is still wanted, and
        // asking a third time would only go round.
        assertNull(flow.onHttpError(401, enter))
        assertEquals("${root}docs", flow.takeReturn(root))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a failed re-ticket does not use up the retry`() = runBlocking {
        answer(503, """{"error":"nope"}""")
        assertTrue(flow.onHttpError(401, "${root}a") is PreviewStep.Fail)
        ticket()
        assertTrue(flow.onHttpError(401, "${root}a") is PreviewStep.Load)
    }

    @Test
    fun `a 403 or 404 is the proxy's only if a ticket is refused too`() = runBlocking {
        ticket()
        assertNull(flow.onHttpError(404, "${root}missing"))
        ticket()
        assertNull(flow.onHttpError(403, "${root}forbidden"))
        answer(403, """{"error":"off","off":true}""")
        assertEquals(PREVIEW_OFF_MESSAGE, fail(flow.onHttpError(403, "${root}x")).title)
        answer(404, """{"error":"gone"}""")
        assertEquals("Nothing to open on :5173", fail(flow.onHttpError(404, "${root}x")).title)
    }

    @Test
    fun `other statuses ask for nothing`() = runBlocking {
        assertNull(flow.onHttpError(500, root))
        assertNull(flow.onHttpError(502, root))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a return target on another origin is dropped`() = runBlocking {
        ticket()
        flow.open("https://example.com/x")
        assertNull(flow.takeReturn(root))
    }

    @Test
    fun `an unreachable page names the host and the DNS record`() {
        val restored = PreviewFlow(5173, "s", api::previewTicket, origin = root.toHttpUrl())
        val problem = restored.unreachable("net::ERR_NAME_NOT_RESOLVED")
        assertEquals("Can't reach 5173.tgxcode.com", problem.title)
        assertTrue("wildcard DNS" in problem.detail!!)
    }
}
