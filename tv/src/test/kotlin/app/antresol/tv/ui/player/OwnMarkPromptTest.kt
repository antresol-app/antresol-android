package app.antresol.tv.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.FakeServer.FakeOwnMark
import app.antresol.tv.AntresolTvApp
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.settings.TvPreferences
import app.antresol.tv.ui.shell.MainShell
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A Family member's own mark on the TV: the Family's watching on its own profile moved the member's place, and the member can go
 * back to where it was. The start prompt offers both («Continue from 12:00 · Family», «My Mark · 0:43»); a series page has
 * «Back to My Mark S1 E2 0:43», which is one `POST /api/progress/{seriesId}/own` and then E2 from 0:43. Against [FakeServer]
 * (what the player asked for is read from [FakeServer.plays]). Screenshots go to `tv/build/screenshots/own-mark-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OwnMarkPromptTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }
    private val store = ViewModelStore()

    private val movie = FakeServer.MOVIE_ID
    private val series = FakeServer.SERIES_ID
    private val episodes = FakeServer.EPISODE_IDS
    private val min = 60_000L

    private fun signIn() {
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
    }

    private fun player(itemId: Long, mode: ResumeMode, asksOwnMark: Boolean = true): PlayerViewModel {
        signIn()
        val client = app.session.requireClient()
        return ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    PlayerViewModel(app, client, app.appScope, itemId, mode, TvPreferences(), app.pendingWrites, asksOwnMark = asksOwnMark) as T
            },
        )["player", PlayerViewModel::class.java]
    }

    @After
    fun tearDown() {
        store.clear()
        fake.shutdown()
    }

    // region The start prompt

    @Test
    fun thePromptOffersTheFamilysPlaceAndTheOwnMark() {
        // The Family watched on to 12:00; the member's own place was 0:43.
        fake.progress[movie] = 12 * min to 104 * min
        fake.ownMarks[movie] = FakeOwnMark(movie, positionMs = 43_000)
        val player = player(movie, ResumeMode.Resume)
        waitUntil { player.phase is PlayerPhase.AskResume || player.phase is PlayerPhase.Failed }
        val prompt = player.phase as PlayerPhase.AskResume
        assertNotNull(prompt.own)
        compose.setContent { AntresolTvTheme { PlayerScreen(player, onExit = {}) } }
        waitFor(hasText("Continue from 12:00 · Family"))
        waitFor(hasText("My Mark · 0:43"))
        waitFor(isFocused() and hasTestTag("resume-own"))
        settle()
        shot("own-mark-prompt")
        // Down to the own mark, OK: one restore of the movie, then it plays from 0:43.
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFor(isFocused() and hasTestTag("resume-own-mark"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.plays.isNotEmpty() }
        assertEquals(listOf(movie), fake.restoredOwn)
        assertEquals(1, fake.requests.count { it.startsWith("POST /api/progress/") })
        assertEquals(1000L + movie, fake.plays.single().substringBefore(' ').toLong())
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":43"))
    }

    @Test
    fun theFamilysPlaceStillPlaysFromItsPosition() {
        fake.progress[movie] = 12 * min to 104 * min
        fake.ownMarks[movie] = FakeOwnMark(movie, positionMs = 43_000)
        val player = player(movie, ResumeMode.Resume)
        compose.setContent { AntresolTvTheme { PlayerScreen(player, onExit = {}) } }
        waitFor(isFocused() and hasTestTag("resume-own"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.plays.isNotEmpty() }
        assertTrue("nothing goes back", fake.restoredOwn.isEmpty())
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":720"))
    }

    @Test
    fun aPageThatOfferedTheMarkIsNotAskedAgain() {
        fake.progress[movie] = 12 * min to 104 * min
        fake.ownMarks[movie] = FakeOwnMark(movie, positionMs = 43_000)
        val player = player(movie, ResumeMode.Resume, asksOwnMark = false)
        waitUntil { fake.plays.isNotEmpty() }
        assertTrue(player.phase !is PlayerPhase.AskResume)
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":720"))
    }

    // endregion

    // region A series page

    /**
     * The Family watched E3–E5 on its own profile, which moved the member's series on; the member's own mark is E2 at 0:43. The
     * page names it, and its button is one `POST` of the series, then E2 from 0:43 with nothing asked.
     */
    @Test
    fun theSeriesPageGoesBackToTheOwnMark() {
        fake.ownMarks[series] = FakeOwnMark(episodes[1], positionMs = 43_000, season = 1, episode = 2)
        signIn()
        compose.setContent {
            val state by app.session.state.collectAsState()
            (state as? AuthState.SignedIn)?.let { AntresolTvTheme { MainShell(app.session, it) } }
        }
        waitFor(hasText("The Test Show") and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Text))
        waitFor(isFocused())
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // hero Play → Details
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("page/detail"))
        waitFor(hasText("Back to My Mark S1 E2 0:43"))
        waitFor(hasText("Resume S1 E2 · Family"))
        settle()
        shot("own-mark-series-page")
        repeat(4) {
            if (compose.onAllNodes(isFocused() and hasTestTag("action-own-mark"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) return@repeat
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        waitFor(isFocused() and hasTestTag("action-own-mark"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.plays.isNotEmpty() }
        assertEquals(listOf(series), fake.restoredOwn)
        assertEquals(listOf("POST /api/progress/$series/own"), fake.requests.filter { it.startsWith("POST /api/progress/") })
        assertEquals(1000L + episodes[1], fake.plays.single().substringBefore(' ').toLong())
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":43"))
        // Nothing asked on the way (the start prompt's first row is «resume-own»).
        assertTrue(compose.onAllNodes(hasTestTag("resume-own"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    // endregion

    // region Helpers

    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private fun settle() {
        repeat(20) {
            Thread.sleep(50)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(50)
        }
        compose.waitForIdle()
    }

    private fun key(code: Int, times: Int = 1) = repeat(times) {
        press(code)
        compose.waitForIdle()
        Thread.sleep(150)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.waitForIdle()
    }

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                Thread.sleep(10)
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(16)
                condition()
            }
        } catch (e: Throwable) {
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(14)}", e)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 10_000) {
        try {
            compose.waitUntil(timeoutMs) {
                Thread.sleep(10)
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(16)
                compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            shot("own-mark-failure")
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(14)}", e)
        }
    }

    private fun shot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // endregion
}
