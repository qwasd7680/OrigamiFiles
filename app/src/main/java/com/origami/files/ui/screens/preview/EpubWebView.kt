package com.origami.files.ui.screens.preview

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.origami.files.data.EpubBook
import com.origami.files.data.EpubContent
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.util.UUID

private const val POLICY = "default-src 'none'; script-src 'none'; style-src 'self' 'unsafe-inline'; " +
    "img-src 'self' data:; font-src 'self' data:; base-uri 'none'; form-action 'none'; frame-src 'none'"

private val responseHeaders = mapOf(
    "Content-Security-Policy" to POLICY,
    "X-Content-Type-Options" to "nosniff",
    "Cache-Control" to "no-store",
    "Referrer-Policy" to "no-referrer",
)

private class ChapterClient(
    private val book: EpubBook,
    private val document: EpubContent.Styled,
    private val measureScript: String,
    private val onReady: (List<EpubPage>) -> Unit,
    private val onFailure: () -> Unit,
) : WebViewClient() {
    private val host = "book-${UUID.randomUUID()}.invalid"
    val url = Uri.Builder().scheme("https").authority(host).path("/" + document.path).build().toString()
    var released = false
    var renderedPage = -1
    private var measured = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val uri = request.url
        fun blocked() = WebResourceResponse(
            "text/plain", "utf-8", 403, "Blocked", responseHeaders, ByteArrayInputStream(ByteArray(0)),
        )
        if (uri.scheme != "https" || uri.authority != host || request.method != "GET") return blocked()
        val path = uri.path?.removePrefix("/") ?: return blocked()
        if (request.isForMainFrame) {
            if (path != document.path) return blocked()
            return WebResourceResponse(
                "text/html", "utf-8", 200, "OK", responseHeaders, document.html.byteInputStream(),
            )
        }
        val resource = runCatching { book.resource(path) }.getOrNull() ?: return blocked()
        return WebResourceResponse(
            resource.mime, if (resource.mime == "text/css") "utf-8" else null,
            200, "OK", responseHeaders, resource.bytes.inputStream(),
        )
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!released && request.isForMainFrame) onFailure()
    }

    override fun onPageFinished(view: WebView, url: String) {
        if (released || measured || Uri.parse(url).authority != host) return
        measure(view)
    }

    private fun measure(view: WebView) {
        if (released || measured) return
        view.evaluateJavascript(measureScript) { result ->
            if (released || measured) return@evaluateJavascript
            if (result == "false") {
                view.postDelayed({ measure(view) }, 50)
                return@evaluateJavascript
            }
            measured = true
            val pages = runCatching {
                val offsets = JSONArray(result)
                List(offsets.length()) { EpubPage.Styled(offsets.getInt(it)) }
            }.getOrNull()
            if (pages.isNullOrEmpty()) onFailure() else onReady(pages)
        }
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        if (!released) onFailure()
        return true
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun EpubWebView(
    book: EpubBook,
    document: EpubContent.Styled,
    measureScript: String,
    page: Int?,
    zoomPercent: Int,
    onReady: (List<EpubPage>) -> Unit,
    onFailure: () -> Unit,
) {
    val ready by rememberUpdatedState(onReady)
    val fail by rememberUpdatedState(onFailure)
    val client = remember(document) { ChapterClient(book, document, measureScript, { ready(it) }, { fail() }) }
    if (page == null) {
        LaunchedEffect(client) {
            delay(15_000)
            fail()
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            // A device with a missing WebView provider can still use the native reader.
            FrameLayout(context).apply {
                val web = runCatching { WebView(context) }.getOrNull()
                if (web == null) {
                    post { if (!client.released) fail() }
                } else {
                    addView(web, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                    ))
                    web.settings.apply {
                        // Only the app's pagination script is evaluated. CSP prohibits all book scripts.
                        javaScriptEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkLoads = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        setSupportZoom(false)
                        textZoom = if (document.fixed) 100 else zoomPercent
                    }
                    web.setBackgroundColor(Color.WHITE)
                    web.isVerticalScrollBarEnabled = false
                    web.isHorizontalScrollBarEnabled = false
                    web.webViewClient = client
                    web.loadUrl(client.url)
                }
            }
        },
        update = { host ->
            val web = host.getChildAt(0) as? WebView ?: return@AndroidView
            web.alpha = if (page == null) 0f else 1f
            if (page != null && page != client.renderedPage) {
                client.renderedPage = page
                web.evaluateJavascript("window.origamiPage($page)", null)
            }
        },
        onRelease = { host ->
            client.released = true
            val web = host.getChildAt(0) as? WebView ?: return@AndroidView
            host.removeView(web)
            web.destroy()
        },
    )
}
