package app.antresol.ui.trailers

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import app.antresol.core.api.ServerLanguage
import java.util.Locale
import app.antresol.ui.theme.AntresolColors

/**
 * Trailers of servers that do not play them themselves (no `play`: public servers, trailers off):
 * the official YouTube IFrame player in a full-screen WebView inside the app.
 *
 * YouTube refuses embeds without a referrer (player error 153) and those whose referrer is its own
 * site (error 152-4, «embedder identity denied»): an app's WebView has to send `https://` + the app's
 * id (YouTube API Services, Required Minimum Functionality: API Client Identity). So the page is
 * loaded with `loadDataWithBaseURL` under [origin] (the WebView then sends it as the Referer) and
 * the player is told the same `origin`. The iframe itself comes from the privacy-enhanced host [EMBED_HOST].
 */
object TrailerEmbed {
    /** The page's base URL and the player's `origin` for the app [packageName]: `https://` + the id in lower case. */
    fun origin(packageName: String): String = "https://" + packageName.lowercase()

    /** The IFrame API's script. */
    const val API = "https://www.youtube.com/iframe_api"

    /** Where the IFrame API builds the player iframe: `<host>/embed/<key>?autoplay=1&playsinline=1&rel=0…`. */
    const val EMBED_HOST = "https://www.youtube-nocookie.com"

    /** The name of the page's bridge to [TrailerEmbedState]. */
    const val BRIDGE = "AntresolTrailer"

    /** Video ids are short URL-safe base64; anything else never reaches the page. */
    private val KEY = Regex("^[A-Za-z0-9_-]{1,64}$")

    fun isValidKey(key: String): Boolean = KEY.matches(key)

    /** A two-letter language code: it goes into the page's script. */
    private val LANGUAGE = Regex("^[a-z]{2}$")

    /**
     * Whether the device has a working WebView (some TVs ship without one): without it the
     * trailer opens outside, in the YouTube app or the browser ([Trailers.open]).
     */
    fun isAvailable(): Boolean = try {
        CookieManager.getInstance()
        true
    } catch (e: Throwable) {
        false
    }

    /**
     * The player page for [key] (a valid key, see [isValidKey]) under [origin]: the IFrame API fills the page,
     * starts playing at once and reports playing, ended and errors to [BRIDGE]; [TOGGLE_JS]
     * pauses or resumes it. Every report carries [load], the number of this load of the page, and
     * the page says that it runs before anything else: what an earlier load still reports is told apart.
     * The player's own texts (its controls, its error messages) are in [language] (`hl`: "en" or "ru", the app's
     * interface language), not in the device's.
     */
    fun html(key: String, origin: String, load: Int = 0, language: String = ServerLanguage.EN): String {
        require(isValidKey(key)) { "Invalid trailer key" }
        require(language.matches(LANGUAGE)) { "Invalid language" }
        return """
            <!doctype html>
            <html><head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>html,body{margin:0;width:100%;height:100%;background:#000;overflow:hidden}#player{position:absolute;top:0;left:0;width:100%;height:100%;border:0}</style>
            <script>$BRIDGE.onPage($load);</script>
            </head><body>
            <div id="player"></div>
            <script>
            var player;
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                host: '$EMBED_HOST',
                videoId: '$key',
                width: '100%', height: '100%',
                playerVars: { autoplay: 1, playsinline: 1, rel: 0, hl: '$language', origin: '$origin' },
                events: {
                  onReady: function (e) { e.target.playVideo(); },
                  onStateChange: function (e) { $BRIDGE.onState($load, e.data); },
                  onError: function (e) { $BRIDGE.onError($load, e.data); }
                }
              });
            }
            function antresolToggle() {
              if (!player || !player.getPlayerState) return;
              if (player.getPlayerState() === 1) player.pauseVideo(); else player.playVideo();
            }
            </script>
            <script src="$API"></script>
            </body></html>
        """.trimIndent()
    }

    /** Pauses a playing trailer, resumes a paused one. */
    const val TOGGLE_JS = "antresolToggle()"

    /** Pauses the trailer (the app left the screen); the viewer resumes it. */
    const val PAUSE_JS = "if (window.player && player.pauseVideo) player.pauseVideo()"
}

/** What the embedded trailer player shows. */
sealed interface EmbedPhase {
    data object Loading : EmbedPhase
    data object Playing : EmbedPhase

    /** The player reported an error (its numeric code), or the page did not load. */
    data class Failed(val code: Int) : EmbedPhase

    /** Played to the end: the screen closes. */
    data object Finished : EmbedPhase
}

/** The state of one embedded trailer, fed by the page's bridge; [reload] after an error. */
class TrailerEmbedState(val key: String) {
    var phase: EmbedPhase by mutableStateOf(if (TrailerEmbed.isValidKey(key)) EmbedPhase.Loading else EmbedPhase.Failed(INVALID_KEY))
        internal set

    internal var webView: WebView? = null
    private val main = Handler(Looper.getMainLooper())

    /** Changes when the WebView died: [TrailerEmbedView] builds a new one, which «Try again» loads. */
    internal var generation by mutableIntStateOf(0)
        private set

    /** Play/pause through the IFrame API (TV: OK on the remote). */
    fun toggle() {
        webView?.evaluateJavascript(TrailerEmbed.TOGGLE_JS, null)
    }

    /** The app was left while the player was loading and its page was dropped; [onStart] loads it again. */
    private var dropped = false

