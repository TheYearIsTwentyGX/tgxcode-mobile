package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.install.PhoneInstallRules.apksWaiting
import com.twentygx.tgxcode.data.model.PhoneInstall
import com.twentygx.tgxcode.data.model.PhoneInstallState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApksWaitingTest {

    private fun record(id: String, state: String) = PhoneInstall(id = id, state = state)

    @Test
    fun nothingQueuedIsNothingWaiting() {
        assertFalse(apksWaiting(null, emptySet()))
        assertFalse(apksWaiting(listOf(record("a", PhoneInstallState.INSTALLED)), setOf("a")))
        // Not downloaded yet: nothing on the phone to install.
        assertFalse(apksWaiting(listOf(record("a", PhoneInstallState.PENDING)), emptySet()))
    }

    @Test
    fun anApkAtTheInstallPromptIsWaiting() {
        assertTrue(apksWaiting(listOf(record("a", PhoneInstallState.NEEDS_ACTION)), emptySet()))
    }

    @Test
    fun aKeptApkWhoseInstallHasNotFinishedIsWaiting() {
        assertTrue(apksWaiting(listOf(record("a", PhoneInstallState.FAILED)), setOf("a")))
        assertFalse(apksWaiting(listOf(record("a", PhoneInstallState.CANCELLED)), setOf("a")))
    }
}
