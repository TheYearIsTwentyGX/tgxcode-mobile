package com.twentygx.tgxcode

import androidx.compose.ui.graphics.Color
import com.twentygx.tgxcode.ui.markdown.TgxSyntaxLight
import com.twentygx.tgxcode.ui.theme.Contrast
import com.twentygx.tgxcode.ui.theme.Paper
import com.twentygx.tgxcode.ui.theme.TgxColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The light palette's text-on-ground pairs, held to WCAG AA. The dark palette is the
 * desktop's long-standing one and is not re-litigated here; Paper is new to this app,
 * and the point of a test is that a tweak to one value cannot quietly drop a pair
 * under 4.5:1.
 */
class ThemeContrastTest {

    private val light = TgxColors.Light

    private fun assertAtLeast(min: Double, fg: Color, bg: Color, what: String) {
        val r = Contrast.ratio(fg, bg)
        assertTrue("$what is %.2f:1, under %.1f:1".format(r, min), r >= min)
    }

    @Test
    fun `the helper agrees with WCAG's own reference values`() {
        assertEquals(21.0, Contrast.ratio(Color.Black, Color.White), 0.01)
        assertEquals(1.0, Contrast.ratio(Color(0xFF777777), Color(0xFF777777)), 0.0001)
        // #777 on white is the classic just-under-AA grey: 4.48:1.
        assertEquals(4.48, Contrast.ratio(Color(0xFF777777), Color.White), 0.01)
        // Order does not matter.
        assertEquals(Contrast.ratio(Color.Red, Color.White), Contrast.ratio(Color.White, Color.Red), 1e-9)
    }

    @Test
    fun `the palettes say which way round they are`() {
        assertTrue(TgxColors.Dark.isDark)
        assertFalse(light.isDark)
    }

    @Test
    fun `every text colour is AA on the page, the bars and the cards`() {
        val grounds = mapOf("bg" to Paper.Bg, "s1" to light.s1, "s2" to light.s2, "s3" to light.s3)
        val inks = mapOf(
            "text" to Paper.TextHi,
            "text-2" to Paper.Text2,
            "text-3" to light.textMuted,
            "text-4" to light.textFaint,
            "blue" to light.blue,
            "green" to light.green,
            "yellow" to light.yellow,
            "red" to light.red,
            "purple" to light.purple,
            "peach" to light.peach,
            "orange" to light.orange,
        )
        for ((g, ground) in grounds) for ((i, ink) in inks) assertAtLeast(Contrast.AA, ink, ground, "$i on $g")
    }

    @Test
    fun `text on the filled and tinted grounds is AA`() {
        assertAtLeast(Contrast.AA, light.onBlueDeep, light.blueDeep, "on-blue-deep on blue-deep (send, affirmative)")
        assertAtLeast(Contrast.AA, Paper.OnBlue, light.blue, "on-blue on blue (M3 onPrimary)")
        assertAtLeast(Contrast.AA, Paper.TextHi, light.blueCont, "text on blue-cont (the user bubble)")
        assertAtLeast(Contrast.AA, Paper.OnBlueCont, light.blueCont, "on-blue-cont on blue-cont")
        assertAtLeast(Contrast.AA, light.blue, light.blueTint, "blue on blue-tint (info banner)")
        assertAtLeast(Contrast.AA, light.onOrange, light.orange, "on-orange on orange (the ROOT pill)")
        assertAtLeast(Contrast.AA, light.orange, light.orangeTint, "orange on orange-tint (sudo card)")
        assertAtLeast(Contrast.AA, light.orange, light.orangeCont, "orange on orange-cont (Hold to approve)")
        assertAtLeast(Contrast.AA, light.textMuted, light.orangeTint, "text-3 on orange-tint")
        assertAtLeast(Contrast.AA, Color.White, light.red, "on-error on red")
    }

    @Test
    fun `syntax colours are AA on the code ground and under a diff's add and remove washes`() {
        val syntax = with(TgxSyntaxLight) {
            mapOf(
                "code" to code, "keyword" to keyword, "string" to string, "literal" to literal,
                "comment" to comment, "metadata" to metadata, "punctuation" to punctuation, "mark" to mark,
            )
        }
        // Code blocks sit on s2; the diff view on the page with the add/remove grounds.
        val grounds = mapOf("s2" to light.s2, "bg" to Paper.Bg, "diff-add" to light.diffAdd, "diff-del" to light.diffDel)
        for ((g, ground) in grounds) for ((name, rgb) in syntax) {
            assertAtLeast(Contrast.AA, Color(0xFF000000 or rgb.toLong()), ground, "syntax $name on $g")
        }
        assertAtLeast(Contrast.AA, light.green, light.diffAdd, "the + marker on diff-add")
        assertAtLeast(Contrast.AA, light.red, light.diffDel, "the - marker on diff-del")
    }
}
