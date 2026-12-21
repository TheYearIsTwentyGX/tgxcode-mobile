package com.twentygx.tgxcode.ui.theme

import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.twentygx.tgxcode.data.settings.ThemePrefs

/**
 * The tonal ramp in mobile.css lines up with M3's surface-container ladder almost
 * exactly, which is not a coincidence — both are Material 3. So most tokens land in
 * a real M3 slot and only a handful need somewhere else to live.
 */
private val TgxDarkScheme = darkColorScheme(
    background = Bg,
    onBackground = TextHi,
    surface = Bg,
    onSurface = TextHi,
    surfaceContainerLowest = Bg,
    surfaceContainerLow = S1,
    surfaceContainer = S2,
    surfaceContainerHigh = S3,
    surfaceContainerHighest = S4,
    surfaceVariant = S5,
    onSurfaceVariant = Text2,
    outline = Outline,
    outlineVariant = OutlineSoft,
    primary = Blue,
    onPrimary = OnBlue,
    secondaryContainer = BlueCont,
    onSecondaryContainer = TextHi,
    tertiary = Purple,
    error = Red,
    onError = Bg,
)

/**
 * Paper in the same slots as the dark scheme above, slot for slot, so a component
 * that reads `surfaceContainerLow` gets the token it got in the dark theme (S1 either
 * way). That keeps one mapping to reason about, rather than a light scheme that
 * follows M3's own "lowest is whitest" ladder and puts different tokens behind the
 * same components.
 */
private val TgxLightScheme = lightColorScheme(
    background = Paper.Bg,
    onBackground = Paper.TextHi,
    surface = Paper.Bg,
    onSurface = Paper.TextHi,
    surfaceContainerLowest = Paper.Bg,
    surfaceContainerLow = Paper.S1,
    surfaceContainer = Paper.S2,
    surfaceContainerHigh = Paper.S3,
    surfaceContainerHighest = Paper.S4,
    surfaceVariant = Paper.S5,
    onSurfaceVariant = Paper.Text2,
    outline = Paper.Outline,
    outlineVariant = Paper.OutlineSoft,
    primary = Paper.Blue,
    onPrimary = Paper.OnBlue,
    secondaryContainer = Paper.BlueCont,
    onSecondaryContainer = Paper.OnBlueCont,
    tertiary = Paper.Purple,
    error = Paper.Red,
    onError = Color.White,
)

/**
 * Tokens with no honest M3 slot.
 *
 * [blueDeep] in particular is deliberately *not* forced into `primaryContainer`:
 * M3 containers are low-contrast by convention, so `onPrimaryContainer` would fight
 * the white text mobile.css puts on `--blue-deep`. A filled button that names its
 * own colours is more honest than one that abuses a slot.
 *
 * Two instances, [Dark] and [Light], switched together with the M3 scheme by
 * [TgxCodeTheme]; [dynamic] derives a third from the wallpaper's scheme.
 */
