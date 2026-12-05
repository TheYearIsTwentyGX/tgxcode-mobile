package com.twentygx.tgxcode.data.preview

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What the preview WebView does with a URL, and what its address bar says. Plain
 * functions, so the rules are tested on the JVM.
 */

/** Paths under this are the proxy's own; `enter` is the one that carries a ticket. */
private const val RESERVED = "__tgx"

private val LOOPBACK = setOf("localhost", "127.0.0.1", "0.0.0.0", "::1")

/** Handed to whatever app takes them, and only when a person tapped. */
private val HAND_OFF_SCHEMES = setOf("mailto", "tel", "sms", "geo")

sealed interface LinkAction {
    /** The WebView loads it. */
    data object Stay : LinkAction
    /** The WebView loads [url] instead. */
    data class Load(val url: String) : LinkAction
    /** The system browser, or whatever app takes it. */
    data class External(val url: String) : LinkAction
    data object Block : LinkAction
}

/**
 * The external-link policy.
 *
 * The WebView holds one dev server's cookie and shows one origin; another origin goes
 * to the system browser. A frame inside the page is not a link, so it loads where it
 * is. A page's own `http://localhost:<port>` link means *this server*, which on the
 * phone is the preview origin — the same rewrite the bridge makes to a `Location`.
 *
 * Anything that is not the web, mail or a phone number is dropped: `intent:` and
 * `tgxcode:` would let a page drive apps on the phone, this one included.
 *
 * @param origin the preview origin, from the ticket's URL
 */
fun previewLink(url: String, origin: HttpUrl?, mainFrame: Boolean, gesture: Boolean): LinkAction {
    val scheme = url.substringBefore(':', "").lowercase()
    return when (scheme) {
        "http", "https" -> {
            val target = url.toHttpUrlOrNull() ?: return LinkAction.Block
            when {
                origin != null && target.sameOrigin(origin) -> LinkAction.Stay
                !mainFrame -> LinkAction.Stay
                origin != null && target.isSameServer(origin) -> LinkAction.Load(
                    target.newBuilder().scheme(origin.scheme).host(origin.host).port(origin.port).build().toString(),
                )
                else -> LinkAction.External(url)
            }
        }
        "blob" -> {
            val inner = url.substring(5).toHttpUrlOrNull()
            if (!mainFrame || (inner != null && origin != null && inner.sameOrigin(origin))) {
                LinkAction.Stay
            } else {
                LinkAction.Block
            }
        }
        "about" -> LinkAction.Stay
        "data" -> if (mainFrame) LinkAction.Block else LinkAction.Stay
        in HAND_OFF_SCHEMES -> if (mainFrame && gesture) LinkAction.External(url) else LinkAction.Block
        else -> LinkAction.Block
    }
}

private fun HttpUrl.sameOrigin(other: HttpUrl) =
    scheme == other.scheme && host == other.host && port == other.port

/**
 * This dev server under another name: its loopback address on its own port, or its
 * public hostname over plain HTTP. The port is the first label of [origin]'s host.
 */
private fun HttpUrl.isSameServer(origin: HttpUrl): Boolean {
    val devPort = origin.host.substringBefore('.').toIntOrNull()
    return (host in LOOPBACK && port == devPort) || (scheme == "http" && host == origin.host)
}

/** The scheme, host and port of [url], with nothing after them. */
fun originOf(url: HttpUrl): HttpUrl =
    url.newBuilder().encodedPath("/").query(null).fragment(null).build()

/** Whether [url] is one of the proxy's own paths rather than the dev server's. */
fun isReservedPreviewUrl(url: String): Boolean =
    url.toHttpUrlOrNull()?.pathSegments?.firstOrNull() == RESERVED

/**
 * The address bar's text: host and path, without the scheme. A proxy path shows the
 * host alone, so a ticket is never on screen.
 */
fun previewAddress(url: String?, port: Int): String {
    val parsed = url?.toHttpUrlOrNull() ?: return ":$port"
    val host = if (parsed.port == HttpUrl.defaultPort(parsed.scheme)) parsed.host else "${parsed.host}:${parsed.port}"
    if (isReservedPreviewUrl(url)) return host
    val rest = buildString {
        append(parsed.encodedPath)
        parsed.encodedQuery?.let { append('?').append(it) }
        parsed.encodedFragment?.let { append('#').append(it) }
    }
    return if (rest == "/") host else host + rest
}
