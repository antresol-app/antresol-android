package app.antresol.mobile.reader

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.playback.PendingWrites
import app.antresol.core.reading.ReaderMessage
import app.antresol.core.reading.ReadingPosition
import app.antresol.core.reading.TocEntry
import app.antresol.ui.LoadState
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The reader's panels and sheets around the web page (the page itself does not run here). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xhdpi")
class BookReaderUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var backs = 0
    private var keyboardHidden = 0
    private val keyboard = object : SoftwareKeyboardController {
        override fun show() = Unit

        override fun hide() {
            keyboardHidden++
        }
    }

    /** A tap on a link of the book, as the web view tells it. */
    private fun tapLink(url: String) {
        val view = webView()!!
        shadowOf(view).webViewClient.shouldOverrideUrlLoading(
            view,
            object : WebResourceRequest {
                override fun getUrl() = Uri.parse(url)
                override fun isForMainFrame() = false
                override fun isRedirect() = false
                override fun hasGesture() = true
                override fun getMethod() = "GET"
                override fun getRequestHeaders() = emptyMap<String, String>()
            },
        )
    }

    private fun openedOutside(): String? = shadowOf(compose.activity.application).nextStartedActivity?.dataString

    /** The web view's process dies, as Android tells it. */
    private fun die() {
        val view = webView()!!
        compose.runOnUiThread {
            shadowOf(view).webViewClient.onRenderProcessGone(
                view,
                object : RenderProcessGoneDetail() {
                    override fun didCrash() = false
                    override fun rendererPriorityAtExit() = 0
                },
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun aLinkOfTheBookOpensInTheBrowser() {
        open().page()
        tapLink("https://example.com/about")
        assertEquals("https://example.com/about", openedOutside())
    }

    @Test
    fun aKidsBookOpensNoLink() {
        open(externalLinks = false).page()
        tapLink("https://example.com/about")
        assertNull(openedOutside())
    }

    @Test
    fun theSearchKeyboardMakesWayForTheResults() {
        open().page()
        press("Search Book")
        val field = compose.onNodeWithTag("reader-search-field")
        field.performTextInput("lamp")
        field.assertIsFocused()
        field.performImeAction()
        compose.waitForIdle()
        field.assertIsNotFocused()
        assertTrue("the keyboard was told to go", keyboardHidden > 0)
    }

    @Test
    fun aPageThatDiesTwiceAfterItWorkedDoesNotBlameTheWebView() {
        val reader = open()
        reader.page()
        die()
        compose.runOnUiThread { reader.handle(ReaderMessage.Ready, false, "en") }
        compose.waitForIdle()
        die()
        compose.onNodeWithText("This book can’t be opened.").assertExists()
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun open(externalLinks: Boolean = true): BookReaderViewModel {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = if (request.path!!.startsWith("/api/progress/")) {
                MockResponse().setHeader("Content-Type", "application/json").setBody("{}")
            } else if (request.path!!.startsWith("/api/books/")) {
                MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("""{"card":{"id":1,"kind":"book","title":"Lighthouse"},"readFileId":700,"files":[{"id":700,"format":"EPUB","size":4}]}""")
            } else {
                MockResponse().setBody("book")
            }
        }
        server.start()
        val reader = BookReaderViewModel(
            AntresolClient(server.url("/").toString(), token = "t"), scope, PendingWrites(), folder.root, 1, false,
            SavedStateHandle(), ReaderSettings(ApplicationProvider.getApplicationContext<Context>()),
            StoredPlaces(ApplicationProvider.getApplicationContext(), "server/1"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                AntresolTheme { BookReaderScreen(reader, onBack = { backs++ }, externalLinks = externalLinks) }
            }
        }
        waitUntil { reader.state is LoadState.Ready && webView() != null }
        return reader
    }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        condition()
    }

    private fun webView(): WebView? {
        fun find(view: View): WebView? = view as? WebView ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(compose.activity.window.decorView)
    }

    private fun script(): String = shadowOf(webView()!!).lastEvaluatedJavascript.orEmpty()

    private fun BookReaderViewModel.page() {
        compose.runOnUiThread {
            handle(ReaderMessage.Ready, false, "en")
            handle(ReaderMessage.Toc(listOf(TocEntry("The Lamp", "one.xhtml", 0), TocEntry("The Storm", "two.xhtml", 0))), false, "en")
            handle(ReaderMessage.Relocate(ReadingPosition("epubcfi(/6/2)", 0.1), "The Lamp", 2, 20), false, "en")
        }
        compose.waitForIdle()
    }

    private fun press(description: String) {
        compose.onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test
    fun thePanelsShowTheBookAndThePlace() {
        open().page()
        compose.onNodeWithText("Lighthouse").assertExists()
        compose.onNodeWithText("Page 2 of 20").assertExists()
        compose.onNodeWithContentDescription("Position in the book").assertExists()
        press("Back")
        assertEquals(1, backs)
    }

    @Test
    fun aChapterPickedInTheContentsIsOpened() {
        open().page()
        press("Contents")
        compose.onNodeWithText("The Storm").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { compose.onAllNodesWithText("The Storm").fetchSemanticsNodes().isEmpty() }
        assertEquals("window.vault.goTo(\"two.xhtml\")", script())
    }

    @Test
    fun aThemeAndALargerSizeReachThePage() {
        val reader = open()
        reader.page()
        press("Themes & Settings")
        compose.onNodeWithTag("reader-theme-paper").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(script(), "\"theme\":\"paper\"" in script())
        press("Larger Text")
        assertTrue(script(), "\"fontScale\":1.1" in script())
    }

    @Test
    fun aBookThePageCannotReadOffersToTryAgain() {
        val reader = open()
        compose.runOnUiThread {
            reader.handle(ReaderMessage.Ready, false, "en")
            reader.handle(ReaderMessage.Failed("bad"), false, "en")
        }
        compose.waitForIdle()
        compose.onNodeWithText("Try Again").assertExists()
        assertTrue(compose.onAllNodesWithContentDescription("Contents").fetchSemanticsNodes().isEmpty())
    }
}
