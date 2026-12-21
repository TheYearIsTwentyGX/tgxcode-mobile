package com.twentygx.tgxcode

import androidx.compose.ui.graphics.Color
import com.twentygx.tgxcode.ui.markdown.highlightDiff
import com.twentygx.tgxcode.ui.markdown.TgxSyntaxDark
import com.twentygx.tgxcode.ui.markdown.TgxSyntaxLight
import com.twentygx.tgxcode.ui.markdown.languageForPath
import com.twentygx.tgxcode.ui.markdown.syntaxTheme
import dev.snipme.highlights.model.SyntaxLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeHighlightTest {

    @Test
    fun languageComesFromTheExtension() {
        assertEquals(SyntaxLanguage.KOTLIN, languageForPath("app/src/Foo.kt"))
        assertEquals(SyntaxLanguage.TYPESCRIPT, languageForPath("web/App.TSX"))
        assertEquals(SyntaxLanguage.SHELL, languageForPath("env.sh"))
        assertNull(languageForPath("README.md"))
        assertNull(languageForPath("Makefile"))
    }

    @Test
    fun noLanguageMeansNoHighlighting() {
        assertNull(highlightDiff("+hello", null))
    }

    @Test
    fun bodyLinesAreColouredAfterTheirMarkerAndHeadersAreLeftPlain() {
        val diff = """
            diff --git a/A.kt b/A.kt
            @@ -1,2 +1,2 @@
            -val a = "old"
            +val a = "new"
        """.trimIndent()
        val lines = highlightDiff(diff, SyntaxLanguage.KOTLIN)!!
        assertEquals(diff.lines(), lines.map { it.text })
        assertTrue(lines[0].spanStyles.isEmpty())
        assertTrue(lines[1].spanStyles.isEmpty())

        val added = lines[3]
        // Nothing paints the marker: the caller colours it green.
        assertTrue(added.spanStyles.none { it.start == 0 })
        // The keyword, shifted one place right of the marker.
        val keyword = added.spanStyles.single { added.text.substring(it.start, it.end) == "val" }
        assertEquals(Color(0xFFD0BCFF), keyword.item.color)
        // And the string literal, quotes included.
        assertTrue(added.spanStyles.any { added.text.substring(it.start, it.end).contains("new") })
    }

    @Test
    fun theLightPaletteHighlightsInItsOwnColours() {
        assertEquals(TgxSyntaxDark, syntaxTheme(dark = true))
        assertEquals(TgxSyntaxLight, syntaxTheme(dark = false))

        val line = highlightDiff("+val a = 1", SyntaxLanguage.KOTLIN, syntaxTheme(dark = false))!!.single()
        val keyword = line.spanStyles.single { line.text.substring(it.start, it.end) == "val" }
        // --syn-keyword in the desktop's Paper, not the dark theme's pale purple.
        assertEquals(Color(0xFF7B3FC4), keyword.item.color)
    }
}
