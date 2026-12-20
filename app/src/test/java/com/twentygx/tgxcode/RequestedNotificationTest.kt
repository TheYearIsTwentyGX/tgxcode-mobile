package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.model.SubscribeRequest
import com.twentygx.tgxcode.data.net.SseCodec
import com.twentygx.tgxcode.service.RequestedNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestedNotificationTest {

    private val fallbacks = RequestedNotifier.Fallbacks("Requested notification", "Open the session to read it.")

    private fun decode(json: String) =
        (SseCodec.decode("notification", json) as StreamEvent.NotificationFiled).row

    private fun plan(row: NotificationRow, sessionTitle: String? = "Training run") =
        RequestedNotifier.plan(row, sessionTitle, fallbacks)

    @Test
    fun `a requested row decodes off the stream and becomes the agent's words`() {
        val row = decode(
            """{"id":"1786-a1b2","at":1786,"type":"requested","sessionId":"s1","title":"Training done",
               "project":"ml","summary":"Loss 0.12 after 40 epochs","loud":true,"notify":"always",
               "routed":null,"read":false,"unread":2}""",
        )
        val post = plan(row)!!
        assertEquals("Training done", post.title)
        assertEquals("Loss 0.12 after 40 epochs", post.text)
        assertEquals("s1", post.sessionId)
    }

    @Test
    fun `every other row type is left to behave as before`() {
        for (type in listOf("permission", "finished", "failed", "stalled", "external", "something-new", null)) {
            assertNull(type, plan(NotificationRow(id = "n", type = type, sessionId = "s1", title = "T", summary = "S")))
        }
    }

    @Test
    fun `each row gets a notification of its own`() {
        val a = plan(NotificationRow(id = "n1", type = "requested", sessionId = "s1", title = "T", summary = "S"))!!
        val b = plan(NotificationRow(id = "n2", type = "requested", sessionId = "s1", title = "T", summary = "S"))!!
        val aAgain = plan(NotificationRow(id = "n1", type = "requested", sessionId = "s1", title = "T", summary = "S"))!!
        assertNotEquals(a.tag, b.tag)
        assertEquals(a.tag, aAgain.tag)
    }

    @Test
    fun `a blank title or message falls back rather than posting an empty notification`() {
        val bare = plan(NotificationRow(id = "n", type = "requested", sessionId = "s1", title = "  ", summary = null))!!
        assertEquals("Training run", bare.title)
        assertEquals("Open the session to read it.", bare.text)

        val detail = plan(
            NotificationRow(id = "n", type = "requested", sessionId = "s1", summary = "", detail = "The long form"),
            sessionTitle = null,
        )!!
        assertEquals("Requested notification", detail.title)
        assertEquals("The long form", detail.text)
    }

    @Test
    fun `a row with no session still posts, with nothing to open`() {
        val post = plan(NotificationRow(id = "n", type = "requested", sessionId = null, title = "T", summary = "S"))!!
        assertNull(post.sessionId)
    }

    @Test
    fun `subscribe sends requested when set, and omits it when not`() {
        val on = AppJson.encodeToString(
            SubscribeRequest.serializer(),
            SubscribeRequest(clientId = "c", requested = true),
        )
        assertTrue(on, on.contains("\"requested\":true"))
        val unset = AppJson.encodeToString(SubscribeRequest.serializer(), SubscribeRequest(clientId = "c"))
        assertTrue(unset, !unset.contains("requested"))
    }
}
