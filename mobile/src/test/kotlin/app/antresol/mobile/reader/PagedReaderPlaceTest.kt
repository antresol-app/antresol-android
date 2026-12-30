package app.antresol.mobile.reader

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.Lifecycle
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** The comic and PDF readers and another device: a newer place is gone to, and never written over. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xhdpi", shadows = [PdfReaderUiTest.Pages::class])
class PagedReaderPlaceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val server = MockWebServer()

    /** The server's page, 1-based. */
    @Volatile
    private var page = 3

    @Volatile
    private var savedAt = 1
    private val written = CopyOnWriteArrayList<String>()

    /** Another device marked the book as read: the server keeps the page. */
    @Volatile
    private var marked = false

    /** The server refuses writes. */
    @Volatile
    private var refusing = false

    @Before
    fun setUp() {
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("antresol_reader_places", Context.MODE_PRIVATE).edit().clear().commit()
        PdfReaderUiTest.Pages.count = 10
        PdfReaderUiTest.Pages.drawn.clear()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!
                fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                return when {
                    request.method == "PUT" && refusing -> MockResponse().setResponseCode(503)
                    request.method == "PUT" -> {
                        val locator = Regex("page:\\d+").find(request.body.readUtf8())!!.value
                        written += locator
                        elsewhere(locator.removePrefix("page:").toInt())
                        MockResponse().setResponseCode(204)
                    }
                    path.startsWith("/api/progress/") -> json("""{"locator":"page:$page","fraction":0.3,"finished":$marked,"updatedAt":"2026-12-30T10:00:${10 + savedAt}Z"}""")
                    path.startsWith("/api/books/") -> json("""{"card":{"id":1,"kind":"book","title":"Book"},"readFileId":7,"files":[{"id":7,"format":"PDF","size":4}]}""")
                    path.startsWith("/api/comics/") -> json("""{"count":10}""")
                    else -> MockResponse().setBody("book")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun elsewhere(to: Int) {
        page = to
        savedAt++
    }

    private fun client() = AntresolClient(server.url("/").toString(), token = "t")

    private fun places() = StoredPlaces(ApplicationProvider.getApplicationContext(), "server/1")

    private fun comic() = ComicReaderViewModel(client(), scope, PendingWrites(), 1, false, SavedStateHandle(), places())

    private fun pdf() = PdfReaderViewModel(client(), scope, PendingWrites(), folder.root, 1, false, SavedStateHandle(), places())

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        condition()
    }

    /** Lets the debounce pass and the writes arrive. */
    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        repeat(30) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        compose.waitForIdle()
    }

    private fun away() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        settle()
    }

    private fun back() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun turnTheComicsPage() {
        compose.onNodeWithTag("comic-pager").performTouchInput { swipeLeft() }
        settle()
    }

    @Test
    fun aComicMarkedAsReadElsewhereStaysReadOverAPageNotSent() {
        val reader = comic()
        compose.setContent { AntresolTheme { ComicReaderScreen(reader, onBack = {}, onOpenVolume = {}) } }
        waitUntil { reader.place.page == 2 }
        turnTheComicsPage()
        refusing = true
        turnTheComicsPage()
        away()
        refusing = false
        marked = true
        savedAt++
        back()
        settle()
        away()
        assertEquals(listOf("page:4"), written.toList())
        assertEquals("the reader stays where it is", 4, reader.place.page)
    }

    @Test
    fun aComicTurnedOnElsewhereIsGoneToOnReturnAndNotWrittenOver() {
        val reader = comic()
        compose.setContent { AntresolTheme { ComicReaderScreen(reader, onBack = {}, onOpenVolume = {}) } }
        waitUntil { reader.place.page == 2 }
        turnTheComicsPage()
        assertEquals(listOf("page:4"), written.toList())
        away()
        elsewhere(8)
        back()
        waitUntil { reader.place.page == 7 && reader.place.jump == null }
        away()
        assertEquals(listOf("page:4"), written.toList())
        back()
        turnTheComicsPage()
        assertEquals(listOf("page:4", "page:9"), written.toList())
    }

    @Test
    fun aComicMadeAgainAfterItsProcessWasKilledOpensAtTheServersPage() {
        val restoration = StateRestorationTester(compose)
        // Not observed: the screen's state is saved first, with the old reader on it.
        var reader = comic()
        restoration.setContent { AntresolTheme { ComicReaderScreen(reader, onBack = {}, onOpenVolume = {}) } }
        waitUntil { reader.place.page == 2 }
        settle()
        elsewhere(8)
        reader = comic()
        restoration.emulateSavedInstanceStateRestore()
        waitUntil { reader.place.page != null }
        settle()
        assertEquals(7, reader.place.page)
        assertEquals(emptyList<String>(), written.toList())
    }

    @Test
    fun openingABookIsNotReadingIt() {
        val reader = comic()
        compose.setContent { AntresolTheme { ComicReaderScreen(reader, onBack = {}, onOpenVolume = {}) } }
        waitUntil { reader.place.page == 2 }
        away()
        assertEquals(emptyList<String>(), written.toList())
    }

    @Test
    fun aPdfReadOnElsewhereIsGoneToOnReturnAndNotWrittenOver() {
        val reader = pdf()
        compose.setContent { AntresolTheme { PdfReaderScreen(reader, onBack = {}) } }
        waitUntil { reader.place.page == 2 }
        settle()
        assertEquals(emptyList<String>(), written.toList())
        away()
        elsewhere(7)
        back()
        waitUntil { reader.place.page == 6 && reader.place.jump == null }
        away()
        assertEquals(emptyList<String>(), written.toList())
    }

    @Test
    fun aPdfMadeAgainAfterItsProcessWasKilledOpensAtTheServersPage() {
        val restoration = StateRestorationTester(compose)
        // Not observed: the screen's state is saved first, with the old reader on it.
        var reader = pdf()
        restoration.setContent { AntresolTheme { PdfReaderScreen(reader, onBack = {}) } }
        waitUntil { reader.place.page == 2 }
        settle()
        elsewhere(7)
        reader = pdf()
        restoration.emulateSavedInstanceStateRestore()
        waitUntil { reader.place.page != null }
        settle()
        assertEquals(6, reader.place.page)
        assertEquals(emptyList<String>(), written.toList())
    }

    /** The end of a PDF shows several pages: the list starts above the saved one, which is not a turn back. */
    @Test
    fun aPdfOpenedAtItsLastPageDoesNotWriteAnEarlierOne() {
        page = 10
        val reader = pdf()
        compose.setContent { AntresolTheme { PdfReaderScreen(reader, onBack = {}) } }
        waitUntil { reader.place.page != null }
        away()
        assertEquals(emptyList<String>(), written.toList())
    }
}
