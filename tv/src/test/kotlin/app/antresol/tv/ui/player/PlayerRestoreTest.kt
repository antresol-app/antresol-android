package app.antresol.tv.ui.player

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.RunRequest
import app.antresol.core.ways.PlaybackDisplay
import app.antresol.core.ways.WayPlayback
import app.antresol.fixtures.FakeServer
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A player made again from its screen's saved state (the process was killed in the background) goes on with what the one
 * before was at, from the progress the server has; how that one was launched no longer counts.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PlayerRestoreTest : PlayerModelTest() {
    private var saved = SavedStateHandle()

    /** A player with this launch: the same each time, as an intent or a route is. */
    private fun launch(itemId: Long, mode: ResumeMode = ResumeMode.Resume, startAtMs: Long? = null, way: WayPlayback? = null) = open {
        PlayerViewModel(
            app, app.session.requireClient(), app.appScope, itemId, mode, TvPreferences(), app.pendingWrites,
            way = way, waysSource = app.ways, startAtMs = startAtMs, savedState = saved,
        )
    }

    /** The process is gone, with what the player held; its saved state is not. */
    private fun kill() {
        saved = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        closeAll()
    }

    /** The stream of the way's [episode], as the page that ran it hands it to the player. */
    private fun stream(episode: Int): WayPlayback {
        val request = RunRequest("watch", "series", FakeServer.SERIES_TMDB, season = 1, episode = episode, quick = true)
        val play = runBlocking { app.session.requireClient().wayRun("alpha", request).play!! }
        return WayPlayback.Direct("alpha", request, play, PlaybackDisplay("The Test Show", season = 1, episode = episode), way(episode, startSec = 12.0))
    }

    private fun addonServer() {
        fake.addons = true
        fake.wayDirect = true
        fake.animeSeasons = true // the title's episode guide
        signIn()
    }

    @Test
    fun aFilmStartedFromTheBeginningGoesOnWhereItWas() {
        fake.playable = true
        // Somebody of the family is elsewhere in it: the first start of a TV player would ask.
        fake.family[movie] = listOf(FakeServer.FakeFamilyMember(2, "Anna", movie, positionMs = 3_000, durationMs = 30_000))
        signIn()
        waitPlaying(launch(movie, ResumeMode.FromStart))
        assertFalse(fake.plays.single(), fake.plays.single().contains("startSec"))
        kill()
        fake.progress[movie] = 21_000L to 30_000L
        waitPlaying(launch(movie, ResumeMode.FromStart))
        assertEquals(2, fake.plays.size)
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":21"))
    }

    @Test
    fun aSentPlaceIsUsedOnce() {
        fake.playable = true
        signIn()
        waitPlaying(launch(movie, ResumeMode.Chosen, startAtMs = 9_000))
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":9"))
        kill()
        fake.progress[movie] = 21_000L to 30_000L
        waitPlaying(launch(movie, ResumeMode.Chosen, startAtMs = 9_000))
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":21"))
    }

    /** Killed before it wrote any progress: what the server has counts all the same, here an older place. */
    @Test
    fun beforeTheFirstProgressTheServersPlaceStands() {
        fake.playable = true
        fake.progress[movie] = 15_000L to 30_000L
        signIn()
        waitPlaying(launch(movie, ResumeMode.FromStart))
        kill()
        waitPlaying(launch(movie, ResumeMode.FromStart))
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":15"))
    }

    @Test
    fun aSeriesGoesOnWithTheEpisodeItPlayed() {
        fake.playable = true
        signIn()
        val player = launch(FakeServer.SERIES_ID)
        waitPlaying(player)
        val first = playedFiles.single()
        waitUntil("the next episode") { player.nextEpisode != null }
        val next = fileOf(player.nextEpisode!!.id)
        player.playNext()
        waitUntil("it plays") { playedFiles.size == 2 && player.phase == PlayerPhase.Playing }
        kill()
        waitPlaying(launch(FakeServer.SERIES_ID))
        assertEquals(listOf(first, next, next), playedFiles)
    }

    /** The episode ended and «Up Next» was on the screen: that one is watched, the next one plays. */
    @Test
    fun atUpNextTheNextEpisodePlays() {
        fake.playable = true
        signIn()
        val player = launch(episodes[2])
        waitUntil("the next episode") { player.nextEpisode != null }
        waitPlaying(player)
        player.seekTo(29_000)
        waitUntil("Up Next") { player.phase is PlayerPhase.UpNext }
        player.onBackground()
        kill()
        waitPlaying(launch(episodes[2]))
        assertEquals(listOf(fileOf(episodes[2]), fileOf(episodes[3])), playedFiles)
    }

    @Test
    fun aWayRunsAgainForTheEpisodeThatPlayed() {
        addonServer()
        val player = launch(0, way = stream(1))
        waitUntil("the next episode") { player.nextEpisode != null }
        waitPlaying(player)
        player.playNext()
        waitUntil("it is run") { runs.last().contains("\"episode\":2") }
        waitPlaying(player)
        val before = runs.size
        kill()
        // The token of the launch died with the process.
        val again = launch(0)
        waitPlaying(again)
        assertEquals(before + 1, runs.size)
        assertTrue(runs.last(), runs.last().contains("\"episode\":2") && runs.last().contains("\"quick\":true"))
        assertFalse("where to start is the addon's to say", runs.last().contains("startSec"))
        assertTrue("its own choice is offered again", again.canChooseSource)
    }

    @Test
    fun aStreamWhoseRunIsNotKnownCloses() {
        addonServer()
        waitPlaying(launch(0, way = (stream(1) as WayPlayback.Direct).copy(call = null)))
        kill()
        assertEquals(PlayerPhase.Finished, launch(0).phase)
    }
}
