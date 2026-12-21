package com.twentygx.tgxcode.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * WCAG 2.x contrast, so a palette's text-on-surface pairs can be checked by a test
 * rather than by eye. Alpha is ignored: every token it is used on is opaque.
 */
object Contrast {

    /** WCAG AA for body text. */
    const val AA = 4.5

    /** WCAG AA for large text and for non-text marks (icons, dots, outlines that carry meaning). */
    const val AA_LARGE = 3.0

    /** Relative luminance, 0 (black) to 1 (white), per WCAG's sRGB definition. */
    fun luminance(c: Color): Double {
        fun channel(v: Float): Double {
            val s = v.toDouble()
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    /** 1:1 for identical colours up to 21:1 for black on white, whichever way round. */
    fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}
