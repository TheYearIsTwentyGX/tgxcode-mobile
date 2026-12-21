package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.settings.ThemeMode
import com.twentygx.tgxcode.data.settings.ThemePrefs
import com.twentygx.tgxcode.ui.settings.SettingsUiState
import com.twentygx.tgxcode.ui.theme.ResolvedTheme
import com.twentygx.tgxcode.ui.theme.ThemeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeRulesTest {

    @Test
    fun `the defaults follow the phone, without wallpaper colours`() {
        assertEquals(ThemeMode.System, ThemePrefs().mode)
        assertFalse(ThemePrefs().dynamicColour)
        assertEquals(ThemePrefs(), SettingsUiState().theme)
    }

    @Test
    fun `stored values round-trip and anything unknown reads as System`() {
        for (mode in ThemeMode.entries) assertEquals(mode, ThemeMode.from(mode.stored))
        assertEquals(ThemeMode.System, ThemeMode.from(null))
        assertEquals(ThemeMode.System, ThemeMode.from("sepia"))
    }

    @Test
    fun `every mode against both system settings`() {
        val cases = mapOf(
            (ThemeMode.System to true) to true,
            (ThemeMode.System to false) to false,
            (ThemeMode.Dark to true) to true,
            (ThemeMode.Dark to false) to true,
            (ThemeMode.Light to true) to false,
            (ThemeMode.Light to false) to false,
        )
        for ((input, dark) in cases) {
            val (mode, systemDark) = input
            assertEquals("$mode, system dark=$systemDark", dark, ThemeRules.isDark(mode, systemDark))
        }
    }

    @Test
    fun `wallpaper colours only from Android 12, and only when asked for`() {
        assertFalse(ThemeRules.dynamicAvailable(30))
        assertTrue(ThemeRules.dynamicAvailable(31))
        assertTrue(ThemeRules.dynamicAvailable(36))

        val asked = ThemePrefs(ThemeMode.Light, dynamicColour = true)
        assertEquals(ResolvedTheme(dark = false, dynamic = true), ThemeRules.resolve(asked, systemDark = true, sdk = 31))
        // Kept as asked, but not drawn, on a phone with no wallpaper colours.
        assertEquals(ResolvedTheme(dark = false, dynamic = false), ThemeRules.resolve(asked, systemDark = true, sdk = 30))
        assertEquals(
            ResolvedTheme(dark = true, dynamic = false),
            ThemeRules.resolve(ThemePrefs(ThemeMode.System, dynamicColour = false), systemDark = true, sdk = 36),
        )
    }
}
