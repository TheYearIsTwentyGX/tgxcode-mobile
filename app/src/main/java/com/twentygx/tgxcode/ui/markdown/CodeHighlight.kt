package com.twentygx.tgxcode.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxTheme

/**
 * Syntax colours from the app's own palette, not one of the library's themes, so code
 * looks like it belongs here: keywords purple, strings green, literals peach, comments
 * faint. The values are the ones in `ui/theme/Color.kt`, as 0xRRGGBB.
 *
 * Fixed ints rather than theme tokens because the library takes a [SyntaxTheme] of
 * ints, and because highlighting runs off the main thread where no composition local
 * can be read. So there is one per palette, and [syntaxTheme] picks.
 */
val TgxSyntaxDark = SyntaxTheme(
    key = "tgx",
    code = 0xE3E3E3,
    keyword = 0xD0BCFF,
    string = 0x6DD58C,
    literal = 0xF8B995,
    comment = 0x6F7579,
    metadata = 0xFDD663,
    multilineComment = 0x6F7579,
    punctuation = 0xC4C7C5,
    mark = 0xA8C7FA,
)

/**
 * The light counterpart: the desktop's Paper syntax roles (`--syn-*` in
 * `web/css/base.css`), which are a shade deeper than Paper's plain hues because code is
 * read at length. Each is AA on the code block's white ground (`ThemeContrastTest`).
 */
val TgxSyntaxLight = SyntaxTheme(
    key = "tgx-light",
    code = 0x1D1C1A,      // --text
    keyword = 0x7B3FC4,   // --syn-keyword
    string = 0x1B7038,    // --syn-string
    literal = 0x8F4C00,   // --syn-number
    comment = 0x6B665D,   // --syn-comment
    metadata = 0x7A5600,  // --yellow, as the dark theme's metadata is its yellow
    multilineComment = 0x6B665D,
    punctuation = 0x5F5B53, // --syn-punct
    mark = 0x1A56C4,      // --syn-fn / --blue
)

/** The syntax colours for a light or dark palette: `syntaxTheme(tgx.isDark)`. */
fun syntaxTheme(dark: Boolean): SyntaxTheme = if (dark) TgxSyntaxDark else TgxSyntaxLight

/** A fresh builder for the markdown renderer's code blocks, in [syntaxTheme]. */
fun tgxHighlightsBuilder(dark: Boolean): Highlights.Builder = Highlights.Builder(theme = syntaxTheme(dark))

/**
 * The highlighter's language for a file path, or null when it has none: the diff view
 * then keeps its plain colours rather than guessing.
 *
 * By extension only. Highlights knows 18 languages; everything else, Markdown and JSON
 * included, is null.
 */
fun languageForPath(path: String): SyntaxLanguage? {
    val name = path.substringAfterLast('/')
    val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    return when (ext) {
        "kt", "kts" -> SyntaxLanguage.KOTLIN
        "java" -> SyntaxLanguage.JAVA
        "js", "mjs", "cjs", "jsx" -> SyntaxLanguage.JAVASCRIPT
        "ts", "tsx", "mts", "cts" -> SyntaxLanguage.TYPESCRIPT
        "py" -> SyntaxLanguage.PYTHON
        "rs" -> SyntaxLanguage.RUST
        "go" -> SyntaxLanguage.GO
        "swift" -> SyntaxLanguage.SWIFT
        "c", "h" -> SyntaxLanguage.C
        "cc", "cpp", "cxx", "hpp", "hh", "hxx", "m", "mm" -> SyntaxLanguage.CPP
        "cs" -> SyntaxLanguage.CSHARP
        "dart" -> SyntaxLanguage.DART
        "rb" -> SyntaxLanguage.RUBY
        "php" -> SyntaxLanguage.PHP
        "pl", "pm" -> SyntaxLanguage.PERL
        "coffee" -> SyntaxLanguage.COFFEESCRIPT
        "sh", "bash", "zsh" -> SyntaxLanguage.SHELL
        else -> null
    }
}

/**
 * A unified diff with the code in each body line syntax-highlighted, one
 * [AnnotatedString] per line of [diff] (split the same way as `String.lines()`), with
 * the `+`/`-`/space marker left uncoloured for the caller to paint.
 *
 * The body lines are highlighted as **one** text rather than line by line, so a block
 * comment or a multi-line string that spans several lines is still coloured as one.
 * Removed and added lines are mixed in that text, which can confuse a construct that
 * opens on one side and closes on the other; for a phone-sized look at a change that is
 * a fair trade.
 *
 * Header lines (`diff`, `index`, `---`, `+++`, `@@`) come back as plain text.
 *
 * [theme] is [syntaxTheme] for the palette on screen.
 *
 * Returns null when [language] is null. Not cheap on a big diff: call it off the main
 * thread.
 */
fun highlightDiff(
    diff: String,
    language: SyntaxLanguage?,
    theme: SyntaxTheme = TgxSyntaxDark,
): List<AnnotatedString>? {
    language ?: return null
    val lines = diff.lines()
    val isBody = BooleanArray(lines.size) { !isDiffHeader(lines[it]) }

    // The code, without markers, and where each body line starts in it.
    val code = StringBuilder()
    val starts = IntArray(lines.size) { -1 }
    lines.forEachIndexed { i, line ->
        if (!isBody[i]) return@forEachIndexed
        if (code.isNotEmpty()) code.append('\n')
        starts[i] = code.length
        code.append(line.drop(1))
    }

    val highlights = Highlights.Builder(code = code.toString(), language = language, theme = theme)
        .build()
        .getHighlights()

    return lines.mapIndexed { i, line ->
        if (!isBody[i] || line.isEmpty()) return@mapIndexed AnnotatedString(line)
        val from = starts[i]
        val to = from + line.length - 1
        AnnotatedString.Builder(line).apply {
            highlights.forEach { h ->
                val start = maxOf(h.location.start, from)
                val end = minOf(h.location.end, to)
                if (start >= end) return@forEach
                // +1: the marker sits before the code in the line.
                val style = when (h) {
                    is ColorHighlight -> SpanStyle(color = Color(0xFF000000 or h.rgb.toLong()))
                    is BoldHighlight -> SpanStyle(fontWeight = FontWeight.Bold)
                    else -> return@forEach
                }
                addStyle(style, start - from + 1, end - from + 1)
            }
        }.toAnnotatedString()
    }
}

/** A line of a unified diff that is git's bookkeeping rather than code. */
internal fun isDiffHeader(line: String): Boolean =
    line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") ||
        line.startsWith("index ") || line.startsWith("@@") || line.startsWith("\\") ||
        line.startsWith("new file") || line.startsWith("deleted file") ||
        line.startsWith("similarity ") || line.startsWith("rename ") || line.startsWith("old mode") ||
        line.startsWith("new mode") || line.startsWith("Binary files")
