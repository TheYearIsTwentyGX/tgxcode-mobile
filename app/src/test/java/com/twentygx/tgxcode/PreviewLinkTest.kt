package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.preview.LinkAction
import com.twentygx.tgxcode.data.preview.isReservedPreviewUrl
import com.twentygx.tgxcode.data.preview.originOf
import com.twentygx.tgxcode.data.preview.previewAddress
import com.twentygx.tgxcode.data.preview.previewLink
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewLinkTest {

    private val origin = "https://5173.tgxcode.com/".toHttpUrl()

    private fun link(url: String, mainFrame: Boolean = true, gesture: Boolean = true) =
        previewLink(url, origin, mainFrame, gesture)

    @Test
    fun `the preview origin stays in the WebView`() {
        for (url in listOf(
            "https://5173.tgxcode.com/",
            "https://5173.tgxcode.com/a/b?c=1#d",
            "https://5173.TGXCODE.com:443/x",
            "blob:https://5173.tgxcode.com/0b1c",
            "about:blank",
        )) assertEquals(url, LinkAction.Stay, link(url))
    }

    @Test
    fun `other origins go to the system browser`() {
        for (url in listOf(
            "https://example.com/",
            "http://example.com/",
            "https://tgxcode.com/",
            "https://5174.tgxcode.com/",
            "https://5173.tgxcode.com:8443/",
            "https://5173.tgxcode.com.evil.example/",
            "https://5173.tgxcode.com@evil.example/",
            "http://localhost:3000/",
        )) {
            assertEquals(url, LinkAction.External(url), link(url))
            // A redirect has no tap behind it, and goes out the same way.
            assertEquals(url, LinkAction.External(url), link(url, gesture = false))
        }
    }

    @Test
    fun `this server under another name is loaded on the preview origin`() {
        for (host in listOf("localhost:5173", "127.0.0.1:5173", "0.0.0.0:5173", "[::1]:5173")) {
            assertEquals(host, LinkAction.Load("https://5173.tgxcode.com/a?b=1#c"), link("http://$host/a?b=1#c"))
        }
        assertEquals(LinkAction.Load("https://5173.tgxcode.com/a"), link("http://5173.tgxcode.com/a"))
    }

    @Test
    fun `a frame is not a link`() {
        assertEquals(LinkAction.Stay, link("https://example.com/embed", mainFrame = false, gesture = false))
        assertEquals(LinkAction.Stay, link("data:text/html,hi", mainFrame = false))
    }

    @Test
    fun `mail and phone numbers need a tap`() {
        assertEquals(LinkAction.External("mailto:a@example.com"), link("mailto:a@example.com"))
        assertEquals(LinkAction.External("tel:+100"), link("tel:+100"))
        assertEquals(LinkAction.Block, link("mailto:a@example.com", gesture = false))
        assertEquals(LinkAction.Block, link("tel:+100", mainFrame = false))
    }

    @Test
    fun `a page cannot reach the phone or this app`() {
        for (url in listOf(
            "tgxcode://session/abc",
            "intent://x#Intent;scheme=tgxcode;end",
            "file:///data/data/com.twentygx.tgxcode/",
            "content://media/external",
            "javascript:alert(1)",
            "market://details?id=x",
            "data:text/html,hi",
            "blob:https://example.com/0b1c",
            "nonsense",
        )) {
            assertEquals(url, LinkAction.Block, link(url))
        }
        assertEquals(LinkAction.Block, link("intent://x", mainFrame = false))
    }

    @Test
    fun `an origin has nothing after the port`() {
        assertEquals(
            "https://5173.tgxcode.com/",
            originOf("https://5173.tgxcode.com/__tgx/enter?t=abc".toHttpUrl()).toString(),
        )
    }

    @Test
    fun `the address bar shows the page, never a ticket`() {
        assertEquals(":5173", previewAddress(null, 5173))
        assertEquals("5173.tgxcode.com", previewAddress("https://5173.tgxcode.com/", 5173))
        assertEquals("5173.tgxcode.com/a?b=1#c", previewAddress("https://5173.tgxcode.com/a?b=1#c", 5173))
        assertEquals(
            "5173.tgxcode.com",
            previewAddress("https://5173.tgxcode.com/__tgx/enter?t=secret", 5173),
        )
        assertEquals(true, isReservedPreviewUrl("https://5173.tgxcode.com/__tgx/enter?t=secret"))
        assertEquals(false, isReservedPreviewUrl("https://5173.tgxcode.com/app/__tgx"))
    }
}
