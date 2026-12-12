package app.antresol.tv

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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.library.GuideView
import app.antresol.core.model.Kind
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.ui.shell.MainShell
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
 * «Вид» on the TV's series page against [FakeServer] answering an anime's guide with its own seasons, with D-pad key events:
 * the remote reaches the control from the buttons, OK regroups the seasons, and the choice is kept for the title.
 * Screenshots go to `tv/build/screenshots/anime-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvAnimeSeasonsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }

    private fun start() {
        fake.animeSeasons = true
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        compose.setContent {
            val state by session.state.collectAsState()
            (state as? AuthState.SignedIn)?.let { AntresolTvTheme { MainShell(session, it) } }
        }
        waitFor(hasText("The Test Show") and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Text))
        waitFor(isFocused())
    }

    @After
    fun tearDown() {
        fake.shutdown()
    }

    /** The hero's Details: the series page. */
    private fun openSeries() {
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // hero Play → Details
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("page/detail"))
    }

    private fun focusedOn(text: String): SemanticsMatcher = isFocused() and (hasText(text) or hasAnyDescendant(hasText(text)))

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theRemoteReachesViewFromTheButtonsAndOkRegroupsTheSeasonsAndKeepsTheChoice() {
        start()
        openSeries()
        waitFor(hasText("As released"))
        // Down from the buttons: the control (on the view the page is in), above the season pills
        repeat(6) { if (!exists(focusedOn("As released"))) key(KeyEvent.KEYCODE_DPAD_DOWN) }
        waitFor(focusedOn("As released"))
        settle()
        shot("anime-tv-released")
        // the anime's seasons, and the library's second season outside them, under TMDB's
        waitFor(hasText("Season 2 on TMDB"))
        assertTrue(exists(hasText("Season 2")))

        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor(focusedOn("As on TMDB"))
        // not chosen by passing over it
        assertTrue(exists(hasText("Season 2 on TMDB")))
        assertEquals(GuideView.Released, app.episodeViews.get(Kind.SERIES, FakeServer.SERIES_TMDB))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { !exists(hasText("Season 2 on TMDB")) }
        waitFor(focusedOn("As on TMDB"))
        // TMDB's seasons: the library's two, and the choice is the title's from now on
        assertTrue(exists(hasText("Season 2")))
        assertEquals(GuideView.Tmdb, app.episodeViews.get(Kind.SERIES, FakeServer.SERIES_TMDB))
        settle()
        shot("anime-tv-tmdb")
    }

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

    private fun key(code: Int) {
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
            shot("anime-tv-failure")
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}", e)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 10_000) = waitUntil(timeoutMs) { exists(matcher) }

    private fun shot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // endregion
}
