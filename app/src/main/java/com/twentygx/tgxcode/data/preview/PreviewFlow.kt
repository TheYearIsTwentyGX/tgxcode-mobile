package com.twentygx.tgxcode.data.preview

import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.core.message
import com.twentygx.tgxcode.data.model.PreviewTicket
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

const val PREVIEW_OFF_MESSAGE =
    "Phone access is off — turn it on in Settings → Browser preview at your desk"

/** Why there is no page to show, in words for the screen. */
data class PreviewProblem(val title: String, val detail: String? = null)

sealed interface PreviewStep {
    /** Load [url] in the WebView. */
    class Load(val url: String) : PreviewStep {
        override fun toString(): String = "Load(***)"
    }

    data class Fail(val problem: PreviewProblem) : PreviewStep
}

/**
 * The ticket flow behind one preview screen, with no WebView in it.
 *
 * The WebView gets a ticket's URL and nothing else: never the bridge token. The proxy
 * answers that with its own cookie and a redirect to `/`. After that this only hears
 * about the main frame's refusals:
 *
 * - **401** — the cookie ran out, or the bridge token was rotated. A new ticket, then
 *   back to the page that was asked for.
 * - **403 / 404** — the proxy's (access off, no such server) or the dev server's own.
 *   Asking for a ticket tells them apart: if one is issued, the proxy is willing, so
 *   the page on screen is the dev server's and stays.
 *
 * A dev server can answer 401 for reasons of its own, so automatic re-tickets are
 * rationed: one per page per [RETRY_WINDOW_MILLIS], and [MAX_RETRIES] in all. Past
 * that the page is left as it is, and the reload button asks again.
 */
class PreviewFlow(
    val port: Int,
    private val sessionId: String,
    private val ticket: suspend (port: Int, sessionId: String) -> ApiResult<PreviewTicket>,
    /** Remembered across a rotation, when the WebView restores its page without a ticket. */
    origin: HttpUrl? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var origin: HttpUrl? = origin
        private set

    /** The page to go on to once the ticket's redirect has set the cookie. */
    private var returnTo: String? = null

    /** Automatic re-tickets: the page, and when. */
    private val retries = ArrayDeque<Pair<String, Long>>()

    /** A fresh ticket. [target] is the page to end up on; none means the server's `/`. */
    suspend fun open(target: String? = null): PreviewStep =
        when (val result = ticket(port, sessionId)) {
            is ApiResult.Ok -> enter(result.value, target)
            else -> PreviewStep.Fail(problemOf(result))
        }

    /**
     * The main frame answered [status] for [url]. Null leaves the page as it is.
     */
    suspend fun onHttpError(status: Int, url: String): PreviewStep? {
        if (status != 401 && status != 403 && status != 404) return null
        // The ticket's own URL is not a page to go back to; what it was on the way to is.
        val target = url.takeUnless(::isReservedPreviewUrl) ?: returnTo
        if (status != 401) {
            return when (val result = ticket(port, sessionId)) {
                is ApiResult.Ok -> null
                else -> PreviewStep.Fail(problemOf(result))
            }
        }
        val key = target.orEmpty()
        val now = clock()
        retries.removeAll { now - it.second >= RETRY_WINDOW_MILLIS }
        if (retries.size >= MAX_RETRIES || retries.any { it.first == key }) return null
        val step = open(target)
        if (step is PreviewStep.Load) retries.addLast(key to now)
        return step
    }

    /**
     * The ticket's redirect is about to land on `/`, with the cookie set: the page that
     * was asked for, to load instead. Null when there is nowhere else to go.
     */
    fun takeReturn(url: String): String? {
        val wanted = returnTo ?: return null
        if (url != origin?.toString()) return null
        returnTo = null
        return wanted
    }

    /** The WebView could not load the page at all: no answer, rather than a refusal. */
    fun unreachable(description: String?): PreviewProblem {
        val host = origin?.host ?: "the preview address"
        return PreviewProblem(
            "Can't reach $host",
            listOfNotNull(
                description?.takeIf { it.isNotBlank() },
                "Previews need a wildcard DNS record for the domain, pointing at the same " +
                    "Cloudflare tunnel as the bridge.",
            ).joinToString("\n\n"),
        )
    }

    private fun enter(answer: PreviewTicket, target: String?): PreviewStep {
        val url = answer.url.toHttpUrlOrNull()
        // HTTPS because the proxy's cookie is `Secure`, and the WebView would drop it
        // otherwise; the port's own label because that is the only host a ticket works on.
        if (url == null || url.scheme != "https" || url.host.substringBefore('.') != port.toString()) {
            return PreviewStep.Fail(PreviewProblem("The bridge sent an address this app won't open"))
        }
        val root = originOf(url)
        origin = root
        returnTo = target?.takeIf {
            it != root.toString() && !isReservedPreviewUrl(it) &&
                previewLink(it, root, mainFrame = true, gesture = false) == LinkAction.Stay
        }
        return PreviewStep.Load(answer.url)
    }

    private fun problemOf(result: ApiResult<*>): PreviewProblem {
        if (result !is ApiResult.Http) return PreviewProblem("Couldn't open :$port", result.message())
        return when {
            result.status == 403 && saysOff(result.body) -> PreviewProblem(PREVIEW_OFF_MESSAGE)
            result.status == 401 -> PreviewProblem("This phone isn't paired", "Pair it again in Settings.")
            result.status == 404 -> PreviewProblem("Nothing to open on :$port", result.message())
            else -> PreviewProblem("Couldn't open :$port", result.message())
        }
    }

    private fun saysOff(body: String?): Boolean = runCatching {
        (AppJson.parseToJsonElement(body.orEmpty()) as JsonObject)["off"]?.jsonPrimitive?.booleanOrNull
    }.getOrNull() == true

    companion object {
        const val RETRY_WINDOW_MILLIS = 60_000L
        const val MAX_RETRIES = 3
    }
}
