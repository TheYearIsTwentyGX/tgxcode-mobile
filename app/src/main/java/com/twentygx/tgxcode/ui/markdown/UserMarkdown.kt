package com.twentygx.tgxcode.ui.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

/**
 * What to hand [MarkdownText] for something the user typed, or null when there is no
 * formatting in it and it should stay a plain `Text`.
 *
 * Null for plain messages is deliberate: the renderer collapses blank lines and strips
 * indentation, so the only way an unformatted message looks exactly as typed is not to
 * send it through.
 *
 * A formatted one is escaped first where the renderer would make typed characters
 * vanish: HTML tags, `[label]: url` definitions, `$…$` maths, images (nothing loads
 * them here) and single-tilde "strikethrough", as in `~/a and ~/b`. The desktop shows
 * all of these as written.
 */
fun userMarkdown(text: String): String? {
    var source = text
    // Escaping an HTML block turns it into a paragraph, which can hold more of the
    // above, so go again until a pass finds nothing. Each pass only adds backslashes
    // in front of characters that then stop matching.
    repeat(MAX_PASSES) {
        val escapes = sortedSetOf<Int>()
        findEscapes(parse(source), source, escapes)
        if (escapes.isEmpty()) return source.takeIf { hasFormatting(parse(it), it) }
        source = StringBuilder(source).apply {
            escapes.reversed().forEach { insert(it, '\\') }
        }.toString()
    }
    return null
}

private fun parse(source: String): ASTNode =
    MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)

private const val MAX_PASSES = 4

private fun findEscapes(node: ASTNode, src: String, out: MutableSet<Int>) {
    fun first(char: Char) {
        val at = src.indexOf(char, node.startOffset)
        if (at >= 0 && at < node.endOffset) out += at
    }
    fun every(char: Char) {
        for (i in node.startOffset until node.endOffset) {
            if (src[i] == char && (i == 0 || src[i - 1] != '\\')) out += i
        }
    }
    when (node.type) {
        MarkdownElementTypes.CODE_FENCE, MarkdownElementTypes.CODE_BLOCK, MarkdownElementTypes.CODE_SPAN -> return
        MarkdownElementTypes.HTML_BLOCK -> return every('<')
        MarkdownTokenTypes.HTML_TAG -> return first('<')
        MarkdownElementTypes.LINK_DEFINITION -> return first('[')
        MarkdownElementTypes.IMAGE -> return first('!')
        GFMElementTypes.INLINE_MATH, GFMElementTypes.BLOCK_MATH -> return every('$')
        GFMElementTypes.STRIKETHROUGH -> if (!isDoubleTilde(node, src)) return every('~')
    }
    node.children.forEach { findEscapes(it, src, out) }
}

private fun isDoubleTilde(node: ASTNode, src: String): Boolean =
    node.getTextInNode(src).startsWith("~~")

private fun hasFormatting(node: ASTNode, src: String): Boolean = when (node.type) {
    MarkdownElementTypes.EMPH,
    MarkdownElementTypes.STRONG,
    MarkdownElementTypes.CODE_SPAN,
    MarkdownElementTypes.CODE_FENCE,
    MarkdownElementTypes.UNORDERED_LIST,
    MarkdownElementTypes.ORDERED_LIST,
    MarkdownElementTypes.ATX_1, MarkdownElementTypes.ATX_2, MarkdownElementTypes.ATX_3,
    MarkdownElementTypes.ATX_4, MarkdownElementTypes.ATX_5, MarkdownElementTypes.ATX_6,
    MarkdownElementTypes.BLOCK_QUOTE,
    MarkdownElementTypes.INLINE_LINK,
    MarkdownElementTypes.AUTOLINK,
    MarkdownTokenTypes.HORIZONTAL_RULE,
    GFMElementTypes.STRIKETHROUGH,
    GFMElementTypes.TABLE,
    GFMElementTypes.ALERT,
    GFMTokenTypes.GFM_AUTOLINK,
    -> true
    // An indented block alone is not counted: pasted indented text is common, and the
    // desktop does not read indentation as code.
    MarkdownElementTypes.CODE_BLOCK -> false
    else -> node.children.any { hasFormatting(it, src) }
}
