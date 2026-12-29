package app.antresol.tv.ui.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.ResumeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A seek that needs a new stream waits a moment before it asks for one; «Next Episode» in that moment is not seeked by it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SeekThenNextTest : PlayerModelTest() {
    /** The third episode plays from 15 s of its HLS stream; the next one will be a direct stream from the start. */
    private fun playing(): PlayerViewModel {
        fake.playable = true
        fake.hls = true
        fake.startSec = 15
        signIn()
        val player = open {
            PlayerViewModel(app, app.session.requireClient(), app.appScope, episodes[2], ResumeMode.FromStart, TvPreferences(), app.pendingWrites)
        }
        waitUntil("the stream and the next episode") { player.canSeek && player.nextEpisode != null }
        return player
    }

    @Test
    fun theNextEpisodeOpensOnceAndTheOldOneKeepsTheSeek() {
        val player = playing()
        val next = player.nextEpisode!!.id
        fake.hls = false
        fake.startSec = 0
        player.seekTo(5_000)
        player.playNext()
        waitUntil("the next episode") { player.item?.id == next && player.canSeek }
        waitPlaying(player)
        idle(1_500)
        assertEquals("one request for each episode", listOf(fileOf(episodes[2]), fileOf(next)), playedFiles)
        assertFalse(player.isSeeking)
        assertEquals("the episode left is saved where the viewer went", listOf("""${episodes[2]} {"positionMs":5000,"durationMs":30000}"""), fake.progressSaves.toList())
    }

    @Test
    fun thePlayerClosedBeforeTheSeekRunsKeepsTheSeek() {
        val player = playing()
        player.seekTo(5_000)
        assertSavedAtTheSeek(player)
    }

    @Test
    fun thePlayerClosedWhileTheSeekOpensItsStreamKeepsTheSeek() {
        val player = playing()
        player.seekTo(5_000)
        waitUntil("the new stream is being opened") { !player.canSeek }
        assertSavedAtTheSeek(player)
    }

    /** The screen closes [player] first and lets go of it a moment later. */
    private fun assertSavedAtTheSeek(player: PlayerViewModel) {
        player.close()
        idle(1_000)
        closeAll()
        idle(500)
        assertEquals("the last save", """${episodes[2]} {"positionMs":5000,"durationMs":30000}""", fake.progressSaves.lastOrNull())
    }

    @Test
    fun aSlowNextEpisodeIsNotHeldAtTheOldSeek() {
        val player = playing()
        val next = player.nextEpisode!!.id
        fake.hls = false
        fake.startSec = 0
        fake.itemDelayMs = 1_500
        player.seekTo(5_000)
        player.playNext()
        waitUntil("the next episode") { player.item?.id == next && player.canSeek }
        waitPlaying(player)
        idle(500)
        assertFalse(player.isSeeking)
        assertEquals("the place is the player's own", player.player.currentPosition.toDouble(), player.positionNowMs().toDouble(), 1_000.0)
        closeAll()
        waitUntil("the final save of the next episode") { fake.progressSaves.any { it.startsWith("$next ") } }
        assertFalse("the old seek is not its place: ${fake.progressSaves}", fake.progressSaves.any { it.startsWith("$next ") && "\"positionMs\":5000," in it })
    }
}
