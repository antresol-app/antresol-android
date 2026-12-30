package app.antresol.tv.ui.player

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.trailers.TrailerPhase
import app.antresol.ui.trailers.TrailerPlayerViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Home and back: the picture's surface went, and with it the video decoder. A new decoder starts at the next key frame of
 * what the player had not read yet, seconds past the place; a seek makes it read from the key frame before the place. The
 * seek has to name another millisecond than the current one: ExoPlayer does nothing for a seek to where it stands.
 *
 * A stream without a seek index takes any seek as a seek to its start, so it is left alone. `no-seek-index.mkv` is the
 * sample clip as Matroska with the cues' id spoiled: `ffmpeg -i trailer-sample.mp4 -c copy x.mkv`, then every
 * `1C53BB6B` in it becomes `1C53BB6C`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackgroundReturnTest : PlayerModelTest() {
    private val trailers = ViewModelStore()

    @After
    fun closeTrailers() = trailers.clear()

    @Test
    fun aFilmPlayedAsItIsIsSoughtToItsPlaceOnReturn() {
        val model = film()
        assertSoughtToItsPlace(model.player, model::onBackground, model::onForeground)
    }

    @Test
    fun aFilmThatCannotBeSoughtKeepsItsPlaceOnReturn() {
        fake.clip = NO_SEEK_INDEX
        val model = film()
        assertKeepsItsPlace(model.player, model::togglePlayPause, model::onBackground, model::onForeground)
    }

    /** Another device may have watched on while this one was away: what stood here then is not written again. */
    @Test
    fun aFilmClosedAfterTheReturnWithoutPlayingIsNotWrittenAgain() {
        val model = film()
        waitUntil("some seconds in, at ${model.player.currentPosition}") { model.player.currentPosition >= 2_000 }
        model.togglePlayPause()
        model.onBackground()
        idle(1_000)
        val written = fake.progressSaves.toList()
        assertTrue("the place was written on the way out", written.isNotEmpty())
        model.onForeground()
        idle(1_000)
        model.close()
        idle(2_000)
        assertEquals(written, fake.progressSaves.toList())
    }

    @Test
    fun aPlaceThatDidNotReachTheServerIsWrittenOnClose() {
        val model = film()
        waitUntil("some seconds in, at ${model.player.currentPosition}") { model.player.currentPosition >= 2_000 }
        model.togglePlayPause()
        fake.progressFails = true
        model.onBackground()
        idle(1_000)
        model.onForeground()
        idle(1_000)
        fake.progressFails = false
        val written = fake.progressSaves.size
        model.close()
        waitUntil("the place is written") { fake.progressSaves.size > written }
    }

    @Test
    fun aTrailerIsSoughtToItsPlaceOnReturn() {
        val model = trailer()
        assertSoughtToItsPlace(model.player, model::onBackground, model::onForeground)
    }

    @Test
    fun aTrailerThatCannotBeSoughtKeepsItsPlaceOnReturn() {
        fake.clip = NO_SEEK_INDEX
        val model = trailer()
        assertKeepsItsPlace(model.player, model::togglePlayPause, model::onBackground, model::onForeground)
    }

    private fun film(): PlayerViewModel {
        fake.playable = true
        signIn()
        val model = open {
            PlayerViewModel(app, app.session.requireClient(), app.appScope, movie, ResumeMode.FromStart, TvPreferences(), app.pendingWrites)
        }
        waitPlaying(model)
        return model
    }

    private fun trailer(): TrailerPlayerViewModel {
        signIn()
        val factory = viewModelFactory {
            initializer { TrailerPlayerViewModel(app, app.session.requireClient(), "/api/trailers/movieTrailer1/play", "Trailer") }
        }
        val model = ViewModelProvider(trailers, factory)[TrailerPlayerViewModel::class.java]
        waitUntil("the trailer plays, is ${model.phase}") { model.phase == TrailerPhase.Playing }
        return model
    }

    private fun assertSoughtToItsPlace(player: Player, background: () -> Unit, foreground: () -> Unit) {
        val seeks = ArrayList<Pair<Long, Long>>()
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) seeks += oldPosition.positionMs to newPosition.positionMs
            }
        })
        background()
        idle(500)
        foreground()
        idle(500)
        assertTrue("no seek on return", seeks.isNotEmpty())
        val (from, to) = seeks.last()
        assertNotEquals("a seek to the same millisecond is ignored by the player", from, to)
        assertTrue("sought away from the place: $seeks", kotlin.math.abs(to - from) < 500)
    }

    private fun assertKeepsItsPlace(player: Player, pause: () -> Unit, background: () -> Unit, foreground: () -> Unit) {
        waitUntil("some seconds in, at ${player.currentPosition}") { player.currentPosition >= 2_000 }
        assertFalse("the clip has no seek index", player.isCurrentMediaItemSeekable)
        pause()
        idle(300)
        val before = player.currentPosition
        background()
        idle(500)
        foreground()
        idle(1_000)
        assertTrue("the place is lost on return: $before -> ${player.currentPosition}", player.currentPosition >= before - 500)
    }

    private companion object {
        const val NO_SEEK_INDEX = "no-seek-index.mkv"
    }
}
