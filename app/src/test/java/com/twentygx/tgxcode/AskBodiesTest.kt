package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.Ask
import com.twentygx.tgxcode.data.model.Decision
import com.twentygx.tgxcode.data.model.PermissionRequestBody
import com.twentygx.tgxcode.data.model.offersAllowForSession
import com.twentygx.tgxcode.data.model.toolBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskBodiesTest {

    private fun ask(decisions: String? = null): Ask = AppJson.decodeFromString(
        Ask.serializer(),
        """{"requestId":"r1","kind":"tool","tool":"exec_command"${decisions?.let { ""","decisions":$it""" } ?: ""}}""",
    )

    private val codex = """[
      {"id":"accept","label":"Allow","behavior":"allow","scope":"once"},
      {"id":"acceptForSession","label":"Allow for session","behavior":"allow","scope":"session"},
      {"id":"cancel","label":"Cancel","behavior":"deny","scope":"once","endsTurn":true},
      {"id":"decline","label":"Decline","behavior":"deny","scope":"once"}
    ]"""

    private val noSession = """[
      {"id":"accept","behavior":"allow","scope":"once"},
      {"id":"acceptWithExecpolicyAmendment","behavior":"allow","scope":"always"},
      {"id":"cancel","behavior":"deny","endsTurn":true}
    ]"""

    @Test
    fun `an ask with no list is answered by decision alone`() {
        val a = ask()
        assertEquals(PermissionRequestBody("r1", "allow"), a.toolBody(Decision.ALLOW))
        assertEquals(PermissionRequestBody("r1", "allow-always"), a.toolBody(Decision.ALLOW_ALWAYS))
        assertEquals(PermissionRequestBody("r1", "deny"), a.toolBody(Decision.DENY))
        assertTrue(a.offersAllowForSession)
    }

    @Test
    fun `an ask with a list is answered by choice, with the decision beside it`() {
        val a = ask(codex)
        assertEquals("accept", a.toolBody(Decision.ALLOW)?.choice)
        assertEquals("allow", a.toolBody(Decision.ALLOW)?.decision)
        assertEquals("acceptForSession", a.toolBody(Decision.ALLOW_ALWAYS)?.choice)
        assertEquals("allow-always", a.toolBody(Decision.ALLOW_ALWAYS)?.decision)
        // The deny that does not end the turn, not the first one listed.
        assertEquals("decline", a.toolBody(Decision.DENY)?.choice)
    }

    @Test
    fun `deny falls back to the turn-ending entry when it is the only one`() {
        assertEquals("cancel", ask(noSession).toolBody(Decision.DENY)?.choice)
    }

    @Test
    fun `the session button is offered only when the list has a session-scoped allow`() {
        assertTrue(ask(codex).offersAllowForSession)
        assertFalse(ask(noSession).offersAllowForSession)
        // A scope of "always" outlives the session and is not the everyday allow.
        assertNull(ask(noSession).toolBody(Decision.ALLOW_ALWAYS))
    }

    @Test
    fun `feedback rides only on a deny, trimmed, and blank means none`() {
        val a = ask()
        assertEquals("use Edit", a.toolBody(Decision.DENY, "  use Edit \n")?.feedback)
        assertNull(a.toolBody(Decision.DENY, "   ")?.feedback)
        assertNull(a.toolBody(Decision.ALLOW, "ignored")?.feedback)
        assertEquals("decline", ask(codex).toolBody(Decision.DENY, "x")?.choice)
        assertEquals("x", ask(codex).toolBody(Decision.DENY, "x")?.feedback)
    }

    @Test
    fun `the body goes out as the bridge reads it`() {
        val json = AppJson.encodeToString(
            PermissionRequestBody.serializer(),
            ask(codex).toolBody(Decision.DENY, "use Edit")!!,
        )
        assertEquals(
            """{"requestId":"r1","decision":"deny","choice":"decline","feedback":"use Edit"}""",
            json,
        )
        // No list and no note: neither key is sent.
        assertEquals(
            """{"requestId":"r1","decision":"deny"}""",
            AppJson.encodeToString(PermissionRequestBody.serializer(), ask().toolBody(Decision.DENY)!!),
        )
    }
}
