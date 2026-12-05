package com.twentygx.tgxcode.ui.preview

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.data.model.PreviewTicket
import com.twentygx.tgxcode.data.preview.LinkAction
import com.twentygx.tgxcode.data.preview.PreviewFlow
import com.twentygx.tgxcode.data.preview.PreviewProblem
import com.twentygx.tgxcode.data.preview.PreviewStep
import com.twentygx.tgxcode.data.preview.isReservedPreviewUrl
import com.twentygx.tgxcode.data.preview.previewAddress
import com.twentygx.tgxcode.data.preview.previewLink
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.TgxType
import com.twentygx.tgxcode.ui.theme.tgx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A session's dev server, on the phone.
 *
 * The screen draws its own bar — back, the address, reload, close — in place of the
 * app's, because the page wants the height. Back goes back through the page's history
 * first, and leaves once there is none; close leaves at once, however deep a page has
 * gone. Only while there is history to walk does this take the system back gesture, so
 * leaving keeps its predictive animation.
 *
 * The WebView lives as long as the screen is composed. Across a rotation, or another
 * screen pushed over it, its history is saved and restored; the proxy's cookie is in
 * the WebView's own [CookieManager], so a restored page needs no new ticket.
 *
 * Nothing here logs a URL: the ticket's carries a credential.
 */
