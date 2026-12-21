package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.net.PairingInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A scanned QR code goes through the parser the paste field and the share intent use.
 * The desktop's code encodes exactly `<origin>/pair?token=<token>`.
 */
class QrPairingTest {

    private val token = "AbCdEf0123456789_-AbCdEf0123456789_-AbC" // 39 base64url characters

    @Test
    fun `a pairing link scans to its origin and token`() {
        val parsed = PairingInput.parseScanned("https://tgxcode.com/pair?token=$token")!!
        assertEquals("https://tgxcode.com", parsed.origin)
        assertEquals(token, parsed.token)
        assertNull(parsed.note)
    }

    @Test
    fun `a scan reads exactly what the same text pasted reads`() {
        val link = "https://tg-dylanh.taild5c420.ts.net/pair?token=$token"
        assertEquals(PairingInput.parse(link), PairingInput.parseScanned(link))
    }

    @Test
    fun `surrounding whitespace and a trailing newline do not matter`() {
        val parsed = PairingInput.parseScanned("  \n\thttps://tgxcode.com/pair?token=$token \r\n")
        assertNotNull(parsed)
        assertEquals("https://tgxcode.com", parsed!!.origin)
        assertEquals(token, parsed.token)
    }

    @Test
    fun `junk is not a pairing link`() {
        assertNull(PairingInput.parseScanned(""))
        assertNull(PairingInput.parseScanned("   "))
        assertNull(PairingInput.parseScanned("not a link at all"))
        assertNull(PairingInput.parseScanned("WIFI:T:WPA;S:cafe;P:hunter2;;"))
    }

    @Test
    fun `a link that carries no token is not a pairing link`() {
        // Fine to paste (the origin alone fills the form), but a camera sees every QR code.
        assertNull(PairingInput.parseScanned("https://example.com/menu"))
        assertNull(PairingInput.parseScanned("https://tgxcode.com/pair?token="))
        assertNull(PairingInput.parseScanned("tgxcode.com"))
    }

    @Test
    fun `an odd token still scans, with the parser's own warning`() {
        val parsed = PairingInput.parseScanned("https://tgxcode.com/pair?token=short")!!
        assertEquals("short", parsed.token)
        assertNotNull(parsed.note)
    }
}
