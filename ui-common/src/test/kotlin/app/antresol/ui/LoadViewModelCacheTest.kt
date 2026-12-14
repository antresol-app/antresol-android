package app.antresol.ui

import app.antresol.core.api.AntresolClient
import app.antresol.core.cache.JsonCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A main screen with a cache: the page kept from last time at once, then the server's in its place. */
@OptIn(ExperimentalCoroutinesApi::class)
class LoadViewModelCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()

    /** What the server answers for Home's first shelf, or null: it cannot be reached. */
    @Volatile
    private var shelf: String? = "old"

    /** Held: the server has not answered yet. */
    @Volatile
    private var answer = CountDownLatch(0)

    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        answer.await(5, TimeUnit.SECONDS)
        val title = shelf ?: throw IOException("unreachable")
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("""{"shelves":[{"id":"s","title":"$title","cards":[{"id":1,"kind":"movie","title":"F"}]}]}""".toResponseBody("application/json".toMediaType()))
            .build()
    }.build()

    private lateinit var client: AntresolClient

    private inner class Home : LoadViewModel<String>(cachedBy = client, fetch = { client.home().shelves.single().title }) {
        val shown: String? get() = (state as? LoadState.Ready)?.value
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        client = AntresolClient(
            "http://server.test",
            httpClient = http,
            token = "tok",
            cache = JsonCache(folder.root),
            cacheOwner = { "srv/1" },
        )
        // The page was read once before.
        runBlocking { client.home() }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Runs the main dispatcher until [done] (the cache and the parsing run on other threads). */
    private fun TestScope.until(done: () -> Boolean) {
        repeat(500) {
            runCurrent()
            if (done()) return
            Thread.sleep(10)
        }
        fail("never happened")
    }

    @Test
    fun theKeptPageShowsFirstAndTheServersReplacesIt() = runTest(dispatcher) {
        shelf = "new"
        answer = CountDownLatch(1)
        val page = Home()
        until { page.shown != null }
        assertEquals("old", page.shown)
        answer.countDown()
        until { page.shown == "new" }
        assertNull(page.offline)
    }

    @Test
    fun withoutTheServerTheKeptPageStaysAndSaysWhy() = runTest(dispatcher) {
        shelf = null
        val page = Home()
        until { page.offline != null }
        assertEquals("old", page.shown)
        assertTrue(page.offline is IOException)
        page.offlineShown()
        assertNull(page.offline)
    }

    @Test
    fun withNothingKeptAFailureIsTheErrorPage() = runTest(dispatcher) {
        JsonCache(folder.root).clear()
        shelf = null
        val page = Home()
        until { page.state is LoadState.Failed }
        assertNull(page.offline)
    }
}
