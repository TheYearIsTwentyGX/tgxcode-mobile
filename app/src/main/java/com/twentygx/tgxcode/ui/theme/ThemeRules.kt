package com.twentygx.tgxcode.ui.theme

import com.twentygx.tgxcode.data.settings.ThemeMode
import com.twentygx.tgxcode.data.settings.ThemePrefs

/** What the theme resolves to on this phone, right now. */
data class ResolvedTheme(val dark: Boolean, val dynamic: Boolean)

/**
 * Setting × system × API level → which palette to draw. Pure, so every combination is
 * pinned by a JVM test rather than by remembering to flip a phone into dark mode.
 */
object ThemeRules {

    /** Android 12 (API 31) is where `dynamicLight/DarkColorScheme` and wallpaper colours begin. */
    const val DYNAMIC_MIN_SDK = 31

    fun dynamicAvailable(sdk: Int): Boolean = sdk >= DYNAMIC_MIN_SDK

    fun isDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }

    fun resolve(prefs: ThemePrefs, systemDark: Boolean, sdk: Int): ResolvedTheme = ResolvedTheme(
        dark = isDark(prefs.mode, systemDark),
        dynamic = prefs.dynamicColour && dynamicAvailable(sdk),
    )
}
