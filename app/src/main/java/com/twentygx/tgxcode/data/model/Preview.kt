package com.twentygx.tgxcode.data.model

import kotlinx.serialization.Serializable

@Serializable
data class PreviewTicketRequest(val port: Int, val sessionId: String? = null)

/**
 * The bridge's way into one dev server from the phone. [url] is
 * `https://<port>.<domain>/__tgx/enter?t=<ticket>`: good once, for a minute, and the
 * only thing the WebView is ever given. It trades it for a cookie of its own.
 */
@Serializable
data class PreviewTicket(
    val url: String,
    val port: Int = 0,
    val ticket: String = "",
    /** Epoch millis. */
    val expiresAt: Long = 0,
) {
    /** The ticket is a credential, and [url] carries it: neither reaches a log line. */
    override fun toString(): String = "PreviewTicket(port=$port, ticket=***, url=***, expiresAt=$expiresAt)"
}
