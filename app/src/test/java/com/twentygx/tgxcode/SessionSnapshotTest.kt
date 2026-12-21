package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.Overview
import com.twentygx.tgxcode.data.model.SessionSummary
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.net.BridgeClients
import com.twentygx.tgxcode.data.net.BridgeConfig
import com.twentygx.tgxcode.data.net.BridgeSse
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.FileSnapshotPersistence
import com.twentygx.tgxcode.data.repo.SessionSnapshot
import com.twentygx.tgxcode.data.repo.SnapshotKeeper
import com.twentygx.tgxcode.data.repo.SnapshotPersistence
import com.twentygx.tgxcode.data.repo.SnapshotRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The cold-start cache: what is saved, whose it is, and that it never outranks the
 * bridge.
 *
 * The two failures that matter here are both quiet. A snapshot shown under the wrong
 * bridge paints someone else's sessions; a seed that lands after the network's answer
 * paints the old list over the new one and nothing corrects it until the list changes
 * again. And a cached ask with live buttons answers a request that may be long gone.
 */
class SessionSnapshotTest {

    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var sessionsBody = """{"sessions":[{"sessionId":"fresh","title":"From the bridge"}]}"""
    @Volatile private var overviewBody = """{"at":2,"ready":true,"sessions":[{"sessionId":"fresh","reason":"here"}]}"""

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    // ------------------------------------------------------------------ the rules

    @Test
    fun `a snapshot round-trips under its own origin`() {
        val snapshot = SessionSnapshot(ORIGIN, 1_000L, cachedSessions, plainBoard)

        val back = checkNotNull(SnapshotRules.decode(SnapshotRules.encode(snapshot), ORIGIN))

        assertEquals(snapshot, back)
    }

