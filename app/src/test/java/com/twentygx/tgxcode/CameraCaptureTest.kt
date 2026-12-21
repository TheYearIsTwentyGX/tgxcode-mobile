package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.attach.CAPTURE_KEEP_MS
import com.twentygx.tgxcode.data.attach.MAX_ATTACHMENTS
import com.twentygx.tgxcode.data.attach.StageState
import com.twentygx.tgxcode.data.attach.StagedFile
import com.twentygx.tgxcode.data.attach.canSendWith
import com.twentygx.tgxcode.data.attach.captureName
import com.twentygx.tgxcode.data.attach.isStaleCapture
import com.twentygx.tgxcode.data.attach.jpegName
import com.twentygx.tgxcode.data.attach.needsReencode
import com.twentygx.tgxcode.data.attach.safeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class CameraCaptureTest {

    @Test
    fun `a capture is named by when it was taken`() {
        // 2026-12-21 14:15:30 UTC
        val at = 1_797_862_530_000L
        assertEquals("photo-20261221-141530.jpg", captureName(at, TimeZone.getTimeZone("UTC")))
    }

    @Test
    fun `the capture name is one the bridge takes as it is`() {
        val name = captureName(1_797_862_530_000L, TimeZone.getTimeZone("UTC"))
        assertEquals(name, safeName(name))
        assertEquals(name, jpegName(name))
    }

    @Test
    fun `only old captures are swept and only ones named like captures`() {
        val now = 10 * CAPTURE_KEEP_MS
        assertTrue(isStaleCapture("photo-1.jpg", now - CAPTURE_KEEP_MS - 1, now))
        assertFalse(isStaleCapture("photo-1.jpg", now - CAPTURE_KEEP_MS + 1, now))
        assertFalse(isStaleCapture("notes.txt", 0, now))
    }

    @Test
    fun `a typical camera jpeg is scaled down and re-encoded like any picked photo`() {
        assertTrue(needsReencode("image/jpeg", 3_200_000, 4032, 3024))
        // A small one the bridge can take as it is passes through untouched.
        assertFalse(needsReencode("image/jpeg", 400_000, 1600, 1200))
    }

    @Test
    fun `a capture that is still uploading or failed holds the send like any file`() {
        val shot = StagedFile(1, "content://x/photo.jpg", "photo.jpg", 1000, "image/jpeg", StageState.Uploading)
        assertFalse(canSendWith("look", listOf(shot), sending = false))
        assertFalse(canSendWith("look", listOf(shot.copy(state = StageState.Failed("offline"))), sending = false))
    }

    @Test
    fun `the per message cap still counts a capture`() {
        assertEquals(5, MAX_ATTACHMENTS)
    }
}