    /**
     * The app went to the background: the player is paused and the WebView stops its work. While the
     * player is still loading there is nothing to pause yet, and it would start by itself once loaded
     * (a paused WebView still runs its scripts) and play behind the launcher: the page is dropped.
     */
    internal fun onStop() {
        val view = webView ?: return
        if (phase == EmbedPhase.Loading) {
            dropped = true
            view.stopLoading()
            view.loadUrl("about:blank")
        } else {
            view.evaluateJavascript(TrailerEmbed.PAUSE_JS, null)
        }
        view.onPause()
    }

    /**
     * Back in front: the WebView works again; the trailer stays paused until the viewer resumes it,
     * and one that was left while loading is loaded (and starts) now.
     */
    internal fun onStart() {
        val view = webView ?: return
        view.onResume()
        if (dropped) {
            dropped = false
            if (phase == EmbedPhase.Loading) load(view)
        }
    }

    fun reload() {
        if (!TrailerEmbed.isValidKey(key)) return
        phase = EmbedPhase.Loading
        webView?.let(::load)
    }

    /** The number of the page's last load, and of the last load whose page said that it runs. */
    internal var loads = 0
        private set
    private var running = 0

    internal fun load(view: WebView) {
        val origin = TrailerEmbed.origin(view.context.packageName)
        val language = ServerLanguage.from(Locale.getDefault().toLanguageTag())
        view.loadDataWithBaseURL("$origin/", TrailerEmbed.html(key, origin, ++loads, language), "text/html", "utf-8", null)
    }

    /**
     * The page or the IFrame API's script did not load (main thread). Not for a page dropped in the
     * background, whose cancelled loads may be reported: it is not the player any more. Such a
     * report may also come late, after the return loaded the page again: until the new page runs
     * (it has nothing of its own to fail before that) a failure is the old page's.
     */
    internal fun onPageFailed() {
        if (dropped || running != loads) return
        webView?.keepScreenOn = false
        phase = EmbedPhase.Failed(NETWORK_ERROR)
    }

    /**
     * [view] is the WebView of this state now. The screen stays on while the player loads (then the
     * bridge follows the player's state); a view built for the error card (after a dead renderer) lets it sleep.
     */
    internal fun attach(view: WebView) {
        webView = view
        view.keepScreenOn = phase == EmbedPhase.Loading
        if (phase == EmbedPhase.Loading) load(view)
    }

    /**
     * The WebView's renderer process is gone (the system killed it for memory, or it crashed). The
     * WebView cannot be used any more; the screen drops it for a new one and shows the error, so the
     * app lives on and «Try again» works. A report of an earlier, already replaced view changes nothing.
     */
    internal fun onRendererGone(view: WebView) {
        if (webView !== view) return
        webView = null
        dropped = false
        view.keepScreenOn = false
        phase = EmbedPhase.Failed(RENDERER_GONE)
        generation++
    }

    /** The page's bridge; WebView calls it on a background thread. */
    internal val bridge = Bridge()

    internal inner class Bridge {
        @JavascriptInterface
        fun onPage(load: Int) {
            main.post { if (load == loads) running = load }
        }

        @JavascriptInterface
        fun onState(load: Int, state: Int) {
            main.post {
                // A page dropped in the background may still report (also after the page was loaded
                // again): it is not the player any more.
                if (dropped || load != loads) return@post
                // The screen stays on while the trailer plays (or is about to), as in the other players.
                webView?.keepScreenOn = state == STATE_PLAYING || state == STATE_BUFFERING
                when (state) {
                    STATE_PLAYING -> phase = EmbedPhase.Playing
                    STATE_ENDED -> phase = EmbedPhase.Finished
                }
            }
        }

        @JavascriptInterface
        fun onError(load: Int, code: Int) {
            main.post {
                if (dropped || load != loads) return@post
                webView?.keepScreenOn = false
                phase = EmbedPhase.Failed(code)
            }
        }
    }

    private companion object {
        const val STATE_ENDED = 0
        const val STATE_PLAYING = 1
        const val STATE_BUFFERING = 3
        const val INVALID_KEY = -1
        const val NETWORK_ERROR = -2
        const val RENDERER_GONE = -3
    }
}

/**
 * The full-screen WebView of [state]: JavaScript on, autoplay without a tap, black behind the
 * picture. It never takes focus (the screen's own keys drive it), never leaves the player page for a
 * link tapped in it, is paused while the app is in the
 * background (a WebView left alone keeps playing its sound) and is destroyed with the screen.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerEmbedView(state: TrailerEmbedState, modifier: Modifier = Modifier) {
    LifecycleStartEffect(state) {
        state.onStart()
        onStopOrDispose { state.onStop() }
    }
    key(state.generation) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(AntresolColors.Letterbox.toArgb())
                    isFocusable = false
                    isFocusableInTouchMode = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    webViewClient = EmbedClient(state)
                    addJavascriptInterface(state.bridge, TrailerEmbed.BRIDGE)
                    state.attach(this)
                }
            },
            onRelease = { view ->
                if (state.webView === view) state.webView = null
                view.stopLoading()
                view.removeJavascriptInterface(TrailerEmbed.BRIDGE)
                view.destroy()
            },
            modifier = modifier,
        )
    }
}

internal class EmbedClient(private val state: TrailerEmbedState) : WebViewClient() {
    // The page is the player and nothing else: a link tapped in it (the video's title, the
    // YouTube logo) would replace the player with a web site that has no way back. The
    // player's own frame still loads.
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
        request.isForMainFrame

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        // Only the page itself failing counts (no network); a failed ad or image does not.
        if (request.isForMainFrame || request.url.toString().endsWith("/iframe_api")) state.onPageFailed()
    }

    // Without this answer the system kills the whole app along with the WebView's renderer (on a
    // TV box that is short of memory it happens while the video buffer is large).
    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        view?.let(state::onRendererGone)
        return true
    }
}
