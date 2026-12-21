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
