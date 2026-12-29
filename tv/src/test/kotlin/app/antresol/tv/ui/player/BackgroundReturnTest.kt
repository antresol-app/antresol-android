package app.antresol.tv.ui.player

import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.ResumeMode
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Home and back: the picture's surface went, and with it the video decoder. A new decoder starts at the next key frame of
 * what the player had not read yet, seconds past the place; a seek makes it read from the key frame before the place. The
 * seek has to name another millisecond than the current one: ExoPlayer does nothing for a seek to where it stands.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackgroundReturnTest : PlayerModelTest() {
    @Test
    fun aFilmPlayedAsItIsIsSoughtToItsPlaceOnReturn() {
        fake.playable = true
        signIn()
        val model = open {
            PlayerViewModel(app, app.session.requireClient(), app.appScope, movie, ResumeMode.FromStart, TvPreferences(), app.pendingWrites)
        }
        waitPlaying(model)
        val seeks = ArrayList<Pair<Long, Long>>()
        model.player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) seeks += oldPosition.positionMs to newPosition.positionMs
            }
        })
        model.onBackground()
        idle(500)
        model.onForeground()
        idle(500)
        assertTrue("no seek on return", seeks.isNotEmpty())
        val (from, to) = seeks.last()
        assertNotEquals("a seek to the same millisecond is ignored by the player", from, to)
        assertTrue("sought away from the place: $seeks", kotlin.math.abs(to - from) < 500)
    }
}