data class TgxColors(
    /** Which way round this palette is. Read by what keeps its own fixed colours, like syntax highlighting. */
    val isDark: Boolean,
    /**
     * --blue. Also the `primary` slot, but named here too: an open pull request is
     * blue because the PR colour table says so, not because it is the app's accent,
     * and a reader of `prTint` should not have to know they are the same value.
     */
    val blue: Color,
    val blueDeep: Color,
    /** Text and icons on [blueDeep]: white in both palettes, not so under wallpaper colours. */
    val onBlueDeep: Color,
    val blueTint: Color,
    val blueCont: Color,
    val yellow: Color,
    val green: Color,
    val red: Color,
    val peach: Color,
    /**
     * --purple. Merged pull requests, and nothing else on this surface.
     *
     * It is the `tertiary` slot as well, but reading `colorScheme.tertiary` to mean
     * "merged" is the slot abuse [blueDeep] above argues against — M3's conventions
     * for a tertiary have nothing to do with what this colour is for.
     */
    val purple: Color,
    /**
     * --orange: the sudo card, and nothing else. Not yellow ("waiting on you") or red
     * ("failed") but "this asks for the machine". [orangeTint] is the card's ground,
     * [orangeCont] its Hold to approve at rest, [onOrange] text on solid [orange].
     */
    val orange: Color,
    val orangeTint: Color,
    val orangeCont: Color,
    val onOrange: Color,
    /** The ground of an added and a removed line in a diff, under syntax-coloured code. */
    val diffAdd: Color,
    val diffDel: Color,
    /** --text-3. M3 gives one muted slot; mobile.css uses two. */
    val textMuted: Color,
    /** --text-4. */
    val textFaint: Color,
    val s1: Color,
    val s2: Color,
    val s3: Color,
    val s4: Color,
    val s5: Color,
    val outlineSoft: Color,
) {
    companion object {
        val Dark = TgxColors(
            isDark = true,
            blue = Blue, blueDeep = BlueDeep, onBlueDeep = OnBlueDeep, blueTint = BlueTint, blueCont = BlueCont,
            yellow = Yellow, green = Green, red = Red, peach = Peach, purple = Purple,
            orange = Orange, orangeTint = OrangeTint, orangeCont = OrangeCont, onOrange = OnOrange,
            diffAdd = Green.copy(alpha = 0.10f), diffDel = Red.copy(alpha = 0.10f),
            textMuted = Text3, textFaint = Text4,
            s1 = S1, s2 = S2, s3 = S3, s4 = S4, s5 = S5, outlineSoft = OutlineSoft,
        )

        val Light = TgxColors(
            isDark = false,
            blue = Paper.Blue, blueDeep = Paper.BlueDeep, onBlueDeep = Paper.OnBlueDeep,
            blueTint = Paper.BlueTint, blueCont = Paper.BlueCont,
            yellow = Paper.Yellow, green = Paper.Green, red = Paper.Red, peach = Paper.Peach, purple = Paper.Purple,
            orange = Paper.Orange, orangeTint = Paper.OrangeTint, orangeCont = Paper.OrangeCont, onOrange = Paper.OnOrange,
            diffAdd = Paper.DiffAdd, diffDel = Paper.DiffDel,
            textMuted = Paper.Text3, textFaint = Paper.Text4,
            s1 = Paper.S1, s2 = Paper.S2, s3 = Paper.S3, s4 = Paper.S4, s5 = Paper.S5, outlineSoft = Paper.OutlineSoft,
        )

        /**
         * The app's tokens under wallpaper colours. What the wallpaper takes over is the
         * *chrome*: the surface ramp, the outlines and the blue family, through the same
         * slots the static schemes map them to (s1 = surfaceContainerLow and so on).
         *
         * What it does not take is meaning. Green is live, yellow waits on you, red failed,
         * orange is root, purple is merged — a wallpaper that happens to be red must not
         * make every surface look like an error, so those stay the fixed palette's, in the
         * light or dark set to match. The two muted text steps stay too: they are neutral
         * greys, and the dynamic surfaces sit at nearly the same tones as ours.
         */
        fun dynamic(scheme: ColorScheme, dark: Boolean): TgxColors {
            val base = if (dark) Dark else Light
            return base.copy(
                blue = scheme.primary,
                // A filled affirmative button: solid primary on light, but on dark the
                // primary is a pale tone that white text would vanish on, so the
                // container and its own on-colour there.
                blueDeep = if (dark) scheme.primaryContainer else scheme.primary,
                onBlueDeep = if (dark) scheme.onPrimaryContainer else scheme.onPrimary,
                blueCont = scheme.secondaryContainer,
                blueTint = lerp(scheme.surface, scheme.primary, 0.10f),
                s1 = scheme.surfaceContainerLow,
                s2 = scheme.surfaceContainer,
                s3 = scheme.surfaceContainerHigh,
                s4 = scheme.surfaceContainerHighest,
                s5 = scheme.surfaceVariant,
                outlineSoft = scheme.outlineVariant,
            )
        }
    }
}

val LocalTgxColors = staticCompositionLocalOf { TgxColors.Dark }

/** Shorthand: `tgx.yellow` reads better than `LocalTgxColors.current.yellow`. */
val tgx: TgxColors
    @Composable get() = LocalTgxColors.current

/**
 * The app's theme. [prefs] is the Settings choice; the phone's own dark mode and API
 * level decide the rest (see [ThemeRules]). `TgxColors` and the M3 scheme are picked
 * together here and nowhere else, so the two can never disagree about which way round
 * the app is.
 */
@Composable
fun TgxCodeTheme(prefs: ThemePrefs = ThemePrefs(), content: @Composable () -> Unit) {
    val resolved = ThemeRules.resolve(prefs, isSystemInDarkTheme(), Build.VERSION.SDK_INT)
    val context = LocalContext.current
    val (scheme, colors) = when {
        // The SDK check again, not just resolved.dynamic, so lint can see it.
        resolved.dynamic && Build.VERSION.SDK_INT >= ThemeRules.DYNAMIC_MIN_SDK -> {
            val base = if (resolved.dark) TgxColors.Dark else TgxColors.Light
            // Error stays the app's red, so a failure reads the same in an M3
            // component as in a row painted with tgx.red.
            val dyn = (if (resolved.dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context))
                .copy(error = base.red, onError = if (resolved.dark) Bg else Color.White)
            dyn to TgxColors.dynamic(dyn, resolved.dark)
        }
        resolved.dark -> TgxDarkScheme to TgxColors.Dark
        else -> TgxLightScheme to TgxColors.Light
    }

    SystemBars(dark = resolved.dark, background = scheme.background)

    CompositionLocalProvider(LocalTgxColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = TgxTypography,
            shapes = TgxShapes,
            content = content,
        )
    }
}

/**
 * Status- and navigation-bar icons the right way round, and the window behind Compose
 * the page's colour.
 *
 * The activity's plain `enableEdgeToEdge()` picks icon colours from the *phone's* dark
 * mode, which is wrong the moment the app is set the other way: dark icons on a dark
 * page. So it is called again with the app's own answer, as often as that changes.
 * The styles are the defaults `enableEdgeToEdge()` uses — transparent status bar, and
 * the platform's scrim behind three-button navigation — with only the darkness ours.
 *
 * The window background matters where Compose does not paint: the IME's slide-in
 * and a resize. `windowBackground` in the XML theme can only follow the phone.
 */
@Composable
private fun SystemBars(dark: Boolean, background: Color) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(activity, dark, background) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ) { dark },
            navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { dark },
        )
        activity.window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
        onDispose {}
    }
}

// androidx.activity's own DefaultLightScrim and DefaultDarkScrim, which are internal.
private val LightScrim = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
