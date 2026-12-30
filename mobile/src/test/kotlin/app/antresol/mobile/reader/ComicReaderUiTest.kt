package app.antresol.mobile.reader

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.api.MediaUrls
import app.antresol.core.playback.PendingWrites
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.ui.theme.AntresolTheme
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** The comic reader: its bar without a touch on the middle of the page, and a zoomed page in more detail than the screen's. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xhdpi")
class ComicReaderUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer().apply {
        mediaLibrary = true
        // More than twice the screen, which is 720 by 1600.
        comicPageSize = 1600 to 2400
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The widths of the page pictures as they were decoded. */
    private val decoded = CopyOnWriteArrayList<Int>()

    @After
    fun tearDown() {
        scope.cancel()
        fake.shutdown()
        Coil.reset()
    }

    private fun open() {
        fake.start()
        val client = AntresolClient(fake.baseUrl, token = "t")
        Coil.setImageLoader(
            ImageLoader.Builder(ApplicationProvider.getApplicationContext()).allowHardware(false).eventListener(object : EventListener {
                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    decoded += result.drawable.intrinsicWidth
                }
            }).build(),
        )
        val reader = ComicReaderViewModel(
            client, scope, PendingWrites(), volumeId = 21, fromStart = true,
            saved = SavedStateHandle(), places = StoredPlaces(ApplicationProvider.getApplicationContext(), "server/1"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalMediaUrls provides MediaUrls(fake.baseUrl)) {
                AntresolTheme { ComicReaderScreen(reader, onBack = {}, onOpenVolume = {}) }
            }
        }
        waitUntil { compose.onAllNodesWithTag("comic-pager").fetchSemanticsNodes().isNotEmpty() }
        waitUntil { decoded.isNotEmpty() }
    }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        condition()
    }

    @Test
    fun theBarOpensWithoutATouchOnTheMiddle() {
        open()
        val page = SemanticsMatcher("shows or hides the controls") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Show or Hide Controls"
        }
        compose.onAllNodesWithTag("reader-page").assertCountEquals(0)
        compose.onAllNodes(page).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { compose.onAllNodesWithTag("reader-page").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(page).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { compose.onAllNodesWithTag("reader-page").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aZoomedPageIsReadAgainInMoreDetail() {
        open()
        assertTrue("at rest the page is as large as the screen: $decoded", decoded.all { it <= 800 })
        compose.onNodeWithTag("comic-pager").performTouchInput { doubleClick(center) }
        waitUntil { decoded.any { it > 1_000 } }
    }

    @Test
    fun theDetailIsWhatTheZoomShowsAndNoMore() {
        val limit = pdfMaxPagePixels(256L * 1024 * 1024)
        // A scan of 2000 by 3000 on a 1080 by 2400 screen: 1080 wide at rest, 2.5 times as wide is more than there is.
        assertEquals(2_000 to 3_000, comicZoomSize(1080, 2400, listOf(2000, 3000), limit))
        // A larger one stops at the zoom, and on a small heap at 4 MP.
        assertEquals(2_700 to 4_050, comicZoomSize(1080, 2400, listOf(4000, 6000), 20_000_000))
        val (width, height) = comicZoomSize(1080, 2400, listOf(4000, 6000), MAX_PAGE_PIXELS)!!
        assertTrue(width.toLong() * height <= MAX_PAGE_PIXELS)
        // A page no larger than the screen has nothing more to show.
        assertNull(comicZoomSize(1080, 2400, listOf(800, 1200), limit))
        // Of an unknown size: asked for.
        assertTrue(comicZoomSize(1080, 2400, null, limit)!!.first > 1080)
    }
}
