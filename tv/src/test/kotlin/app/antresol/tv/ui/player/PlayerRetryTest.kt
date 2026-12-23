package app.antresol.tv.ui.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.RunRequest
import app.antresol.core.ways.PlaybackDisplay
import app.antresol.core.ways.WayPlayback
import app.antresol.fixtures.FakeServer
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.ResumeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** «Try Again» makes the start that failed again, as it was asked: not another item, not the episode before. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PlayerRetryTest : PlayerModelTest() {
    private fun library(itemId: Long, mode: ResumeMode, startAtMs: Long? = null) = open {
        PlayerViewModel(app, app.session.requireClient(), app.appScope, itemId, mode, TvPreferences(), app.pendingWrites, startAtMs = startAtMs)
    }

    private fun ofWay(way: WayPlayback) = open {
        PlayerViewModel(app, app.session.requireClient(), app.appScope, 0, ResumeMode.Resume, TvPreferences(), app.pendingWrites, way = way, waysSource = app.ways)
    }

    @Test
    fun aRefusedInputIsAskedAgain() {
        fake.addons = true
        fake.inputRefused = true
        signIn()
        val player = ofWay(WayPlayback.Input("in-1", PlaybackDisplay("The Test Show")))
        waitFailed(player)
        fake.inputRefused = false
        player.retry()
        waitPlaying(player)
        assertEquals(2, fake.requests.count { it == "POST /api/play/input/in-1" })
        assertTrue("no library item is behind it", fake.requests.none { it.startsWith("GET /api/items/0") })
    }

    @Test
    fun theNextEpisodeOfAWayIsRunAgainNotTheOneThatEnded() {
        fake.addons = true
        fake.wayDirect = true
        fake.animeSeasons = true // the title's episode guide
        signIn()
        val first = runBlocking { app.session.requireClient().wayRun("alpha", runRequest(1)).play!! }
        val player = ofWay(WayPlayback.Direct("alpha", runRequest(1), first, PlaybackDisplay("The Test Show"), way(1)))
        waitUntil("the next episode") { player.nextEpisode != null }
        waitPlaying(player)
        fake.runFailure = 502 to "The source did not answer"
        player.playNext()
        waitFailed(player)
        fake.runFailure = null
        val before = runs.size
        player.retry()
        waitUntil("it is run again") { runs.size > before }
        waitPlaying(player)
        assertTrue(runs.last(), runs.last().contains("\"episode\":2"))
        assertFalse(runs.last(), runs.last().contains("\"refresh\":true"))
    }

    @Test
    fun theNextEpisodeOfTheLibraryIsOpenedAgainNotTheOneThatEnded() {
        fake.playable = true
        signIn()
        val player = library(episodes[2], ResumeMode.Resume)
        waitUntil("the next episode") { player.nextEpisode != null }
        waitPlaying(player)
        fake.failingItems += episodes[3]
        player.playNext()
        waitFailed(player)
        fake.failingItems.clear()
        player.retry()
        waitPlaying(player)
        assertEquals(listOf(fileOf(episodes[2]), fileOf(episodes[3])), playedFiles)
    }

    @Test
    fun aStartFromTheBeginningStaysOne() {
        fake.progress[movie] = 12 * min to 104 * min
        signIn()
        val player = library(movie, ResumeMode.FromStart) // the fake has no stream for it yet
        waitFailed(player)
        fake.playable = true
        player.retry()
        waitPlaying(player)
        assertEquals(2, fake.plays.size)
        assertFalse(fake.plays.last(), fake.plays.last().contains("startSec"))
    }

    @Test
    fun aSentPlaceStaysTheStart() {
        fake.progress[movie] = 12 * min to 104 * min
        signIn()
        val player = library(movie, ResumeMode.Chosen, startAtMs = 43_000)
        waitFailed(player)
        fake.playable = true
        player.retry()
        waitPlaying(player)
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":43"))
    }

    private fun runRequest(episode: Int) =
        RunRequest("watch", "series", FakeServer.SERIES_TMDB, season = 1, episode = episode, quick = true)
}
