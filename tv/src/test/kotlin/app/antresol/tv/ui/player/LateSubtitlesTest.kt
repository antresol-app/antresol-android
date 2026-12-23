package app.antresol.tv.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.AntresolTvApp
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** A film does not wait for its subtitles: it starts after about 1.5 s without them and takes the track when it comes. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LateSubtitlesTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val store = ViewModelStore()

    private fun player(subtitleDelayMs: Long): PlayerViewModel {
        fake.playable = true
        fake.subtitleDelayMs = subtitleDelayMs
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        val client = app.session.requireClient()
        return ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = PlayerViewModel(
                    app, client, app.appScope, FakeServer.MOVIE_ID, ResumeMode.FromStart,
                    TvPreferences(subtitleLanguage = "en"), app.pendingWrites,
                ) as T
            },
        )["player", PlayerViewModel::class.java]
    }

    @After
    fun tearDown() {
        store.clear()
        fake.shutdown()
    }

    @Test
    fun aSlowTrackDoesNotHoldTheStartAndIsAttachedWhereTheVideoIs() {
        val player = player(subtitleDelayMs = 5_000)
        waitUntil(timeoutMs = 4_000) { player.phase == PlayerPhase.Playing }
        assertNull(player.selectedSubtitle)
        player.seekTo(12_000)
        waitUntil { player.selectedSubtitle != null }
        idle(500)
        assertEquals("en", player.selectedSubtitle?.lang)
        assertTrue("position kept, was ${player.player.currentPosition}", player.player.currentPosition >= 12_000)
        assertEquals(1, player.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
        assertTrue(player.player.playWhenReady)
    }

    @Test
    fun aPausedVideoIsNotLoadedAgainUntilItPlays() {
        val player = player(subtitleDelayMs = 3_000)
        waitUntil { player.phase == PlayerPhase.Playing }
        player.togglePlayPause()
        waitUntil { player.selectedSubtitle != null }
        idle(1_000)
        assertEquals(0, player.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
        player.togglePlayPause()
        waitUntil { player.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size == 1 }
    }

    @Test
    fun turningSubtitlesOffWhileTheyLoadStands() {
        val player = player(subtitleDelayMs = 3_000)
        waitUntil { player.phase == PlayerPhase.Playing }
        player.selectSubtitle(null)
        idle(4_000)
        assertNull(player.selectedSubtitle)
    }

    /**
     * The server extracts the track for minutes and gives it in parts; meanwhile the app went to the background and gave its
     * stream back. The whole track, arriving then, must not load the stopped stream (its playlist is gone, and the recovery
     * would open a new transcode for nobody): the return opens the stream once, with the whole text.
     */
    @Test
    fun theWholeTrackArrivingInTheBackgroundWaitsForTheReturn() {
        fake.hls = true
        fake.subtitlePartial = true
        val player = player(subtitleDelayMs = 0)
        waitUntil { player.phase == PlayerPhase.Playing && player.selectedSubtitle != null && playlists() == 1 }
        player.onBackground()
        waitUntil { fake.requests.contains("DELETE /api/hls/h1") }
        fake.subtitlePartial = false
        waitForTheWholeTrack()
        assertEquals("the stopped stream was loaded again", 1, playlists())
        assertEquals(1, fake.plays.size)
        player.onForeground()
        waitUntil { playlists() == 2 }
        idle(1_000)
        assertEquals(2, playlists())
        assertEquals(2, fake.plays.size)
        assertTrue(subtitleText(player), subtitleText(player).contains("A line"))
    }

    /** A direct stream has no session to give back and is not opened again on return: the track is loaded then. */
    @Test
    fun theWholeTrackOfADirectStreamIsLoadedOnReturn() {
        fake.subtitlePartial = true
        val player = player(subtitleDelayMs = 0)
        waitUntil { player.phase == PlayerPhase.Playing && player.selectedSubtitle != null }
        player.onBackground()
        fake.subtitlePartial = false
        waitForTheWholeTrack()
        assertTrue(subtitleText(player), subtitleText(player).contains("The first line"))
        player.onForeground()
        waitUntil { subtitleText(player).contains("A line") }
        assertEquals(1, fake.plays.size)
    }

    /** The same for a track picked in the menu whose text only comes after the app went to the background. */
    @Test
    fun aPickedTrackArrivingInTheBackgroundWaitsForTheReturn() {
        fake.hls = true
        val player = player(subtitleDelayMs = 0)
        waitUntil { player.phase == PlayerPhase.Playing && player.selectedSubtitle != null && playlists() == 1 }
        val track = requireNotNull(player.selectedSubtitle)
        player.selectSubtitle(null)
        player.onBackground()
        waitUntil { fake.requests.contains("DELETE /api/hls/h1") }
        player.selectSubtitle(track)
        idle(1_000)
        assertEquals("the stopped stream was loaded again", 1, playlists())
        player.onForeground()
        waitUntil { playlists() == 2 }
        idle(1_000)
        assertEquals(2, playlists())
        assertTrue(subtitleText(player), subtitleText(player).contains("A line"))
    }

    private fun playlists() = fake.requests.count { it.startsWith("GET /api/hls/") }

    /** One more ask than so far, and the time its answer takes to reach the player. */
    private fun waitForTheWholeTrack() {
        fun asks() = fake.requests.count { it.startsWith("GET /api/subtitles/") }
        val before = asks()
        waitUntil { asks() > before }
        idle(1_000)
    }

    /** The text the player was given last. */
    private fun subtitleText(player: PlayerViewModel): String =
        File(requireNotNull(player.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.singleOrNull()?.uri?.path)).readText()

    private fun idle(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out; requests: ${fake.requests}" }
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }
}