@Composable
fun PreviewScreen(
    sessionId: String,
    port: Int,
    ticket: suspend (Int, String) -> ApiResult<PreviewTicket>,
    onExternal: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var savedOrigin by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val external by rememberUpdatedState(onExternal)
    val session = rememberSaveable(saver = PreviewSession.Saver) { PreviewSession() }
    val controller = remember {
        PreviewController(
            flow = PreviewFlow(port, sessionId, ticket, origin = savedOrigin?.toHttpUrlOrNull()),
            session = session,
            scope = scope,
            onOrigin = { savedOrigin = it },
            onExternal = { external(it) },
        )
    }

    BackHandler(enabled = controller.canGoBack) { controller.back() }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        session.web?.onPause()
        CookieManager.getInstance().flush()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { session.web?.onResume() }

    Column(
        modifier
            .fillMaxSize()
            // The scaffold has already allowed for the navigation bar.
            .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .heightIn(min = Metrics.BarHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (controller.canGoBack) controller.back() else onClose() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                controller.address,
                style = TgxType.mono12,
                color = tgx.textMuted,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            IconButton(onClick = controller::reload) {
                Icon(Icons.Default.Refresh, contentDescription = "Reload")
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close preview")
            }
        }
        // A fixed slot, so the page does not jump each time a load starts or ends.
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (controller.opening) {
                LinearProgressIndicator(Modifier.fillMaxSize())
            } else if (controller.progress < 100) {
                LinearProgressIndicator(progress = { controller.progress / 100f }, modifier = Modifier.fillMaxSize())
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // A new WebView after its renderer died: the old one cannot be used again.
            key(controller.generation) {
                AndroidView(
                    factory = { context -> controller.create(context) },
                    onRelease = { controller.release(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            controller.problem?.let { PreviewProblemPanel(it, onRetry = controller::reload) }
        }
    }
}

/** Over the page, and opaque: what is under it is a refusal or nothing. */
@Composable
private fun PreviewProblemPanel(problem: PreviewProblem, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(problem.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        problem.detail?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = tgx.textMuted, textAlign = TextAlign.Center)
        }
        Button(onClick = onRetry) { Text("Try again") }
    }
}

/** The WebView, and its history while there is no WebView to hold it. */
private class PreviewSession(var history: Bundle? = null) {
    var web: WebView? = null

    fun snapshot(): Bundle? = web?.let { view -> Bundle().also { view.saveState(it) } } ?: history

    companion object {
        val Saver: Saver<PreviewSession, Bundle> = Saver(
            save = { it.snapshot() },
            restore = { PreviewSession(it) },
        )
    }
}

/** Joins [PreviewFlow] to a WebView, and holds what the bar draws. */
private class PreviewController(
    private val flow: PreviewFlow,
    private val session: PreviewSession,
    private val scope: CoroutineScope,
    private val onOrigin: (String) -> Unit,
    private val onExternal: (String) -> Unit,
) {
    var address by mutableStateOf(previewAddress(flow.origin?.toString(), flow.port))
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var progress by mutableIntStateOf(100)
        private set
    /** A ticket is being asked for. */
    var opening by mutableStateOf(false)
        private set
    var problem by mutableStateOf<PreviewProblem?>(null)
        private set
    var generation by mutableIntStateOf(0)
        private set

    /** The dev server's page last seen, to come back to after a new ticket. */
    private var page: String? = null
    private var job: Job? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context): WebView {
        val view = WebView(context)
        view.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        // The page gets JavaScript and storage, and no way to the phone: no file or
        // content access, and no `addJavascriptInterface`, ever.
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        view.webViewClient = client
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress
            }
        }
        session.web = view

        val restored = session.history?.takeIf { flow.origin != null }?.let { view.restoreState(it) }
        if (restored == null || restored.size == 0) {
            // Not after the renderer died: a page that kills it would do so for ever,
            // so that one waits for Try again.
            if (problem == null) fetch { flow.open(page) }
        } else {
            sync(view)
        }
        return view
    }

    fun release(view: WebView) {
        if (session.web === view) {
            session.history = session.snapshot()
            session.web = null
        }
        view.stopLoading()
        view.destroy()
        CookieManager.getInstance().flush()
    }

    fun back() {
        job?.cancel()
        opening = false
        problem = null
        session.web?.goBack()
    }

    /** Reload the page, or start again with a new ticket when there is no page to reload. */
    fun reload() {
        val view = session.web ?: return
        val url = view.url
        if (problem != null || url == null || url == "about:blank" || isReservedPreviewUrl(url)) {
            fetch { flow.open(page) }
        } else {
            job?.cancel()
            opening = false
            view.reload()
        }
    }

    private fun fetch(step: suspend () -> PreviewStep?) {
        job?.cancel()
        job = scope.launch {
            opening = true
            val next = step()
            opening = false
            when (next) {
                is PreviewStep.Load -> {
                    problem = null
                    flow.origin?.let { onOrigin(it.toString()) }
                    session.web?.loadUrl(next.url)
                }
                is PreviewStep.Fail -> problem = next.problem
                null -> Unit
            }
        }
    }

    private fun sync(view: WebView) {
        val url = view.url ?: return
        address = previewAddress(url, flow.port)
        canGoBack = view.canGoBack()
        if (url.startsWith("https://") && !isReservedPreviewUrl(url)) page = url
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (request.isForMainFrame && request.isRedirect) {
                flow.takeReturn(url)?.let {
                    view.loadUrl(it)
                    return true
                }
            }
            return when (val action = previewLink(url, flow.origin, request.isForMainFrame, request.hasGesture())) {
                LinkAction.Stay -> {
                    // Going somewhere else: whatever was being asked about is behind us.
                    if (request.isForMainFrame && !request.isRedirect) {
                        job?.cancel()
                        opening = false
                        problem = null
                    }
                    false
                }
                is LinkAction.Load -> {
                    view.loadUrl(action.url)
                    true
                }
                is LinkAction.External -> {
                    onExternal(action.url)
                    true
                }
                LinkAction.Block -> true
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = sync(view)

        override fun onPageFinished(view: WebView, url: String) {
            // In case the ticket's redirect arrived without being offered above.
            val wanted = flow.takeReturn(url)
            if (wanted != null) view.loadUrl(wanted) else sync(view)
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            if (!request.isForMainFrame) return
            val status = errorResponse.statusCode
            Tgx.d("preview :${flow.port}: HTTP $status")
            if (status == 401 || status == 403 || status == 404) {
                val url = request.url.toString()
                fetch { flow.onHttpError(status, url) }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            Tgx.d("preview :${flow.port}: load failed (${error.errorCode})")
            problem = flow.unreachable(error.description?.toString())
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url.toHttpUrlOrNull()?.host == flow.origin?.host) {
                problem = flow.unreachable("Its certificate was not accepted.")
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Unhandled, this takes the whole app with it.
            if (session.web === view) {
                session.web = null
                session.history = null
                job?.cancel()
                opening = false
                canGoBack = false
                problem = PreviewProblem("The page stopped", "The phone ended the process that was drawing it.")
                generation++
            }
            return true
        }
    }
}

/** Forgetting a pairing forgets what the previews kept with it: their cookies and storage. */
fun clearPreviewData() {
    runCatching {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }.onFailure { Tgx.w("could not clear preview data", it) }
}
