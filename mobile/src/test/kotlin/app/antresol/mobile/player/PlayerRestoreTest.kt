package app.antresol.mobile.player

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.AudioTrack
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.AntresolMobileApp
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.playback.VideoPlayerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The player the system makes again after its process was killed: the launch's intent and the saved state are all there is of
 * the one before. It goes on with what played last, from the progress the server has by then.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w780dp-h360dp-land-xxhdpi")
class PlayerRestoreTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private var open: ActivityController<VideoPlayerActivity>? = null

    private val movie = FakeServer.MOVIE_ID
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
    }

    @After
    fun tearDown() {
        open?.let { it.get().finish(); it.pause().stop().destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        fake.shutdown()
    }

    private fun play(intent: Intent, saved: Bundle? = null): VideoPlayerActivity {
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent)
        open = controller
        return (if (saved == null) controller.setup() else controller.setup(saved)).get()
    }

    /** Home, then the system takes the activity with all it held: what is left is the saved state. */
    private fun kill(): Bundle {
        val saved = Bundle()
        val controller = requireNotNull(open)
        controller.pause().stop().saveInstanceState(saved).destroy()
        open = null
        return saved
    }

    private fun model(activity: VideoPlayerActivity) = ViewModelProvider(activity)[VideoPlayerViewModel::class.java]

    private fun intentOf(itemId: Long, mode: ResumeMode) =
        Intent(app, VideoPlayerActivity::class.java).putExtra("itemId", itemId).putExtra("resume", mode.name)

    @Test
    fun aVoicePickedInTheEpisodePlayingIsRemembered() {
        val player = play(intentOf(episodes[2], ResumeMode.FromStart))
        waitUntil("it plays") { model(player).phase == PlayerPhase.Playing }
        model(player).selectAudio(AudioTrack(index = 2, lang = "rus", title = "Studio"))
        waitUntil("the choice is sent") { fake.requests.contains("PUT /api/items/${episodes[2]}/track-prefs") }
    }

    @Test
    fun theEpisodeThatPlayedLastGoesOn() {
        val intent = intentOf(episodes[2], ResumeMode.FromStart)
        val first = play(intent)
        waitUntil("the next episode") { model(first).nextEpisode != null && model(first).phase == PlayerPhase.Playing }
        model(first).playNext()
        waitUntil("it plays") { fake.plays.size == 2 && model(first).phase == PlayerPhase.Playing }
        val saved = kill()
        fake.progress[episodes[3]] = 21_000L to 30_000L
        val second = play(intent, saved)
        waitUntil("something plays") { fake.plays.size == 3 && model(second).phase == PlayerPhase.Playing }
        assertEquals("${1000 + episodes[3]}", fake.plays.last().substringBefore(' '))
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":21"))
    }

    @Test
    fun aPlayerOpenedByAnInvitationGoesOnAloneFromTheSavedPlace() {
        val intent = Intent(app, VideoPlayerActivity::class.java).putExtra("itemId", movie).putExtra("resume", ResumeMode.Chosen.name)
            .putExtra("asksOwnMark", false).putExtra("togetherSession", 7L).putExtra("startAtMs", 9_000L)
        val first = play(intent)
        waitUntil("it plays") { model(first).phase == PlayerPhase.Playing }
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":9"))
        waitUntil("the join") { fake.requests.any { it == "POST /api/me/together/7/join" } }
        val joins = fake.requests.count { it == "POST /api/me/together/7/join" }
        val saved = kill()
        fake.progress[movie] = 21_000L to 30_000L
        val second = play(intent, saved)
        waitUntil("something plays") { fake.plays.size == 2 && model(second).phase == PlayerPhase.Playing }
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":21"))
        assertEquals("not joined again", joins, fake.requests.count { it == "POST /api/me/together/7/join" })
    }

    /** The invitation's player killed before it wrote any progress: the place to join at is over, the server has none. */
    @Test
    fun withNoProgressYetItStartsAtTheBeginning() {
        val intent = Intent(app, VideoPlayerActivity::class.java).putExtra("itemId", movie).putExtra("resume", ResumeMode.Chosen.name)
            .putExtra("asksOwnMark", false).putExtra("togetherSession", 7L).putExtra("startAtMs", 9_000L)
        val first = play(intent)
        waitUntil("it plays") { model(first).phase == PlayerPhase.Playing }
        val second = play(intent, kill())
        waitUntil("something plays") { fake.plays.size == 2 && model(second).phase == PlayerPhase.Playing }
        assertFalse(fake.plays.last(), fake.plays.last().contains("startSec"))
    }

    /** Only the player's activity comes back: nothing else of the new process has loaded the session. */
    @Test
    fun theSessionIsLoadedFirstInANewProcess() {
        val intent = intentOf(movie, ResumeMode.FromStart)
        val first = play(intent)
        waitUntil("it plays") { model(first).phase == PlayerPhase.Playing }
        val saved = kill()
        fake.progress[movie] = 21_000L to 30_000L
        app.onCreate()
        assertEquals(AuthState.Starting, app.session.state.value)
        play(intent, saved)
        waitUntil("something plays") { fake.plays.size == 2 }
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"startSec\":21"))
        assertFalse(requireNotNull(open).get().isFinishing)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting: $what; requests ${fake.requests.takeLast(20)}, plays ${fake.plays}" }
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }
}
