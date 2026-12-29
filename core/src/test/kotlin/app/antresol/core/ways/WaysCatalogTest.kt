package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The catalog asks the server once per sign-in, and again for another profile, a refresh, or after a network failure. */
class WaysCatalogTest {
    private lateinit var server: MockWebServer
    private lateinit var client: AntresolClient
    @Volatile private var networkDown = false
    private var infoAnswer: () -> MockResponse = { MockResponse().setBody("""{"v":1,"ways":[{"id":"w","label":"Way","kinds":["movie"]}]}""") }
    private var addonsAnswer: () -> MockResponse = { MockResponse().setBody("""[{"id":"alpha","entry":"/e.js"}]""") }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/addons/web" -> addonsAnswer()
                "/api/addons/alpha/x/app" -> infoAnswer()
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        // An interceptor stands in for a network that is down.
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            if (networkDown) throw java.io.IOException("down") else chain.proceed(chain.request())
        }.build()
        client = AntresolClient(server.url("/").toString(), httpClient = http, token = "profile-1")
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun asksOnceAndKeepsItForTheSession() = runTest {
        val catalog = WaysCatalog { client }
        assertEquals(listOf("alpha/w"), catalog.get().ways.map { it.key })
        catalog.get()
        catalog.get()
        assertEquals(2, server.requestCount)
    }

    @Test
    fun anotherProfileOrARefreshAsksAgain() = runTest {
        val catalog = WaysCatalog { client }
        catalog.get()
        client.token = "profile-2"
        catalog.get()
        assertEquals(4, server.requestCount)
        catalog.invalidate()
        catalog.get()
        assertEquals(6, server.requestCount)
    }

    @Test
    fun aKidsForbiddenAnswerIsKeptAsNoWays() = runTest {
        addonsAnswer = { MockResponse().setResponseCode(403).setBody("""{"error":"no"}""") }
        val catalog = WaysCatalog { client }
        assertTrue(catalog.get().isEmpty)
        catalog.get()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aNetworkFailureIsAskedAgainNextTime() = runTest {
        val catalog = WaysCatalog { client }
        networkDown = true
        assertTrue(catalog.get().isEmpty)
        networkDown = false
        assertEquals(1, catalog.get().ways.size)
    }

    @Test
    fun anAddonThatIsStartingIsAskedAgainNextTime() = runTest {
        val info = infoAnswer
        val catalog = WaysCatalog { client }
        for (status in listOf(503, 502)) {
            infoAnswer = { MockResponse().setResponseCode(status).setBody("""{"error":"starting"}""") }
            assertTrue(catalog.get().isEmpty)
        }
        infoAnswer = info
        assertEquals(1, catalog.get().ways.size)
    }

    @Test
    fun aFailingServerIsAskedAgainNextTime() = runTest {
        val addons = addonsAnswer
        addonsAnswer = { MockResponse().setResponseCode(500).setBody("""{"error":"trouble"}""") }
        val catalog = WaysCatalog { client }
        assertTrue(catalog.get().isEmpty)
        addonsAnswer = addons
        assertEquals(1, catalog.get().ways.size)
    }

    @Test
    fun aRefreshFindsAnAddonThatStartedLaterAndTellsTheOpenPages() = runTest {
        val addons = addonsAnswer
        addonsAnswer = { MockResponse().setBody("[]") }
        val catalog = WaysCatalog { client }
        val told = mutableListOf<AddonWays>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { catalog.changes.collect(told::add) }
        catalog.refresh()
        assertEquals("nothing known: the first page asks", 0, server.requestCount)
        assertTrue(catalog.get().isEmpty)
        catalog.refresh()
        assertEquals("the same answer is no news", 0, told.size)
        addonsAnswer = addons
        catalog.refresh()
        assertEquals(listOf("alpha/w"), told.single().ways.map { it.key })
        assertEquals(listOf("alpha/w"), catalog.get().ways.map { it.key })
    }

    @Test
    fun aRefreshWithoutAnAnswerKeepsWhatIsKnown() = runTest {
        val catalog = WaysCatalog { client }
        catalog.get()
        networkDown = true
        catalog.refresh()
        networkDown = false
        infoAnswer = { MockResponse().setResponseCode(503) }
        catalog.refresh()
        assertEquals(1, catalog.get().ways.size)
    }

    @Test
    fun anAddonThatDidNotAnswerARefreshIsAskedAgainNextTime() = runTest {
        val addons = addonsAnswer
        val info = infoAnswer
        addonsAnswer = { MockResponse().setBody("[]") }
        val catalog = WaysCatalog { client }
        val told = mutableListOf<AddonWays>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { catalog.changes.collect(told::add) }
        assertTrue(catalog.get().isEmpty)
        addonsAnswer = addons
        infoAnswer = { MockResponse().setResponseCode(503) }
        catalog.refresh()
        infoAnswer = info
        assertEquals(listOf("alpha/w"), catalog.get().ways.map { it.key })
        assertEquals("the pages open below hear of it", listOf("alpha/w"), told.single().ways.map { it.key })
        val asked = server.requestCount
        catalog.get()
        assertEquals("a complete answer is kept", asked, server.requestCount)
    }

    @Test
    fun aRefreshTellsThePageWhoseFirstAnswerWasNotComplete() = runTest {
        val info = infoAnswer
        infoAnswer = { MockResponse().setResponseCode(503) }
        val catalog = WaysCatalog { client }
        val told = mutableListOf<AddonWays>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { catalog.changes.collect(told::add) }
        assertTrue(catalog.get().isEmpty)
        infoAnswer = info
        catalog.refresh()
        assertEquals(listOf("alpha/w"), told.single().ways.map { it.key })
        assertEquals(listOf("alpha/w"), catalog.get().ways.map { it.key })
    }

    @Test
    fun withoutAClientThereAreNoWays() = runTest {
        assertTrue(WaysCatalog { null }.get().isEmpty)
    }
}
