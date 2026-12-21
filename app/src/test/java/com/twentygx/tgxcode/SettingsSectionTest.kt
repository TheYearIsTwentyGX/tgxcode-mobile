package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.repo.ConnState
import com.twentygx.tgxcode.data.sudo.SudoLinkInfo
import com.twentygx.tgxcode.data.sudo.SudoLinkState
import com.twentygx.tgxcode.ui.settings.SectionHealth
import com.twentygx.tgxcode.ui.settings.SectionRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which Settings sections start folded: only the configured, working ones. */
class SettingsSectionTest {

    // ---------------------------------------------------------------- desktop

    @Test
    fun `a linked desktop is configured and starts folded`() {
        for (c in listOf(ConnState.Live, ConnState.Polling)) {
            assertEquals(SectionHealth.Configured, SectionRules.desktop(c))
            assertFalse(SectionRules.expanded(SectionRules.desktop(c), chosen = null))
        }
    }

    @Test
    fun `an unconfigured or broken desktop starts open`() {
        assertEquals(SectionHealth.Unconfigured, SectionRules.desktop(ConnState.Unconfigured))
        assertEquals(SectionHealth.Error, SectionRules.desktop(ConnState.NotPaired))
        for (c in listOf(ConnState.Unconfigured, ConnState.NotPaired, ConnState.Connecting, ConnState.Offline, ConnState.AccessDenied)) {
            assertTrue("$c", SectionRules.expanded(SectionRules.desktop(c), chosen = null))
        }
    }

    // ---------------------------------------------------------------- access

    @Test
    fun `Access is folded when both halves are set and it is not refused`() {
        val h = SectionRules.access("id.access", "secret", ConnState.Live)
        assertEquals(SectionHealth.Configured, h)
        assertFalse(SectionRules.expanded(h, null))
        // Offline is the network, not the token.
        assertEquals(SectionHealth.Configured, SectionRules.access("id", "secret", ConnState.Offline))
    }

    @Test
    fun `Access open when empty, half set, or refused`() {
        assertEquals(SectionHealth.Unconfigured, SectionRules.access("", "", ConnState.Live))
        assertEquals(SectionHealth.Unconfigured, SectionRules.access("  ", "", ConnState.Live))
        assertEquals(SectionHealth.Error, SectionRules.access("id", "", ConnState.Live))
        assertEquals(SectionHealth.Error, SectionRules.access("", "secret", ConnState.Live))
        assertEquals(SectionHealth.Error, SectionRules.access("id", "secret", ConnState.AccessDenied))
        assertTrue(SectionRules.expanded(SectionRules.access("id", "secret", ConnState.AccessDenied), null))
    }

    // ---------------------------------------------------------------- sudo

    private val link = SudoLinkInfo(deviceId = "d", label = "Pixel", linkedAt = 1, origin = "https://b")

    @Test
    fun `Sudo folds when linked and fine, opens when unlinked or in trouble`() {
        assertEquals(SectionHealth.Configured, SectionRules.sudo(SudoLinkState(link = link), allowRemote = true))
        assertEquals(SectionHealth.Configured, SectionRules.sudo(SudoLinkState(link = link), allowRemote = null))
        assertEquals(SectionHealth.Unconfigured, SectionRules.sudo(SudoLinkState(), allowRemote = true))
        // Phone approval switched off on the computer: it can only deny, so look at it.
        assertEquals(SectionHealth.Error, SectionRules.sudo(SudoLinkState(link = link), allowRemote = false))
        // The key was dropped: a reason is shown and the link must be redone.
        assertEquals(SectionHealth.Error, SectionRules.sudo(SudoLinkState(dropped = "The computer forgot this phone"), true))
        assertEquals(SectionHealth.Error, SectionRules.sudo(SudoLinkState(otherBridge = link), true))
    }

    // ---------------------------------------------------------------- the choice

    @Test
    fun `a manual open or fold wins, except over an error`() {
        assertTrue(SectionRules.expanded(SectionHealth.Configured, chosen = true))
        assertFalse(SectionRules.expanded(SectionHealth.Unconfigured, chosen = false))
        assertTrue(SectionRules.expanded(SectionHealth.Error, chosen = false))
    }

    @Test
    fun `a section opened by hand folds again by hand`() {
        var chosen: Boolean? = null
        val health = SectionHealth.Configured
        assertFalse(SectionRules.expanded(health, chosen))
        chosen = !SectionRules.expanded(health, chosen)
        assertTrue(SectionRules.expanded(health, chosen))
        chosen = !SectionRules.expanded(health, chosen)
        assertFalse(SectionRules.expanded(health, chosen))
    }
}
