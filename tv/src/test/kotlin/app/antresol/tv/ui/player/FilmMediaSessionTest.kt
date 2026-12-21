package app.antresol.tv.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.Player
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** What the system sees of a film: the file's length and place, seeking, and the next episode as «next». */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class FilmMediaSessionTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val store = ViewModelStore()

    private fun player(itemId: Long): PlayerViewModel {
        fake.playable = true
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
                    app, client, app.appScope, itemId, ResumeMode.FromStart, TvPreferences(), app.pendingWrites,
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
    fun aFilmSeeksAndHasNoNext() {
        val viewModel = player(FakeServer.MOVIE_ID)
        waitUntil { viewModel.phase == PlayerPhase.Playing }
        val seen = FilmSessionPlayer(viewModel)
        val session = buildFilmSession(app, seen)
        try {
            assertEquals(30_000L, seen.duration)
            assertTrue(seen.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
            assertTrue(seen.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
            assertFalse(seen.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertFalse(seen.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            seen.seekTo(12_000)
            assertEquals(12_000L, seen.currentPosition)
            seen.seekForward()
            assertEquals(22_000L, seen.currentPosition)
            seen.pause()
            assertFalse(viewModel.player.playWhenReady)
            assertEquals(viewModel.item?.title, seen.mediaMetadata.title.toString())
        } finally {
            session.release()
        }
    }

    @Test
    fun anEpisodeOffersTheNextOne() {
        val viewModel = player(FakeServer.EPISODE_IDS[0])
        waitUntil { viewModel.phase == PlayerPhase.Playing && viewModel.nextEpisode != null }
        val seen = FilmSessionPlayer(viewModel)
        assertTrue(seen.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        seen.seekToNext()
        waitUntil { viewModel.item?.id == FakeServer.EPISODE_IDS[1] }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out; requests: ${fake.requests}" }
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }
}
