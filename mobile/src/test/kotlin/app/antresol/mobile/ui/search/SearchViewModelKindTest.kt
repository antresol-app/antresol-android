package app.antresol.mobile.ui.search

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.AddonSearch
import app.antresol.core.ways.AddonWays
import app.antresol.core.ways.WaysSource
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The search page asks the addons for what its filter shows, and asks again when the filter wants another kind. */
class SearchViewModelKindTest {
    private val server = MockWebServer()
    private val main = Executors.newSingleThreadExecutor()
    private val opened = mutableListOf<SearchViewModel>()

    /** The addon searches, as `q|kind` (`-`: no kind). */
    private val asked = CopyOnWriteArrayList<String>()

    private val source = object : WaysSource {
        override suspend fun get() = AddonWays(emptyList(), listOf(AddonSearch("alpha", "Alpha")))
        override fun invalidate() {}
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(main.asCoroutineDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.encodedPath) {
                    "/api/addons/alpha/x/app/search" -> {
                        asked += "${url.queryParameter("q")}|${url.queryParameter("kind") ?: "-"}"
                        MockResponse().setBody("""{"titles":[],"cards":[]}""")
                    }
                    "/api/search" -> MockResponse().setBody("{}")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        // A request still being answered resumes on Main: once that is gone, its failure lands in whatever test runs next.
        runBlocking { opened.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        server.shutdown()
        Dispatchers.resetMain()
        main.shutdownNow()
    }

    private fun page() = SearchViewModel(AntresolClient(server.url("/").toString()), source).also { opened += it }

    private fun onMain(block: () -> Unit) = main.submit(block).get(WAIT_S, TimeUnit.SECONDS)

    private fun awaitAsked(vararg expected: String) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_S)
        while (asked.toList() != expected.toList()) {
            if (System.nanoTime() >= until) fail("asked ${asked.toList()}, expected ${expected.toList()}")
            Thread.sleep(5)
        }
    }

    @Test
    fun eachFilterHasItsKind() {
        assertNull(SearchFilter.All.addonKind)
        assertEquals("video", SearchFilter.Movies.addonKind)
        assertEquals("video", SearchFilter.Shows.addonKind)
        assertEquals("music", SearchFilter.Music.addonKind)
        assertEquals("book,audiobook", SearchFilter.Books.addonKind)
    }

    @Test
    fun typingAsksWithTheFiltersKind() {
        val vm = page()
        onMain { vm.selectFilter(SearchFilter.Books) }
        onMain { vm.onQueryChange("crime ") }
        awaitAsked("crime|book,audiobook")
    }

    @Test
    fun anotherFilterAsksAgainOnlyForAnotherKind() {
        val vm = page()
        onMain { vm.onQueryChange("crime") }
        awaitAsked("crime|-")
        // Movies looks for what All does: nothing to ask again.
        onMain { vm.selectFilter(SearchFilter.Movies) }
        onMain { vm.selectFilter(SearchFilter.Books) }
        awaitAsked("crime|-", "crime|book,audiobook")
        onMain { vm.selectFilter(SearchFilter.Music) }
        awaitAsked("crime|-", "crime|book,audiobook", "crime|music")
        onMain { vm.selectFilter(SearchFilter.All) }
        awaitAsked("crime|-", "crime|book,audiobook", "crime|music", "crime|-")
    }

    @Test
    fun aFilterWithoutTextAsksNothing() {
        val vm = page()
        onMain { vm.selectFilter(SearchFilter.Books) }
        Thread.sleep(400)
        assertEquals(emptyList<String>(), asked.toList())
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
