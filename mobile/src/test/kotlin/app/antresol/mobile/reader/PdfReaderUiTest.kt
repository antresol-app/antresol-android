package app.antresol.mobile.reader

import android.graphics.Point
import android.graphics.pdf.PdfRenderer
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.playback.PendingWrites
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** The PDF reader: its bar without a touch, pages that say which they are, and a zoomed page drawn for its zoom. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xhdpi", shadows = [PdfReaderUiTest.Pages::class])
class PdfReaderUiTest {
    /** A document of [count] A4 pages: Robolectric has no pdfium. Keeps the widths the pages are drawn at, by the page's number. */
    @Implements(PdfRenderer::class)
    class Pages {
        companion object {
            val drawn = CopyOnWriteArrayList<Pair<Long, Int>>()
            val widths get() = drawn.mapTo(mutableSetOf()) { it.second }
            var count = 3

            @JvmStatic @Implementation
            fun nativeGetPageCount(document: Long): Int = count

            @JvmStatic @Implementation
            fun nativeOpenPageAndGetSize(document: Long, index: Int, size: Point): Long {
                size.set(595, 842)
                return index + 1L
            }

            @JvmStatic @Implementation
            fun nativeRenderPage(document: Long, page: Long, bitmap: Long, left: Int, top: Int, right: Int, bottom: Int, transform: Long, mode: Int) {
                drawn += page to right - left
            }
        }
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = MockWebServer()

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun open(pages: Int = 3) {
        Pages.count = pages
        Pages.drawn.clear()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = if (request.path!!.startsWith("/api/progress/")) {
                MockResponse().setHeader("Content-Type", "application/json").setBody("{}")
            } else if (request.path!!.startsWith("/api/books/")) {
                MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("""{"card":{"id":1,"kind":"book","title":"Book"},"files":[{"id":700,"format":"PDF","size":4}]}""")
            } else {
                MockResponse().setBody("book")
            }
        }
        server.start()
        val reader = PdfReaderViewModel(
            AntresolClient(server.url("/").toString(), token = "t"), scope, PendingWrites(), folder.root, 1, false,
            SavedStateHandle(), StoredPlaces(ApplicationProvider.getApplicationContext(), "server/1"),
        )
        compose.setContent { AntresolTheme { PdfReaderScreen(reader, onBack = {}) } }
        waitUntil { Pages.drawn.isNotEmpty() }
    }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        condition()
    }

    @Test
    fun theBarOpensWithoutATouch() {
        open()
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        compose.onNodeWithContentDescription("Page 1 of 3").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Page 1 of 3").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aZoomedPageIsDrawnForItsZoom() {
        open()
        assertEquals("at rest a page is as wide as the screen", setOf(720), Pages.widths)
        compose.onNodeWithTag("pdf-pages").performTouchInput { doubleClick(center) }
        waitUntil { 1_800 in Pages.widths }
        assertEquals(setOf(720, 1_800), Pages.widths)
    }

    /** The slider turns the pages of a zoomed screen, whose zoom then stays as it was. */
    @Test
    fun aPageTheSliderOpensIsDrawnForTheZoomToo() {
        open(pages = 12)
        compose.onNodeWithTag("pdf-pages").performTouchInput { doubleClick(center) }
        waitUntil { 1_800 in Pages.widths }
        compose.onNodeWithContentDescription("Page 1 of 12").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        waitUntil { (9L to 1_800) in Pages.drawn }
    }
}
