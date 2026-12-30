package app.antresol.core.reading

import java.net.URI

/**
 * What the reader's web view may load. Everything it shows comes from the app itself under one made-up origin: the
 * page's files from the app's assets and the book from the copy already downloaded. The web view never gets the
 * server's address or the session.
 */
object ReaderRequests {
    private const val HOST = "appassets.androidplatform.net"
    const val ORIGIN = "https://$HOST"
    const val PAGE = "$ORIGIN/reader/index.html"

    /** The script that gives the page its way to talk to the app; added to [PAGE] when it is served. */
    const val BRIDGE_PATH = "/android-bridge.js"

    private val SCRIPT = Regex("/reader/assets/[A-Za-z0-9_-]+\\.js")

    fun bookUrl(fileId: Long): String = "$ORIGIN/book/$fileId"

    sealed interface Served {
        data object Page : Served
        data object Bridge : Served

        /** A script of the page; [path] is under the app's assets. */
        data class Script(val path: String) : Served

        /** The book that is open. */
        data object Book : Served

        data object Refused : Served
    }

    /** What the request for [url] gets while the book [fileId] is open. Anything not listed gets nothing. */
    fun serve(url: String, fileId: Long): Served {
        val uri = runCatching { URI(url) }.getOrNull() ?: return Served.Refused
        if (uri.scheme != "https" || uri.rawAuthority != HOST || uri.rawQuery != null) return Served.Refused
        val path = uri.rawPath ?: return Served.Refused
        return when {
            path == "/reader/index.html" -> Served.Page
            path == BRIDGE_PATH -> Served.Bridge
            path == "/book/$fileId" -> Served.Book
            SCRIPT.matches(path) -> Served.Script(path.removePrefix("/"))
            else -> Served.Refused
        }
    }

    /**
     * The web view itself never navigates. An ordinary web link of a book that the reader tapped is returned, to be
     * opened by the phone's browser; anything else is dropped.
     */
    fun externalLink(url: String, userGesture: Boolean): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        return url.takeIf { userGesture && scheme in setOf("http", "https") && !uri.rawAuthority.isNullOrEmpty() && uri.host != HOST }
    }
}
