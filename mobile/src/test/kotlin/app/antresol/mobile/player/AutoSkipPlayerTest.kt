package app.antresol.mobile.player

import android.content.Intent
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.AntresolMobileApp
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.playback.VideoPlayerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * «Пропускать сам» in the player, against [FakeServer] (an intro from the very start of the clip): the pill shows at once
 * and the jump comes only after it has had two seconds of playing; a press jumps at once and leaves no note.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w780dp-h360dp-land-xxhdpi")
class AutoSkipPlayerTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private var open: ActivityController<VideoPlayerActivity>? = null

    @Before
    fun setUp() {
        fake.playable = true
        fake.autoSkipIntro = true
        fake.segmentsJson = """{"kind":"intro","startSec":0,"endSec":20}"""
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
    }

    @After
    fun tearDown() {
        open?.let { it.get().finish(); it.pause().stop().destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        fake.shutdown()
    }

    @Test
    fun thePillHasItsTwoSecondsBeforeTheJump() {
        val player = play()
        var playedTo = 0L
        waitUntil("the jump") {
            val at = player.player.currentPosition
            if (player.skipNote == null && at < 19_000) playedTo = at
            player.skipNote != null && at >= 19_000
        }
        assertTrue("jumped after $playedTo ms of the intro", playedTo >= 1_500)
    }

    @Test
    fun thePillPlaysOnForAWhileWhenItShows() {
        val player = play()
        waitUntil("the pill") { player.skipPill != null }
        idle(1_000)
        assertNull("a second in, still there", player.skipNote)
        assertTrue("still in the intro, at ${player.player.currentPosition}", player.player.currentPosition < 19_000)
        player.pressSkip()
        waitUntil("the jump") { player.player.currentPosition >= 19_000 }
        idle(2_500)
        assertNull("pressed: nothing was skipped by itself", player.skipNote)
    }

    private fun play(): VideoPlayerViewModel {
        val intent = Intent(app, VideoPlayerActivity::class.java).putExtra("itemId", FakeServer.MOVIE_ID)
            .putExtra("resume", ResumeMode.FromStart.name)
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent)
        open = controller
        val player = ViewModelProvider(controller.setup().get())[VideoPlayerViewModel::class.java]
        waitUntil("it plays, the profile's skips read") { player.phase == PlayerPhase.Playing && player.autoSkip.intro }
        return player
    }

    private fun idle(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) step()
    }

    private fun step() {
        shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
        Thread.sleep(20)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) {
                "Timed out waiting: $what; at ${open?.get()?.let { ViewModelProvider(it)[VideoPlayerViewModel::class.java].player.currentPosition }}"
            }
            step()
        }
    }
}
