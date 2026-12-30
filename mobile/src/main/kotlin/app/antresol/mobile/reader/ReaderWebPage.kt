package app.antresol.mobile.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.antresol.core.reading.ReaderMessage
import app.antresol.core.reading.ReaderRequests
import app.antresol.core.reading.ReaderRequests.Served
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlin.math.abs

/**
 * The reader page in a web view. It is given only what [ReaderRequests] lists, from the app's assets and the downloaded
 * [book]: no network, no files, no navigation and no session. It talks through a message port handed to the page's main
 * window alone, so nothing of the app is within reach of the frames that show the book. [onGone]: this web view cannot
 * show the page any more.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class ReaderWebPage(
    context: Context,
    private val book: File,
    private val fileId: Long,
    private val onMessage: (ReaderMessage) -> Unit,
    onDrag: () -> Unit,
    private val onExternalLink: (String) -> Unit,
    private val onGone: () -> Unit,
) {
    private val assets = context.assets
    private var port: WebMessagePort? = null
    private var destroyed = false

    val view = WebView(context)

    /** Calls into the page. */
    val evaluate: (String) -> Unit = { script -> if (!destroyed) view.evaluateJavascript(script, null) }

    init {
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            domStorageEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setSupportZoom(false)
            setGeolocationEnabled(false)
            // The size of the text is the reader's own setting.
            textZoom = 100
        }
        view.overScrollMode = View.OVER_SCROLL_NEVER
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.webViewClient = Client()
        watchDrags(onDrag)
        view.loadUrl(ReaderRequests.PAGE)
    }

    /** A swipe turns the page inside the web page; only the touch says that it was the reader. */
    @SuppressLint("ClickableViewAccessibility")
    private fun watchDrags(onDrag: () -> Unit) {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var dragged = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> if (!dragged && abs(event.x - downX) > slop) {
                    dragged = true
                    onDrag()
                }
            }
            false
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        port?.close()
        view.destroy()
    }

    private fun connect() {
        if (port != null || destroyed) return
        val (ours, theirs) = view.createWebMessageChannel()
        ours.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(from: WebMessagePort, message: WebMessage) {
                message.data?.let(ReaderMessage::parse)?.let(onMessage)
            }
        })
        view.postWebMessage(WebMessage(HANDSHAKE, arrayOf(theirs)), Uri.parse(ReaderRequests.ORIGIN))
        port = ours
    }

    /** The main frame is not on the reader page: it goes back there. When the page itself fails, this web view is done with. */
    private fun lost(url: String) {
        if (destroyed) return
        if (url == ReaderRequests.PAGE) return onGone()
        port?.close()
        port = null
        view.stopLoading()
        view.loadUrl(ReaderRequests.PAGE)
    }

    /** What [url] gets; never null, so the web view asks nobody else. */
    internal fun respond(url: String): WebResourceResponse = runCatching {
        when (val served = ReaderRequests.serve(url, fileId)) {
            Served.Page -> {
                val page = assets.open("reader/index.html").use { it.reader().readText() }
                ok("text/html", page.replaceFirst("<head>", "<head><script src=\"${ReaderRequests.BRIDGE_PATH}\"></script>").byteInputStream())
            }
            Served.Bridge -> ok("text/javascript", assets.open("reader-bridge.js"))
            is Served.Script -> ok("text/javascript", assets.open(served.path))
            Served.Book -> ok("application/octet-stream", book.inputStream())
            Served.Refused -> null
        }
    }.getOrNull() ?: WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun ok(type: String, body: InputStream) = WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), body)

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse = respond(request.url.toString())

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            // The page shows each chapter in a frame of its own, loaded from memory.
            if (!request.isForMainFrame && request.url.scheme in FRAME_SCHEMES) return false
            ReaderRequests.externalLink(url, request.hasGesture())?.let(onExternalLink)
            return true
        }

        // Whatever took the reader page's place (an error page, a navigation nobody is asked about) is not left there.
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (url != ReaderRequests.PAGE) lost(url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) lost(request.url.toString())
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame) lost(request.url.toString())
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (url == ReaderRequests.PAGE) connect()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone()
            return true
        }
    }

    private companion object {
        const val HANDSHAKE = "antresol-reader-port"
        val FRAME_SCHEMES = setOf("blob", "about")
    }
}
