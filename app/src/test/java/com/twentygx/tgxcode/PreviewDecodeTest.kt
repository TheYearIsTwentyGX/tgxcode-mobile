package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.Overview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDecodeTest {

    private val board = AppJson.decodeFromString(
        Overview.serializer(),
        """
        {"at": 1, "ready": true,
         "sessions": [
           {"sessionId": "a", "reason": "here", "devservers": [
             {"port": 5173, "title": "Vite", "owned": true, "http": true},
             {"port": 9229, "title": null, "owned": null, "http": false},
             {"port": 3000, "owned": false, "http": true},
             {"port": 3000, "owned": false, "http": true},
             {"port": 80, "http": true},
             {"port": null, "http": true},
             {"port": 8000}
           ]},
           {"sessionId": "b", "reason": "pinned", "devservers": null}
         ],
         "recent": [
           {"sessionId": "c", "reason": "recent", "devservers": [{"port": 4321, "http": true}]}
         ]}
        """,
    )

    @Test
    fun `the decoder keeps http`() {
        val servers = board.sessions.first().devservers
        assertTrue(servers[0].http)
        assertFalse(servers[1].http)
        // Absent, from a bridge that predates the probe: not offered.
        assertFalse(servers.last().http)
    }

    @Test
    fun `only ports that answered as HTTP are offered, once each, in range`() {
        assertEquals(listOf(5173, 3000), board.previewPorts("a"))
    }

    @Test
    fun `a null list is no ports`() {
        assertEquals(emptyList<Int>(), board.previewPorts("b"))
    }

    @Test
    fun `a recent card's ports are found, and an unknown session has none`() {
        assertEquals(listOf(4321), board.previewPorts("c"))
        assertEquals(emptyList<Int>(), board.previewPorts("nobody"))
    }
}
