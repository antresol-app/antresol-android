package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.model.Card
import app.antresol.core.model.CardViewer
import app.antresol.core.model.RunResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** [OnlineStarter]: the one start of Home's online cards on the phone and the TV. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineStarterTest {
    private val client = AntresolClient("http://127.0.0.1:9")
    private val film = Card(id = 0, kind = "movie", title = "Far Film", tmdbId = 9001, addonId = "alpha", key = "addon:alpha:movie-9001")
    private val show = Card(id = 0, kind = "series", title = "Far Show", tmdbId = 9002, addonId = "alpha", key = "addon:alpha:series-9002")

    @Test
    fun theRememberedWayOfTheAddonElseItsFirst() {
        val ways = listOf(way("a1"), way("b1", addon = "beta"), way("a2"))
        assertEquals("a1", ways.wayOfAddon("alpha", null)?.id)
        assertEquals("a2", ways.wayOfAddon("alpha", ways[2].key)?.id)
        // remembered for another addon: this addon's first
        assertEquals("a1", ways.wayOfAddon("alpha", ways[1].key)?.id)
        assertNull(ways.wayOfAddon("gamma", null))
    }

    /** Taps until the addon answered are the same tap: one run, also when the second tap is on another card. */
    @Test
    fun aSecondTapUntilTheRunAnsweredIsTheSameOne() = runTest {
        val api = FakeWaysApi().apply { runGate = CompletableDeferred() }
        val watch = way("watch")
        val source = FakeSource(AddonWays(listOf(watch), emptyList()))
        val controller = WaysController(api, source, backgroundScope, maxHeight = { null }, pollMs = 5_000)
        val starter = OnlineStarter(client, source, controller, MemoryWayDefaults(), backgroundScope)
        var opened = 0
        starter.play(film, fallback = { opened++ }, onFailure = { throw it })
        assertTrue(starter.isStarting)
        starter.play(film, fallback = { opened++ }, onFailure = { throw it })
        runCurrent()
        assertTrue(starter.isStarting)
        starter.play(show, fallback = { opened++ }, onFailure = { throw it })
        runCurrent()
        assertEquals(1, api.runRequests.size)
        assertEquals(true, api.runRequests.single().quick)
        api.runGate!!.complete(Unit)
        runCurrent()
        assertFalse(starter.isStarting)
        api.runGate = null
        starter.play(show, fallback = { opened++ }, onFailure = { throw it })
        runCurrent()
        assertEquals(2, api.runRequests.size)
        assertEquals(0, opened)
    }

    /** No way of the card's addon: its page opens, once for two taps, and nothing runs. */
    @Test
    fun withoutAWayOfItsAddonThePageOpensOnce() = runTest {
        val api = FakeWaysApi()
        val source = FakeSource(AddonWays(listOf(way("b", addon = "beta")), emptyList()))
        val controller = WaysController(api, source, backgroundScope, maxHeight = { null }, pollMs = 5_000)
        val starter = OnlineStarter(client, source, controller, MemoryWayDefaults(), backgroundScope)
        var opened = 0
        starter.play(film, fallback = { opened++ }, onFailure = { throw it })
        starter.play(film, fallback = { opened++ }, onFailure = { throw it })
        runCurrent()
        assertEquals(1, opened)
        assertTrue(api.runRequests.isEmpty())
    }

    // region A start that fails opens the title's page (owner decision 07.12, as on iOS)

    private val servers = ArrayList<MockWebServer>()

    @After
    fun stopServers() = servers.forEach { it.shutdown() }

    /** What a screen sees of one tap: [opened] pages, the [notes] it showed (a take's refusal and the run's outcomes). */
    private class Tap(val starter: OnlineStarter, val api: FakeWaysApi, val outcomes: List<WayOutcome>) {
        var opened = 0
        val failures = ArrayList<Throwable>()
        fun play(card: Card) = starter.play(card, fallback = { opened++ }, onFailure = { failures += it })
        val failed: List<Throwable> get() = outcomes.filterIsInstance<WayOutcome.Failed>().map { it.error }
    }

    private fun TestScope.tap(api: FakeWaysApi = FakeWaysApi(), client: AntresolClient = this@OnlineStarterTest.client): Tap {
        val source = FakeSource(AddonWays(listOf(way("watch")), emptyList()))
        val controller = WaysController(api, source, backgroundScope, maxHeight = { null }, pollMs = 5_000)
        val outcomes = ArrayList<WayOutcome>()
        backgroundScope.launch { controller.outcomes.collect { outcomes += it } }
        return Tap(OnlineStarter(client, source, controller, MemoryWayDefaults(), backgroundScope), api, outcomes)
    }

    /** Lets [t]'s start run to its end: the take is a real request on another thread, so the test waits in real time (not for long). */
    private fun TestScope.settle(t: Tap) {
        val deadline = System.nanoTime() + 5_000_000_000L
        runCurrent()
        while (t.starter.isStarting && System.nanoTime() < deadline) {
            Thread.sleep(5)
            runCurrent()
        }
        assertFalse("the start did not end", t.starter.isStarting)
    }

    /** A Family member's card of the show: starting it takes their place first. */
    private val members = film.copy(viewer = CardViewer(userId = 2, name = "Anna", positionMs = 43_000))

    private fun clientAnswering(status: Int, body: String): AntresolClient {
        val server = MockWebServer().apply {
            enqueue(MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body))
            start()
        }
        servers += server
        return AntresolClient(server.url("/").toString(), token = "tok")
    }

    @Test
    fun aRunTheAddonOrTheServerAnswersWithAnErrorOpensThePageAndSaysWhy() = runTest {
        for (status in listOf(409, 500, 404)) {
            val t = tap(FakeWaysApi().apply { runFailure = ApiException(status, "Words of $status") })
            t.play(film)
            settle(t)
            assertEquals("$status: the run was asked once", 1, t.api.runRequests.size)
            assertEquals("$status: the page opens once", 1, t.opened)
            assertEquals("$status: the words show", listOf("Words of $status"), t.failed.map { it.message })
            assertTrue("$status: no take was needed", t.failures.isEmpty())
            assertFalse("$status: the run let go", t.starter.isStarting)
        }
    }

    @Test
    fun aRunThatAnswersNothingUsableOpensThePageToo() = runTest {
        val t = tap(FakeWaysApi().apply { runs = { RunResult() } })
        t.play(film)
        settle(t)
        assertEquals(1, t.opened)
        assertEquals(1, t.failed.size)
    }

    @Test
    fun aPlaceThatCannotBeTakenOpensThePageAndRunsNothing() = runTest {
        val t = tap(client = clientAnswering(409, """{"error":"Nothing to continue from here"}"""))
        t.play(members)
        settle(t)
        assertEquals(1, t.opened)
        assertEquals(listOf("Nothing to continue from here"), t.failures.map { it.message })
        assertTrue(t.api.runRequests.isEmpty())
        assertFalse(t.starter.isStarting)
    }

    @Test
    fun aRunErrorAfterThePlaceWasTakenOpensThePage() = runTest {
        val api = FakeWaysApi().apply { runFailure = ApiException(502, "The addon did not answer") }
        val t = tap(api, clientAnswering(204, ""))
        t.play(members)
        settle(t)
        assertTrue(t.failures.isEmpty())
        assertEquals(1, api.runRequests.size)
        assertEquals(1, t.opened)
        assertEquals(listOf("The addon did not answer"), t.failed.map { it.message })
    }

    /** The addon answering that a choice is needed is no failure: the page opens as it did, with no words. */
    @Test
    fun aPickAnswerOpensThePageWithoutWords() = runTest {
        val t = tap(FakeWaysApi().apply { runs = { RunResult(pick = true) } })
        t.play(film)
        settle(t)
        assertEquals(1, t.opened)
        assertTrue(t.outcomes.isEmpty())
        assertTrue(t.failures.isEmpty())
    }

    /** A card's start that played, or one the addon did, never opens the page. */
    @Test
    fun aRunThatDoesWhatWasAskedOpensNothing() = runTest {
        val t = tap(FakeWaysApi().apply { runs = { RunResult(done = "Started") } })
        t.play(film)
        settle(t)
        assertEquals(0, t.opened)
        assertEquals(listOf("Started"), t.outcomes.filterIsInstance<WayOutcome.Done>().map { it.text })
    }

    @Test
    fun aSessionThatIsGoneOpensNoPageOnTheRunOrOnTheTake() = runTest {
        val onRun = tap(FakeWaysApi().apply { runFailure = ApiException(401, "Sign in required") })
        onRun.play(film)
        settle(onRun)
        assertEquals(0, onRun.opened)
        assertEquals(listOf("Sign in required"), onRun.failed.map { it.message })

        val onTake = tap(client = clientAnswering(401, """{"error":"Sign in required"}"""))
        onTake.play(members)
        settle(onTake)
        assertEquals(0, onTake.opened)
        assertEquals(listOf("Sign in required"), onTake.failures.map { it.message })
        assertTrue(onTake.api.runRequests.isEmpty())
    }

    @Test
    fun aProfileBlockedFromHereOpensNoPage() = runTest {
        val blocked = ApiException(403, "A profile without a password cannot sign in from outside", code = "remote-passwordless")
        val onRun = tap(FakeWaysApi().apply { runFailure = blocked })
        onRun.play(film)
        settle(onRun)
        assertEquals(0, onRun.opened)
        assertEquals(1, onRun.failed.size)

        val onTake = tap(client = clientAnswering(403, """{"error":"No","code":"remote-passwordless"}"""))
        onTake.play(members)
        settle(onTake)
        assertEquals(0, onTake.opened)
        assertEquals(1, onTake.failures.size)
        // A 403 that is only «not allowed» is the page's own business: it opens.
        val refused = tap(FakeWaysApi().apply { runFailure = ApiException(403, "Not allowed") })
        refused.play(film)
        settle(refused)
        assertEquals(1, refused.opened)
    }

    @Test
    fun aServerOutOfReachOpensNoPageOnTheRunOrOnTheTake() = runTest {
        val onRun = tap(FakeWaysApi().apply { runFailure = IOException("Unable to resolve host") })
        onRun.play(film)
        settle(onRun)
        assertEquals(0, onRun.opened)
        assertEquals(1, onRun.failed.size)

        // Nothing listens on the port: the take cannot reach the server.
        val onTake = tap()
        onTake.play(members)
        settle(onTake)
        assertEquals(0, onTake.opened)
        assertEquals(1, onTake.failures.size)
        assertTrue(onTake.failures.single() !is ApiException)
        assertTrue(onTake.api.runRequests.isEmpty())
    }

    /** One start at a time stays: a tap while a failing run is going is the same tap, the page opens once. */
    @Test
    fun aFailingRunOpensThePageOnceForTwoTaps() = runTest {
        val api = FakeWaysApi().apply {
            runFailure = ApiException(500, "Server error")
            runGate = CompletableDeferred()
        }
        val t = tap(api)
        t.play(film)
        t.play(film)
        runCurrent()
        t.play(show)
        runCurrent()
        assertEquals(1, api.runRequests.size)
        api.runGate!!.complete(Unit)
        runCurrent()
        assertEquals(1, t.opened)
        assertFalse(t.starter.isStarting)
    }

    // endregion
}
