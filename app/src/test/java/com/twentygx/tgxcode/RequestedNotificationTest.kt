package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.data.model.RequestedNotifyRequest
import com.twentygx.tgxcode.data.model.SubscribeRequest
import com.twentygx.tgxcode.data.model.TurnEndResponse
import com.twentygx.tgxcode.service.selectRequested
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Requested notifications: the row, the catch-up's choice, and the turn-end wire. */
class RequestedNotificationTest {

    private fun row(id: String, at: Long, type: String = "requested") =
        NotificationRow(id = id, at = at, type = type, sessionId = "s1", title = "t", summary = "m")

    @Test
    fun `a requested row carries the agent's title and message`() {
        val json = """
            {"id":"1786722343125-a1b2","at":1786722343125,"type":"requested","sessionId":"s1",
             "title":"Training run done","project":"ml","summary":"Loss 0.12 after 40 epochs",
             "loud":true,"notify":"always","routed":null,"read":false,"unread":3}
        """.trimIndent()
        val r = AppJson.decodeFromString(NotificationRow.serializer(), json)
        assertEquals("requested", r.type)
        assertEquals("Training run done", r.title)
        assertEquals("Loss 0.12 after 40 epochs", r.summary)
    }

    @Test
    fun `only requested rows newer than the watermark, oldest first`() {
        val rows = listOf(row("c", 30), row("a", 10), row("x", 25, type = "finished"), row("b", 20))
        assertEquals(listOf("b", "c"), selectRequested(rows, watermark = 10, posted = emptySet()).map { it.id })
    }

    @Test
    fun `a row already shown live is not shown again by the catch-up`() {
        val rows = listOf(row("a", 10), row("b", 20), row("b", 20))
        assertEquals(listOf("a"), selectRequested(rows, watermark = 0, posted = setOf("b")).map { it.id })
    }

    @Test
    fun `a long outage shows only the newest few`() {
        val rows = (1..9).map { row("r$it", it.toLong()) }
        assertEquals(listOf("r7", "r8", "r9"), selectRequested(rows, 0, emptySet(), cap = 3).map { it.id })
    }

    @Test
    fun `arming sends when as turn-end, and the armed read decodes both ways`() {
        val sent = AppJson.parseToJsonElement(
            AppJson.encodeToString(RequestedNotifyRequest.serializer(), RequestedNotifyRequest("s1", "Turn finished", "x")),
        ).jsonObject
        assertEquals("turn-end", sent["when"]?.jsonPrimitive?.content)
        assertNotNull(AppJson.decodeFromString(TurnEndResponse.serializer(),
            """{"armed":{"title":"Turn finished","message":"x","armedAt":1}}""").armed)
        assertNull(AppJson.decodeFromString(TurnEndResponse.serializer(), """{"armed":null}""").armed)
    }

    @Test
    fun `every subscribe says this phone shows requested notifications`() {
        val sent = AppJson.encodeToString(SubscribeRequest.serializer(), SubscribeRequest(clientId = "c"))
        assertTrue(sent, sent.contains("\"requested\":true"))
    }
}
