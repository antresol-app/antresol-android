package app.antresol.core.reading

import app.antresol.core.reading.ReaderRequests.Served
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the reader's web view is given and where it may go. */
class ReaderRequestsTest {
    private val origin = ReaderRequests.ORIGIN

    @Test
    fun onlyThePageItsScriptsAndTheOpenBookAreServed() {
        assertEquals(Served.Page, ReaderRequests.serve(ReaderRequests.PAGE, 7))
        assertEquals(Served.Bridge, ReaderRequests.serve("$origin/android-bridge.js", 7))
        assertEquals(Served.Script("reader/assets/epub-DUlXqKcj.js"), ReaderRequests.serve("$origin/reader/assets/epub-DUlXqKcj.js", 7))
        assertEquals(Served.Book, ReaderRequests.serve(ReaderRequests.bookUrl(7), 7))
    }

    @Test
    fun nothingElseIsServed() {
        val urls = listOf(
            "$origin/book/8",
            "$origin/book/7?token=x",
            "$origin/book/../book/7",
            "$origin/reader/assets/../../secret.js",
            "$origin/reader/assets/%2e%2e/x.js",
            "$origin/reader/assets/a/b.js",
            "$origin/reader/NOTICE.txt",
            "$origin/api/me",
            "$origin:8443/reader/index.html",
            "https://user@appassets.androidplatform.net/reader/index.html",
            "http://appassets.androidplatform.net/reader/index.html",
            "https://example.com/reader/index.html",
            "file:///android_asset/reader/index.html",
            "content://media/1",
            "not a url",
        )
        for (url in urls) assertEquals(url, Served.Refused, ReaderRequests.serve(url, 7))
    }

    @Test
    fun onlyATappedWebOrMailLinkLeavesTheReader() {
        assertEquals("https://example.com/a", ReaderRequests.externalLink("https://example.com/a", userGesture = true))
        assertEquals("mailto:a@example.com", ReaderRequests.externalLink("mailto:a@example.com", userGesture = true))
        assertNull(ReaderRequests.externalLink("https://example.com/a", userGesture = false))
        assertNull(ReaderRequests.externalLink(ReaderRequests.PAGE, userGesture = true))
        for (url in listOf("intent://x#Intent;end", "javascript:alert(1)", "file:///sdcard/a", "antresol://play/1", "tel:1")) {
            assertNull(url, ReaderRequests.externalLink(url, userGesture = true))
        }
    }
}
