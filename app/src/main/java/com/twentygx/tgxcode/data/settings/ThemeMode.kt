package com.twentygx.tgxcode.data.settings

/**
 * Light or dark, as chosen in Settings. The default follows the phone, as an Android
 * app is expected to; the other two are for someone who wants this one app to differ.
 */
enum class ThemeMode(val stored: String, val label: String) {
    System("system", "Follow the phone"),
    Dark("dark", "Dark"),
    Light("light", "Light"),
    ;

    companion object {
        val Default = System

        /** An unset or unrecognised value reads as the default, so a newer build's choice cannot break an older one. */
        fun from(stored: String?): ThemeMode = entries.firstOrNull { it.stored == stored } ?: Default
    }
}

/**
 * Everything that decides the app's colours, read together so a theme switch is one
 * recomposition, not two.
 *
 * [dynamicColour] is what was asked for, not what is drawn: on a phone below Android 12
 * there are no wallpaper colours, and `ThemeRules.resolve` ignores it there. Kept as asked
 * anyway, so a restored backup on a newer phone still has it.
 */
data class ThemePrefs(
    val mode: ThemeMode = ThemeMode.Default,
    /** Off by default: the app's own palette is the one that matches the desktop. */
    val dynamicColour: Boolean = false,
)
