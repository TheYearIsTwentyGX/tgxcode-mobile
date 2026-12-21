package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.SearchResponse
import com.twentygx.tgxcode.data.model.earlierStartFor
import com.twentygx.tgxcode.data.model.TurnMark
import com.twentygx.tgxcode.data.settings.RecentSearches
import com.twentygx.tgxcode.ui.search.SearchRequest
import com.twentygx.tgxcode.ui.search.SearchState
import com.twentygx.tgxcode.ui.search.hitLabel
import com.twentygx.tgxcode.ui.search.searchNotes
import com.twentygx.tgxcode.ui.search.searchStates
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchTest {

    /** The shape `docs/api.md` gives for `GET /api/search`, with one extra field it does not. */
    private val sample = """
        {"query":"retry backoff","terms":["retry","backoff"],"kinds":["user","assistant"],
         "sessions":[
           {"sessionId":"s1","runtime":"claude","agent":{"name":"Claude","product":"claude-code"},
            "title":"Fix flaky upload","projectName":"tgxcode","cwd":"/w/tgxcode","projectCwd":"/w/tgxcode",
            "mtimeMs":1766300000000,"test":false,"turns":12,"hitCount":3,"more":1,
            "hits":[
              {"turnId":"u-7","turnOffset":4096,"turnNo":3,"eventId":"u-7","kind":"user",
               "ts":"2026-12-20T10:00:00.000Z",
               "segments":[{"text":"… add a ","hit":false},{"text":"retry","hit":true},
                           {"text":" with ","hit":false},{"text":"backoff","hit":true},{"text":" …","hit":false}]},
              {"turnId":null,"turnOffset":0,"turnNo":0,"eventId":"a-1:text:2","kind":"assistant","ts":null,
               "segments":[{"text":"<b>Backoff</b> and retry","hit":false}]}
            ],"somethingNew":true}
         ],
         "matched":2,"truncated":true,"pending":3,"elapsedMs":41}
    """

    private val response = AppJson.decodeFromString(SearchResponse.serializer(), sample)

    @Test
    fun `the documented payload decodes`() {
        assertEquals("retry backoff", response.query)
        assertEquals(listOf("retry", "backoff"), response.terms)
        val session = response.sessions.single()
        assertEquals("Fix flaky upload", session.displayTitle)
        assertEquals("Claude", session.agent?.name)
        assertEquals(3, session.hitCount)
        assertEquals(1, session.more)
        assertEquals(2, session.hits.size)
        assertTrue(response.truncated)
        assertEquals(3, response.pending)
        assertEquals(41, response.elapsedMs)
    }

    @Test
    fun `a hit keeps its segments and its jump target`() {
        val hit = response.sessions.single().hits[0]
        assertEquals(listOf(false, true, false, true, false), hit.segments.map { it.hit })
        assertEquals("retry", hit.segments[1].text)
        val anchor = hit.anchor()
        assertEquals("u-7", anchor.id)
        assertEquals(4096L, anchor.offset)
        assertEquals("u-7", anchor.turnId)
    }

    @Test
    fun `text before the first message has no turn`() {
        val hit = response.sessions.single().hits[1]
        assertNull(hit.turnId)
        assertEquals(0L, hit.turnOffset)
        // Markup in a snippet stays what it is: text.
        assertEquals("<b>Backoff</b> and retry", hit.segments.single().text)
    }

    @Test
    fun `a bare session still decodes, from a bridge that sends less`() {
        val bare = AppJson.decodeFromString(
            SearchResponse.serializer(),
            """{"sessions":[{"sessionId":"x","title":null,"hits":[{"eventId":"e"}]}]}""",
        )
        val session = bare.sessions.single()
        assertEquals("Untitled session", session.displayTitle)
        assertNull(session.agent)
        assertEquals("e", session.hits.single().eventId)
        assertEquals(0, bare.pending)
    }

    @Test
    fun `a hit is labelled by who spoke`() {
        val session = response.sessions.single()
        assertEquals("You · turn 3", hitLabel(session, session.hits[0]))
        assertEquals("Claude", hitLabel(session, session.hits[1]))
        val codex = session.copy(agent = com.twentygx.tgxcode.data.model.SearchAgent("Codex", "codex"))
        assertEquals("Codex", hitLabel(codex, session.hits[1]))
    }

    @Test
    fun `a partial answer says so`() {
        val notes = searchNotes(response)
        assertEquals(2, notes.size)
        assertTrue(notes[0].contains("1 of 2"))
        assertTrue(notes[1].contains("3 sessions"))
        assertTrue(searchNotes(response.copy(truncated = false, pending = 0)).isEmpty())
    }

    @Test
    fun `a hit above the window loads from its turn`() {
        val turns = listOf(TurnMark(id = "u-1", offset = 0), TurnMark(id = "u-7", offset = 4096), TurnMark(id = "u-9", offset = 9000))
        val anchor = response.sessions.single().hits[0].anchor()
        assertEquals(4096L, earlierStartFor(anchor, turns, windowStart = 9000))
        // Already in the window: nothing to load.
        assertNull(earlierStartFor(anchor, turns, windowStart = 4096))
    }

    // ---------------------------------------------------------------- debounce

    private fun ok(q: String) = ApiResult.Ok(
        if (q == "none") SearchResponse(query = q) else response.copy(query = q),
    )

    @Test
    fun `typing is one request after the pause`() = runTest {
        val asked = mutableListOf<String>()
        val requests = MutableSharedFlow<SearchRequest>()
        val states = mutableListOf<SearchState>()
        val job = launch { searchStates(requests) { asked += it; ok(it) }.toList(states) }
        runCurrent()
        requests.emit(SearchRequest("r"))
        advanceTimeBy(100)
        requests.emit(SearchRequest("re"))
        advanceTimeBy(100)
        requests.emit(SearchRequest("retry"))
        advanceTimeBy(299)
        assertTrue(asked.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("retry"), asked)
        assertTrue(states.last() is SearchState.Results)
        job.cancel()
    }

    @Test
    fun `a newer query cancels the one in flight`() = runTest {
        val finished = mutableListOf<String>()
        val requests = MutableSharedFlow<SearchRequest>()
        val states = mutableListOf<SearchState>()
        val job = launch {
            searchStates(requests) { q ->
                delay(1000)
                finished += q
                ok(q)
            }.toList(states)
        }
        runCurrent()
        requests.emit(SearchRequest("first"))
        advanceTimeBy(400)
        requests.emit(SearchRequest("second"))
        advanceTimeBy(5000)
        runCurrent()
        assertEquals(listOf("second"), finished)
        assertEquals("second", (states.last() as SearchState.Results).response.query)
        job.cancel()
    }

    @Test
    fun `an empty answer, a failure and a cleared field each have a state`() = runTest {
        val requests = MutableSharedFlow<SearchRequest>()
        val states = mutableListOf<SearchState>()
        val job = launch {
            searchStates(requests) { q ->
                if (q == "boom") ApiResult.Http(400, "q is required") else ok(q)
            }.toList(states)
        }
        runCurrent()
        requests.emit(SearchRequest("none"))
        advanceTimeBy(301)
        assertEquals(SearchState.Empty("none"), states.last())
        requests.emit(SearchRequest("boom"))
        advanceTimeBy(301)
        assertEquals(SearchState.Failed("q is required"), states.last())
        // Trying again is the same words with a new nonce, so it is not swallowed.
        states.clear()
        requests.emit(SearchRequest("boom", nonce = 1))
        advanceTimeBy(301)
        assertTrue(states.first() is SearchState.Loading)
        // Clearing answers without the pause.
        requests.emit(SearchRequest("  "))
        runCurrent()
        assertEquals(SearchState.Idle, states.last())
        job.cancel()
    }

    // ---------------------------------------------------------------- recent

    @Test
    fun `recent searches are newest first, once each, ten at most`() {
        var list = emptyList<String>()
        for (i in 1..12) list = RecentSearches.push(list, "q$i")
        assertEquals(10, list.size)
        assertEquals("q12", list.first())
        assertFalse("q1" in list)
        list = RecentSearches.push(list, "  Q5 ")
        assertEquals("Q5", list.first())
        assertEquals(1, list.count { it.equals("q5", ignoreCase = true) })
        assertEquals(list, RecentSearches.push(list, "   "))
    }

    @Test
    fun `a recent search can be removed and the list survives storage`() {
        val list = RecentSearches.push(RecentSearches.push(emptyList(), "a \"b c\""), "d")
        assertEquals(list, RecentSearches.decode(RecentSearches.encode(list)))
        assertEquals(listOf("d"), RecentSearches.remove(list, "a \"b c\""))
        assertTrue(RecentSearches.decode("not json").isEmpty())
        assertTrue(RecentSearches.decode(null).isEmpty())
    }
}
