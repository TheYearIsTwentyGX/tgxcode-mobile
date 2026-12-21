package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.repo.ConnState
import com.twentygx.tgxcode.ui.common.NoticeTone
import com.twentygx.tgxcode.ui.common.connectionNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionNoticeTest {

    @Test
    fun liveAtHomeSaysNothing() {
        assertNull(connectionNotice(ConnState.Live, settled = false, remote = false, host = "desk"))
    }

    @Test
    fun liveRemotelyNamesTheHost() {
        val notice = connectionNotice(ConnState.Live, settled = false, remote = true, host = "desk")!!
        assertEquals("Connected remotely — desk", notice.text)
        assertEquals(false, notice.retry)
    }

    @Test
    fun troubleWaitsToSettleBeforeReplacingTheRemoteBanner() {
        listOf(ConnState.Polling, ConnState.Connecting).forEach {
            assertEquals("Connected remotely — desk", connectionNotice(it, false, true, "desk")!!.text)
        }
        assertNull(connectionNotice(ConnState.Offline, settled = false, remote = false, host = null))
    }

    @Test
    fun eachTroubleStateHasItsOwnWordsAndARetry() {
        val polling = connectionNotice(ConnState.Polling, true, true, "desk")!!
        assertTrue(polling.ring)
        assertTrue(polling.text.startsWith("Live stream isn't getting through"))

        val connecting = connectionNotice(ConnState.Connecting, true, false, "desk")!!
        assertEquals("Reconnecting to desk…", connecting.text)
        assertEquals(NoticeTone.Warn, connecting.tone)

        val offline = connectionNotice(ConnState.Offline, true, false, null)!!
        assertTrue(offline.text.startsWith("Can't reach the bridge."))
        assertEquals(NoticeTone.Error, offline.tone)

        listOf(polling, connecting, offline).forEach { assertTrue(it.retry) }
    }

    @Test
    fun refusalsLeaveItToTheirOwnScreens() {
        listOf(ConnState.NotPaired, ConnState.AccessDenied, ConnState.Unconfigured).forEach {
            assertNull(connectionNotice(it, settled = true, remote = true, host = "desk"))
        }
    }
}