    @Test
    fun `a snapshot from another bridge is no snapshot`() {
        val text = SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_000L, cachedSessions, plainBoard))

        assertNull(SnapshotRules.decode(text, "https://other.example.ts.net"))
        assertNull("another port is another bridge", SnapshotRules.decode(text, "$ORIGIN:8443"))
        assertNull("http is not https", SnapshotRules.decode(text, ORIGIN.replace("https", "http")))
        assertNull("not paired at all", SnapshotRules.decode(text, null))
    }

    @Test
    fun `a trailing slash or a capital is the same bridge`() {
        val text = SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_000L, cachedSessions, plainBoard))

        assertNotNull(SnapshotRules.decode(text, "$ORIGIN/"))
        assertNotNull(SnapshotRules.decode(text, ORIGIN.uppercase()))
    }

    @Test
    fun `garbage, a half-written file or another version reads as nothing`() {
        val good = SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_000L, cachedSessions, plainBoard))

        assertNull(SnapshotRules.decode("", ORIGIN))
        assertNull(SnapshotRules.decode(good.take(good.length / 2), ORIGIN))
        assertTrue("the version is always written", "\"version\":1" in good)
        assertNull(SnapshotRules.decode(good.replace("\"version\":1", "\"version\":99"), ORIGIN))
    }

    @Test
    fun `asks are taken out of the board on the way to disk`() {
        val text = SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_000L, cachedSessions, askingBoard))

        assertFalse("no ask is written at all", "requestId" in text)
        val board = checkNotNull(SnapshotRules.decode(text, ORIGIN)?.board)
        assertTrue(board.sessions.all { it.ask == null && it.askFor == null })
        assertEquals("the badge counts asks, and there are none", 0, board.waiting)
        // The cards themselves stay: an error card is still worth seeing.
        assertEquals(listOf("s1", "s2", "s3"), board.sessions.map { it.sessionId })
    }

    @Test
    fun `asks written by a careless build are still taken out on the way back`() {
        val raw = AppJson.encodeToString(
            SessionSnapshot.serializer(),
            SessionSnapshot(ORIGIN, 1_000L, cachedSessions, askingBoard),
        )
        assertTrue("precondition: the ask is on disk", "requestId" in raw)

        val board = checkNotNull(SnapshotRules.decode(raw, ORIGIN)?.board)

        assertTrue(board.sessions.all { it.ask == null })
    }

    @Test
    fun `the cached line says how old it is`() {
        assertEquals(
            "Showing cached sessions · updated 5m ago",
            SnapshotRules.cachedLine(savedAt = 0L + 1, now = 5 * 60_000L + 1),
        )
    }

    // ------------------------------------------------------------------ the repository

    @Test
    fun `a seed paints at once, read-only, and says it is cached`() = harness { repo ->
        assertTrue(repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, askingBoard)))

        assertEquals(cachedSessions, repo.sessions.value)
        assertEquals(1_234L, repo.cachedAt.value)
        val board = checkNotNull(repo.board.value)
        assertTrue("a seed strips asks even if handed one", board.sessions.all { it.ask == null })
        assertEquals(0, board.waiting)
        assertNull("nothing to save until the bridge speaks", repo.freshData.first())
    }

    @Test
    fun `fresh data replaces the cache wholesale and takes the line down`() = harness { repo ->
        repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard))

        repo.loadSessions()
        assertEquals(listOf("fresh"), repo.sessions.value.map { it.sessionId })
        assertEquals("the board is still the cache", 1_234L, repo.cachedAt.value)

        repo.refreshBoard()
        assertEquals(listOf("fresh"), repo.board.value?.sessions?.map { it.sessionId })
        assertNull(repo.cachedAt.value)
        assertNotNull(repo.freshData.first())
    }

    /**
     * The dedupe in `publishBoard` would otherwise eat this: a fresh board equal to the
     * cached one (asks aside, `at` aside) is "nothing new", and the cached line would
     * stay up for as long as the board stayed quiet.
     */
    @Test
    fun `a fresh board equal to the cache still counts as fresh`() = harness { repo ->
        overviewBody = """{"at":9,"ready":true,"sessions":[{"sessionId":"s1","reason":"here"}]}"""
        val same = AppJson.decodeFromString(Overview.serializer(), overviewBody).copy(at = 1)
        repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, same))

        repo.refreshBoard()
        repo.loadSessions()

        assertNull(repo.cachedAt.value)
        assertEquals("replaced, not deduped against the cache", 9L, repo.board.value?.at)
    }

    @Test
    fun `fresh beats cached when the network answers first`() = harness { repo ->
        repo.loadSessions()
        repo.refreshBoard()

        assertFalse(repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard)))

        assertEquals(listOf("fresh"), repo.sessions.value.map { it.sessionId })
        assertEquals(listOf("fresh"), repo.board.value?.sessions?.map { it.sessionId })
        assertNull(repo.cachedAt.value)
    }

    @Test
    fun `a half that is already fresh is kept and the other half is seeded`() = harness { repo ->
        repo.loadSessions()

        assertTrue(repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard)))

        assertEquals("fresh sessions stay", listOf("fresh"), repo.sessions.value.map { it.sessionId })
        assertEquals("the board is cached", plainBoard.sessions, repo.board.value?.sessions)
        assertEquals(1_234L, repo.cachedAt.value)
    }

    /**
     * The same ordering, raced for real on several threads. Whichever gets the monitor
     * first, the network's list is what is left standing.
     */
    @Test
    fun `fresh beats cached under a real race`() = harness { repo ->
        repeat(50) {
            repo.dropData()
            listOf(
                scope.async { repo.loadSessions() },
                scope.async { repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, null)) },
            ).awaitAll()
            assertEquals(listOf("fresh"), repo.sessions.value.map { it.sessionId })
        }
    }

    @Test
    fun `dropping the data forgets the cache too`() = harness { repo ->
        repo.seed(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard))

        repo.dropData()

        assertEquals(emptyList<SessionSummary>(), repo.sessions.value)
        assertNull(repo.board.value)
        assertNull(repo.cachedAt.value)
    }

    // ------------------------------------------------------------------ the keeper

    @Test
    fun `the keeper seeds on start and saves what the bridge sends`() = harness { repo ->
        val disk = MemoryPersistence(SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard)))
        SnapshotKeeper(repo, disk, MutableStateFlow(ORIGIN), scope, clock = { 5_000L }, throttleMillis = 0).start()

        withTimeout(5_000) { repo.cachedAt.first { it == 1_234L } }
        assertEquals(cachedSessions, repo.sessions.value)

        repo.loadSessions()
        repo.refreshBoard()

        val saved = withTimeout(5_000) {
            disk.writes.first { it != null && "fresh" in it }
        }
        val back = checkNotNull(SnapshotRules.decode(saved, ORIGIN))
        assertEquals(5_000L, back.savedAt)
        assertEquals(listOf("fresh"), back.sessions.map { it.sessionId })
    }

    @Test
    fun `the keeper does not paint another bridge's snapshot`() = harness { repo ->
        val disk = MemoryPersistence(SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard)))
        val origins = MutableStateFlow<String?>("https://other.example.ts.net")
        SnapshotKeeper(repo, disk, origins, scope, throttleMillis = 0).start()

        withTimeout(5_000) { disk.reads.first { it > 0 } }
        delay(200) // the seed, had there been one, follows the read directly
        assertNull(repo.cachedAt.value)
        assertEquals(emptyList<SessionSummary>(), repo.sessions.value)
    }

    @Test
    fun `re-pairing drops the old bridge's sessions, and forgetting deletes the file`() = harness { repo ->
        val disk = MemoryPersistence(SnapshotRules.encode(SessionSnapshot(ORIGIN, 1_234L, cachedSessions, plainBoard)))
        val origins = MutableStateFlow<String?>(ORIGIN)
        SnapshotKeeper(repo, disk, origins, scope, throttleMillis = 0).start()
        withTimeout(5_000) { repo.cachedAt.first { it != null } }

        origins.value = "https://other.example.ts.net"
        withTimeout(5_000) { repo.sessions.first { it.isEmpty() } }
        assertNull(repo.board.value)

        origins.value = null
        withTimeout(5_000) { disk.writes.first { it == null } }
    }

    @Test
    fun `the file is replaced whole and deleted cleanly`() {
        val file = java.io.File(tmp.root, "snapshot/sessions.json")
        val disk = FileSnapshotPersistence(file)
        assertNull(disk.read())

        disk.write("one")
        disk.write("two")
        assertEquals("two", disk.read())
        assertFalse("no temp file left behind", java.io.File(file.parentFile, "sessions.json.tmp").exists())

        disk.delete()
        assertNull(disk.read())
    }

    // ------------------------------------------------------------------ harness

    private class MemoryPersistence(initial: String?) : SnapshotPersistence {
        val writes = MutableStateFlow(initial)
        val reads = MutableStateFlow(0)
        override fun read(): String? = writes.value.also { reads.value++ }
        override fun write(text: String) { writes.value = text }
        override fun delete() { writes.value = null }
    }

    private fun harness(body: suspend (BridgeRepository) -> Unit) = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val ok = { json: String ->
                    MockResponse.Builder().code(200).setHeader("Content-Type", "application/json").body(json).build()
                }
                return when (request.url.encodedPath) {
                    "/api/sessions" -> ok(sessionsBody)
                    "/api/overview" -> ok(overviewBody)
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        val config = BridgeConfig(server.url("/"), "t".repeat(43))
        val clients = BridgeClients({ config.token })
        val repo = BridgeRepository(
            api = BridgeApi(clients) { config },
            sse = BridgeSse(clients) { config },
            scope = scope,
        )
        body(repo)
    }

    private companion object {
        const val ORIGIN = "https://bridge.example.ts.net"

        val cachedSessions = listOf(
            SessionSummary(sessionId = "s1", title = "Cached one"),
            SessionSummary(sessionId = "s2", title = "Cached two"),
        )

        val plainBoard: Overview = AppJson.decodeFromString(
            Overview.serializer(),
            """{"at":1,"ready":true,"sessions":[{"sessionId":"s1","reason":"error"}]}""",
        )

        val askingBoard: Overview = AppJson.decodeFromString(
            Overview.serializer(),
            """{"at":1,"ready":true,"waiting":2,"sessions":[
                {"sessionId":"s1","reason":"ask","askFor":"you",
                 "ask":{"requestId":"r1","kind":"tool","tool":"Bash","input":{"command":"rm -rf build"}}},
                {"sessionId":"s2","reason":"ask","askFor":"orchestrator",
                 "ask":{"requestId":"r2","kind":"plan","tool":"ExitPlanMode","input":{"plan":"x"}}},
                {"sessionId":"s3","reason":"error"}]}""",
        )
    }
}
