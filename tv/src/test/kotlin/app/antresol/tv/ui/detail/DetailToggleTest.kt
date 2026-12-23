package app.antresol.tv.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.model.Kind
import app.antresol.tv.AntresolTvApp
import app.antresol.ui.LoadState
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A button pressed while the page is read again keeps what it did when that read, older than the press, arrives. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DetailToggleTest {
    private val server = MockWebServer()
    private val store = ViewModelStore()

    @Volatile private var inWatchlist = false
    @Volatile private var watched = false

    /** The next answer for [heldPath] is as of its request, and is sent when this opens. */
    @Volatile private var hold: CountDownLatch? = null
    @Volatile private var heldPath = ""
    @Volatile private var holding = false

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/api/items/100" ->
                        MockResponse().setBody("""{"id":100,"kind":"movie","title":"Movie","inWatchlist":$inWatchlist,"files":[{"id":1,"durationMs":60000}]}""")
                    request.method == "GET" && path == "/api/progress/100" -> MockResponse().setBody("""{"finished":$watched}""")
                    request.method == "POST" && path == "/api/watchlist/100" -> MockResponse().setResponseCode(204).also { inWatchlist = true }
                    path == "/api/items/100/watched" -> MockResponse().setResponseCode(204).also { watched = "true" in request.body.readUtf8() }
                    else -> MockResponse().setResponseCode(404)
                }.also {
                    val held = hold
                    if (held != null && request.method == "GET" && path == heldPath && !holding) {
                        holding = true
                        held.await(10, TimeUnit.SECONDS)
                    }
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        hold?.countDown()
        store.clear()
        server.shutdown()
    }

    private fun page(): DetailViewModel {
        val app = ApplicationProvider.getApplicationContext<AntresolTvApp>()
        val client = AntresolClient(server.url("/").toString())
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = DetailViewModel(client, app.audio, Kind.MOVIE, 100, app.pendingWrites) as T
            },
        )["page", DetailViewModel::class.java]
        waitUntil { vm.state is LoadState.Ready }
        return vm
    }

    private val DetailViewModel.video: VideoInfo get() = requireNotNull((state as LoadState.Ready).value.video)

    /** Presses [toggle] while a re-read of the page, made before it, is on its way (its answer for [path]), then lets that come. */
    private fun pressDuringARead(vm: DetailViewModel, path: String, toggle: () -> Unit) {
        heldPath = path
        val held = CountDownLatch(1).also { hold = it }
        vm.refresh()
        waitUntil { holding }
        toggle()
        waitUntil { inWatchlist || watched }
        held.countDown()
        idle(1_000)
    }

    @Test
    fun theWatchlistButtonStays() {
        val vm = page()
        pressDuringARead(vm, "/api/items/100", vm::toggleWatchlist)
        assertEquals(true, vm.video.inWatchlist)
    }

    @Test
    fun theWatchedButtonStays() {
        val vm = page()
        pressDuringARead(vm, "/api/progress/100", vm::toggleWatched)
        assertEquals(true, vm.video.watched)
    }

    private fun idle(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out" }
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }
}
