package app.antresol.mobile.reader

import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.playback.PendingWrites
import app.antresol.core.reading.ReaderMessage
import app.antresol.core.reading.ReaderPrefs
import app.antresol.core.reading.ReaderTheme
import app.antresol.core.reading.ReadingPosition
import app.antresol.core.reading.TapZone
import app.antresol.ui.LoadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** The book reader against a fake server: what it downloads, where it opens and what it saves. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BookReaderViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val saved = CopyOnWriteArrayList<String>()
    private val scripts = mutableListOf<String>()
    private var files = """[{"id":700,"format":"FB2","size":9}]"""

    @Before
    fun setUp() {
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("antresol_reader", Context.MODE_PRIVATE).edit().clear().commit()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return when {
                    request.method == "PUT" -> {
                        saved += request.body.readUtf8()
                        MockResponse().setResponseCode(204)
                    }
                    request.path!!.startsWith("/api/books/") -> MockResponse().setHeader("Content-Type", "application/json").setBody(
                        """{"card":{"id":1,"kind":"book","title":"Lighthouse"},"readFileId":700,"files":$files,""" +
                            """"progress":{"fraction":0.4,"locator":"$STORED"}}""",
                    )
                    else -> MockResponse().setBody("book text")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.shutdown()
    }

    private fun reader(state: SavedStateHandle = SavedStateHandle(), fromStart: Boolean = false): BookReaderViewModel {
        val client = AntresolClient(server.url("/").toString(), token = TOKEN)
        val viewModel = BookReaderViewModel(
            client, appScope, PendingWrites(), folder.root, 1, fromStart, state, ReaderSettings(ApplicationProvider.getApplicationContext()),
        )
        waitUntil { viewModel.state !is LoadState.Loading }
        viewModel.attach { scripts += it }
        return viewModel
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("never happened", condition())
    }

    /** Lets the debounce pass and the writes arrive. */
    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        repeat(20) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun BookReaderViewModel.say(message: ReaderMessage) = handle(message, dark = false, language = "en")

    private fun BookReaderViewModel.shows(cfi: String, fraction: Double) = say(ReaderMessage.Relocate(ReadingPosition(cfi, fraction), "One", 3, 9))

    private fun opened(): JsonObject =
        Json.parseToJsonElement(scripts.last { it.startsWith("window.vault.open(") }.substringAfter('(').removeSuffix(")")).jsonObject

    private fun openedAt(): String? = opened()["locator"]?.jsonPrimitive?.content

    @Test
    fun theBookIsFetchedWithTheTokenInTheHeaderAndNowhereElse() {
        val viewModel = reader()
        val download = requests.single { it.path!!.startsWith("/api/stream/") }
        assertEquals("/api/stream/700", download.path)
        assertEquals("Bearer $TOKEN", download.getHeader("Authorization"))
        val book = (viewModel.state as LoadState.Ready).value
        assertEquals("book text", book.file.readText())
        viewModel.say(ReaderMessage.Ready)
        assertFalse(scripts.joinToString().contains(TOKEN))
        assertFalse(scripts.joinToString().contains(server.hostName + ":" + server.port))
        assertEquals("https://appassets.androidplatform.net/book/700", opened().getValue("url").jsonPrimitive.content)
    }

    @Test
    fun itOpensAtTheServersPlaceAndSavesNothingUntilTheReaderMoves() {
        val viewModel = reader()
        viewModel.say(ReaderMessage.Ready)
        assertEquals(STORED, openedAt())
        assertEquals("FB2", opened().getValue("format").jsonPrimitive.content)
        viewModel.shows(SETTLED, 0.39)
        viewModel.say(ReaderMessage.Tap(TapZone.CENTER))
        viewModel.flush()
        settle()
        assertEquals(emptyList<String>(), saved.toList())
    }

    @Test
    fun aTurnedPageIsSavedAsTheWebReaderSavesIt() {
        val viewModel = reader()
        viewModel.say(ReaderMessage.Ready)
        viewModel.shows(SETTLED, 0.39)
        viewModel.say(ReaderMessage.Tap(TapZone.RIGHT))
        viewModel.shows(NEXT, 0.45)
        settle()
        assertEquals(listOf("""{"locator":"$NEXT","fraction":0.45}"""), saved.toList())
        assertEquals("/api/progress/1", requests.last { it.method == "PUT" }.path)
    }

    @Test
    fun goingToTheBackgroundSavesWithoutWaiting() {
        val viewModel = reader()
        viewModel.say(ReaderMessage.Ready)
        viewModel.shows(SETTLED, 0.39)
        viewModel.userMoved() // a swipe
        viewModel.shows(NEXT, 0.45)
        viewModel.flush()
        waitUntil { saved.size == 1 }
    }

    @Test
    fun aRotationOpensWhereTheReaderWasAndIsNotAMove() {
        val viewModel = reader()
        viewModel.say(ReaderMessage.Ready)
        viewModel.shows(SETTLED, 0.39)
        viewModel.turn(forward = true)
        assertEquals("window.vault.next()", scripts.last())
        viewModel.shows(NEXT, 0.45)
        viewModel.attach { scripts += it }
        viewModel.say(ReaderMessage.Ready)
        assertEquals(NEXT, openedAt())
        viewModel.shows("epubcfi(/6/8!/4/14)", 0.43) // the new layout's page start
        viewModel.flush()
        settle()
        assertEquals(listOf("""{"locator":"$NEXT","fraction":0.45}"""), saved.toList())
    }

    @Test
    fun afterTheProcessWasKilledThePlaceComesBackAndReachesTheServer() {
        val viewModel = reader(SavedStateHandle(mapOf("locator" to NEXT, "fraction" to 0.45, "unsent" to true)))
        viewModel.say(ReaderMessage.Ready)
        assertEquals(NEXT, openedAt())
        settle()
        assertEquals(listOf("""{"locator":"$NEXT","fraction":0.45}"""), saved.toList())
    }

    @Test
    fun readingFromTheBeginningNamesNoPlace() {
        val viewModel = reader(fromStart = true)
        viewModel.say(ReaderMessage.Ready)
        assertNull(openedAt())
    }

    @Test
    fun theSettingsAreKeptAndReachThePage() {
        val viewModel = reader()
        viewModel.say(ReaderMessage.Ready)
        viewModel.changePrefs(ReaderPrefs(theme = ReaderTheme.PAPER), dark = false)
        assertTrue(scripts.last(), scripts.last().startsWith("window.vault.setPrefs(") && "\"paper\"" in scripts.last())
        assertEquals(ReaderTheme.PAPER, ReaderSettings(ApplicationProvider.getApplicationContext()).load().theme)
    }

    @Test
    fun aBrokenBookIsDownloadedAgainOnTryAgain() {
        val viewModel = reader()
        viewModel.say(ReaderMessage.Ready)
        viewModel.say(ReaderMessage.Failed("bad zip"))
        assertEquals(ReaderFailure.BOOK, viewModel.failure)
        viewModel.retry()
        waitUntil { viewModel.state is LoadState.Ready }
        assertNull(viewModel.failure)
        assertEquals(2, requests.count { it.path == "/api/stream/700" })
    }

    @Test
    fun aBookAlreadyHereIsNotDownloadedTwice() {
        reader()
        reader()
        assertEquals(1, requests.count { it.path == "/api/stream/700" })
    }

    @Test
    fun aBookWithNothingToReadSaysSo() {
        files = """[{"id":700,"format":"DJVU","size":9}]"""
        val viewModel = reader()
        assertTrue((viewModel.state as LoadState.Failed).error is NothingToReadException)
    }

    private companion object {
        const val TOKEN = "secret-token"
        const val STORED = "epubcfi(/6/8!/4/10,/1:0,/1:40)"
        const val SETTLED = "epubcfi(/6/8!/4/6,/1:0,/1:40)"
        const val NEXT = "epubcfi(/6/8!/4/20,/1:0,/1:40)"
    }
}
