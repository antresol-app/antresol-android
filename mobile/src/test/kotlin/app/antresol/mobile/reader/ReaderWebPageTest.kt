package app.antresol.mobile.reader

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.reading.ReaderRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The web view the book is shown in: what it is allowed, what it is served and where it may go. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ReaderWebPageTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val outside = mutableListOf<String>()
    private var gone = 0

    private fun page(): ReaderWebPage = ReaderWebPage(
        ApplicationProvider.getApplicationContext<Context>(),
        folder.newFile("700.book").apply { writeText("book text") },
        700,
        onMessage = {},
        onDrag = {},
        onExternalLink = { outside += it },
        onGone = { gone++ },
    )

    private fun ReaderWebPage.body(url: String): Pair<Int, String> =
        respond(url).let { it.statusCode to it.data.use { data -> data.reader().readText() } }

    @Test
    fun theWebViewHasNoNetworkAndNoFiles() {
        val settings = page().view.settings
        assertTrue(settings.javaScriptEnabled)
        assertTrue(settings.blockNetworkLoads)
        assertFalse(settings.allowFileAccess)
        assertFalse(settings.allowContentAccess)
        assertFalse(settings.domStorageEnabled)
    }

    @Test
    fun thePageItsScriptsAndTheBookComeFromTheApp() {
        val page = page()
        val (status, html) = page.body(ReaderRequests.PAGE)
        assertEquals(200, status)
        assertTrue("the policy that stops a book's scripts", "script-src 'self' vault-reader:" in html)
        val bridge = html.indexOf("<script src=\"/android-bridge.js\"></script>")
        assertTrue("the bridge is before the page's own script", bridge in 0 until html.indexOf("type=\"module\""))
        assertTrue(page.body(ReaderRequests.ORIGIN + ReaderRequests.BRIDGE_PATH).second.contains("antresol-reader-port"))
        val entry = Regex("src=\"\\./(assets/[^\"]+)\"").find(html)!!.groupValues[1]
        assertEquals(200, page.body("${ReaderRequests.ORIGIN}/reader/$entry").first)
        assertEquals(200 to "book text", page.body(ReaderRequests.bookUrl(700)))
    }

    @Test
    fun everythingElseIsRefusedInsteadOfBeingAskedFor() {
        val page = page()
        for (url in listOf("https://example.com/pixel.png", "http://192.0.2.1/api/me", ReaderRequests.bookUrl(701), "${ReaderRequests.ORIGIN}/reader/assets/nothing.js")) {
            assertEquals(url, 404 to "", page.body(url))
        }
    }

    private fun request(url: String, mainFrame: Boolean = true) = object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test
    fun theReaderIsNeverLeftOnAnErrorPage() {
        val view = page().view
        val client = shadowOf(view).webViewClient
        val notFound = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream())

        view.loadUrl("about:blank")
        client.onReceivedHttpError(view, request("${ReaderRequests.ORIGIN}/form"), notFound)
        assertEquals(ReaderRequests.PAGE, shadowOf(view).lastLoadedUrl)

        view.loadUrl("about:blank")
        client.onPageStarted(view, "data:text/html,x", null)
        assertEquals(ReaderRequests.PAGE, shadowOf(view).lastLoadedUrl)

        // A frame of the book that fails is the book's own business.
        view.loadUrl("about:blank")
        client.onReceivedHttpError(view, request("${ReaderRequests.ORIGIN}/x", mainFrame = false), notFound)
        assertEquals("about:blank", shadowOf(view).lastLoadedUrl)
        assertEquals(0, gone)

        // The reader page itself failing is the end of this web view.
        client.onReceivedHttpError(view, request(ReaderRequests.PAGE), notFound)
        assertEquals(1, gone)
    }

    @Test
    fun theWebViewItselfGoesNowhere() {
        val view = page().view
        val client = shadowOf(view).webViewClient
        fun asked(url: String, mainFrame: Boolean = true, gesture: Boolean = true) = client.shouldOverrideUrlLoading(
            view,
            object : WebResourceRequest {
                override fun getUrl() = Uri.parse(url)
                override fun isForMainFrame() = mainFrame
                override fun isRedirect() = false
                override fun hasGesture() = gesture
                override fun getMethod() = "GET"
                override fun getRequestHeaders() = emptyMap<String, String>()
            },
        )
        assertTrue(asked("https://example.com/about"))
        assertTrue(asked("https://example.com/redirect", gesture = false))
        assertTrue(asked("intent://x#Intent;end"))
        assertTrue(asked("https://example.com/frame", mainFrame = false, gesture = false))
        assertFalse("a chapter's frame loads from memory", asked("blob:${ReaderRequests.ORIGIN}/1", mainFrame = false))
        assertEquals(listOf("https://example.com/about"), outside)
    }
}
