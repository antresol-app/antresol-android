package app.antresol.mobile.player

import android.content.Intent
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Profile
import app.antresol.core.model.RankedOffer
import app.antresol.core.session.AuthState
import app.antresol.core.ways.PlaybackDisplay
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayInstead
import app.antresol.core.ways.WayPlayback
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.WayTicket
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.AntresolMobileApp
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.VideoPlayerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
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

/** The player of a slow start with a stream beside it: it plays that one instead, and reports the place of an input. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w780dp-h360dp-land-xxhdpi")
class PlayerInsteadTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private var open: ActivityController<VideoPlayerActivity>? = null

    @Before
    fun setUp() {
        fake.addons = true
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
        close()
        fake.shutdown()
    }

    private fun close() {
        open?.let { it.get().finish(); it.pause().stop().destroy() }
        open = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "No $what; requests ${fake.requests.takeLast(12)}" }
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    @Test
    fun theOfferedStreamPlaysInPlaceOfTheOneStillPreparedAndItsPlaceIsReported() {
        fake.inputPendingAsks = 1_000
        val way = AddonWay("watch", addonId = "alpha")
        val target = WayTarget("series", 1399, inLibrary = false, title = "Show")
        val other = WayInstead(WayCall(way, target, 1, 2, byHand = true), "o-next", RankedOffer(voice = "Original"), since = 0)
        val call = WayCall(way, target, 1, 2, instead = other)
        val token = WayTicket.put(WayPlayback.Input("in-1", PlaybackDisplay("Show"), call))
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, Intent(app, VideoPlayerActivity::class.java).putExtra("way", token))
        open = controller
        val model = ViewModelProvider(controller.setup().get())[VideoPlayerViewModel::class.java]
        waitUntil("first ask") { fake.requests.contains("POST /api/play/input/in-1") }
        assertNotNull(model.instead)

        fake.inputPendingAsks = 0
        model.playInstead()
        assertNull(model.instead)
        waitUntil("it plays") { model.phase == PlayerPhase.Playing }
        assertTrue(fake.addonCalls.toString(), fake.addonCalls.any { it.startsWith("POST app/run") && it.contains("\"ref\":\"o-next\"") })

        close()
        waitUntil("the place") { fake.inputProgress.isNotEmpty() }
        assertTrue(fake.inputProgress.last(), fake.inputProgress.last().contains("\"durationMs\":30000"))
    }
}
