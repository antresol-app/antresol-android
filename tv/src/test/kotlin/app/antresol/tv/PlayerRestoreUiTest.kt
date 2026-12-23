package app.antresol.tv

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.homechannels.DeepLinkRequest
import app.antresol.tv.homechannels.HomeLink
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * The app the box killed in the background comes back to the player, on the episode that played last. Without a Compose rule:
 * its effects run on whatever thread resumed them, and the player only takes calls on the main one.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class PlayerRestoreUiTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private var open: ActivityController<MainActivity>? = null
    private val episodes = FakeServer.EPISODE_IDS

    @Before
    fun setUp() {
        fake.playable = true
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
    }

    @After
    fun tearDown() {
        open?.pause()?.stop()?.destroy()
        fake.shutdown()
    }

    private fun launch(saved: Bundle?): MainActivity {
        val controller = Robolectric.buildActivity(MainActivity::class.java, Intent(app, MainActivity::class.java))
        open = controller
        return (if (saved == null) controller.setup() else controller.setup(saved)).get()
    }

    @Test
    fun afterNextEpisodeTheRestoredPlayerIsOnThatEpisode() {
        val first = launch(null)
        waitFor("the home page") { fake.requests.any { it.startsWith("GET /api/home") } }
        app.deepLinkRequested.value = DeepLinkRequest(HomeLink.Play(episodes[2], 1), SystemClock.elapsedRealtime())
        waitFor("the episode plays") { fake.plays.size == 1 && fake.requests.any { it.startsWith("GET /api/stream/") } }
        waitFor("the next one plays") {
            // The key does nothing until the next episode is known, nor while that one is loading.
            if (fake.plays.size == 1) {
                first.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
                first.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT))
            }
            fake.plays.size == 2
        }
        val saved = Bundle()
        requireNotNull(open).pause().stop().saveInstanceState(saved).destroy()
        open = null
        fake.progress[episodes[3]] = 21_000L to 30_000L

        launch(saved)
        waitFor("something plays") { fake.plays.size == 3 }
        assertEquals("${1000 + episodes[3]}", fake.plays.last().substringBefore(' '))
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":21"))
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting: $what; plays ${fake.plays}; requests ${fake.requests.takeLast(14)}" }
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }
}
