package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.model.SlashCommand
import com.twentygx.tgxcode.data.model.UserEvent
import com.twentygx.tgxcode.ui.markdown.markdownToPlainText
import com.twentygx.tgxcode.ui.markdown.userMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UserMarkdownTest {

    @Test
    fun plainMessagesStayPlain() {
        listOf(
            "fix the crash",
            "two lines\nhere\n\n\nand a gap",
            "    indented paste",
            "snake_case_name and 2 * 3 * 4",
            "a < b, costs \$5 and \$10",
            "look in ~/a and ~/b",
            "<div>\nhello\n</div>",
            "[TODO]: fix",
            "/compact keep the plan",
            "[reviewer] looks fine",
        ).forEach { assertNull(it, userMarkdown(it)) }
    }

    @Test
    fun formattingIsRendered() {
        listOf(
            "**bold**",
            "*italic*",
            "~~gone~~",
            "run `ls`",
            "```\ncode\n```",
            "- one\n- two",
            "1. one\n2. two",
            "## Heading",
            "> quoted",
            "[docs](https://example.com)",
            "see https://example.com",
            "| a | b |\n|---|---|\n| 1 | 2 |",
        ).forEach { assertEquals(it, userMarkdown(it)) }
    }

    @Test
    fun typedCharactersSurviveInAFormattedMessage() {
        val typed = "**x** <tag>y</tag> costs \$5 and \$10 in ~/a and ~/b ![i](u)"
        val out = userMarkdown(typed)
        assertNotNull(out)
        assertEquals("x <tag>y</tag> costs \$5 and \$10 in ~/a and ~/b !i (u)", markdownToPlainText(out!!))
    }

    @Test
    fun htmlBlocksAndDefinitionsAreEscaped() {
        assertEquals("**x**\n\n\\<div>\nhello\n\\</div>", userMarkdown("**x**\n\n<div>\nhello\n</div>"))
        assertEquals("**x**\n\n\\[TODO]: fix", userMarkdown("**x**\n\n[TODO]: fix"))
    }

    @Test
    fun codeIsLeftAlone() {
        val typed = "`<a> \$x\$`\n\n```\n<div>\n[a]: b\n```"
        assertEquals(typed, userMarkdown(typed))
    }

    @Test
    fun slashCommandWithFormattedArguments() {
        val event = UserEvent(id = "1", command = SlashCommand("plan", "this:\n- one\n- two"))
        assertEquals("/plan this:\n- one\n- two", userMarkdown(event.displayText()))
    }
}
