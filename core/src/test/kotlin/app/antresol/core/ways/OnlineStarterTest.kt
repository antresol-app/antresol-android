package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.Card
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
