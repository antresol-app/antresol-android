package app.antresol.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.FakeServer.FakeFamilyMember
import app.antresol.fixtures.FakeServer.FakeOwnMark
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
 * Titles watched outside the library on the TV (Family & TV) against [FakeServer] with one addon ("alpha"), with D-pad key
 * events: Home's Continue Watching lists the addon's own place and a Family member's, Select plays the addon's way at once (a
 * member's place is taken first), and the page of a title off the library lists the others' places and continues from one.
 * Screenshots go to `tv/build/screenshots/online-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvOnlineHomeUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }

    private val episodes = FakeServer.EPISODE_IDS

    private fun start(addons: Boolean = true) {
        fake.addons = addons
        fake.wayRemembered = true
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

    private val runs get() = fake.addonCalls.filter { it.startsWith("POST app/run") }

    /** Down from the hero into Continue Watching: the addon's own place comes first, then the member's. */
    private fun toContinue() {
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Film") or hasContentDescription("Far Away Film")))
    }

    @Test
    fun homeAsksForTheAddonsAndTheFamilyAndListsTheOnlineCards() {
        fake.onlineHome = true
        start()
        assertTrue(fake.requests.toString(), fake.requests.contains("GET /api/home?addons=1&family=1"))
        toContinue()
        settle()
        shot("online-tv-continue")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Show") or hasContentDescription("Far Away Show")))
    }

    @Test
    fun selectOnTheAddonsOwnPlaceRunsItsWayAtOnceForTheTitle() {
        fake.onlineHome = true
        start()
        toContinue()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { runs.isNotEmpty() }
        val run = runs.single()
        assertTrue(run, run.contains("\"quick\":true") && run.contains("\"kind\":\"movie\"") && run.contains("\"tmdbId\":${FakeServer.OUTSIDE_TMDB}"))
        // The title, not an episode; nothing was taken from anybody.
        assertTrue(run, !run.contains("\"season\""))
        assertTrue(fake.adoptedTitles.isEmpty())
        // The stream plays in the player: the nav is gone.
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
    }

    @Test
    fun selectOnAMembersPlaceTakesItBeforeTheWayPlaysOn() {
        fake.onlineHome = true
        fake.titleFamily["series/${FakeServer.OUTSIDE_SERIES_TMDB}"] = listOf(
            FakeFamilyMember(2, "Anna", 0, positionMs = 43_000, season = 1, episode = 2, addonId = "alpha"),
        )
        start()
        toContinue()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Show") or hasContentDescription("Far Away Show")))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { runs.isNotEmpty() }
        assertEquals(listOf("series ${FakeServer.OUTSIDE_SERIES_TMDB} 2 alpha"), fake.adoptedTitles.toList())
        val run = runs.single()
        assertTrue(run, run.contains("\"quick\":true") && run.contains("\"tmdbId\":${FakeServer.OUTSIDE_SERIES_TMDB}") && !run.contains("\"season\""))
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
    }

    /** A place that cannot be taken: the addon's words show and nothing plays, and the title's page (to pick another source) opens. */
    @Test
    fun anAddonsRefusalOpensTheTitlesPageAndSaysWhy() {
        fake.onlineHome = true
        fake.titleAdoptRefusal = "Nothing to continue from here"
        fake.titleFamily["series/${FakeServer.OUTSIDE_SERIES_TMDB}"] = listOf(
            FakeFamilyMember(2, "Anna", 0, positionMs = 43_000, season = 1, episode = 2, addonId = "alpha"),
        )
        start()
        toContinue()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Nothing to continue from here"))
        settle()
        shot("online-tv-refusal")
        waitFor(hasTestTag("way-primary"))
        assertTrue(fake.requests.toString(), fake.requests.any { it.startsWith("GET /api/title/series/${FakeServer.OUTSIDE_SERIES_TMDB}") })
        assertTrue(runs.isEmpty())
        assertTrue(fake.adoptedTitles.isEmpty())
    }

    /** A run the addon answers with an error (owner decision 07.12): its words show, and the title's page opens. */
    @Test
    fun aRunThatFailsOpensTheTitlesPageAndSaysWhy() {
        fake.onlineHome = true
        fake.runFailure = 409 to "The addon has no source for this title"
        start()
        toContinue()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("The addon has no source for this title"))
        waitFor(hasTestTag("way-primary"))
        assertEquals(1, runs.size)
        assertTrue(fake.requests.toString(), fake.requests.any { it.startsWith("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}") })
    }

    /** The addon answering that a choice is needed is no failure: the page opens, as before, with no words. */
    @Test
    fun anAddonThatNeedsAChoiceOpensTheTitlesPage() {
        fake.onlineHome = true
        start()
        fake.wayRemembered = false
        toContinue()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { runs.isNotEmpty() }
        waitFor(hasTestTag("way-primary"))
        assertTrue(runs.single(), runs.single().contains("\"quick\":true"))
    }

    /** An error the whole app answers (the session is gone) opens no page: it says why and stays on Home. */
    @Test
    fun aRunThatMeetsASessionGoneOpensNoPage() {
        fake.onlineHome = true
        fake.runFailure = 401 to "Sign in required"
        start()
        toContinue()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Sign in required"))
        waitUntil { runs.isNotEmpty() }
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("way-primary"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(fake.requests.toString(), fake.requests.none { it.startsWith("GET /api/title/") })
    }

    private fun searchFor(query: String) {
        key(KeyEvent.KEYCODE_DPAD_UP) // the nav, on Home
        key(KeyEvent.KEYCODE_DPAD_LEFT) // the search pill
        runFor(900)
        key(KeyEvent.KEYCODE_DPAD_DOWN) // into the page: the field
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput(query)
    }

    /** Search for "far" and open the film that is not in the library: its page. */
    private fun openTitleOffTheLibrary() {
        searchFor("far")
        waitFor(hasText("Movies & Shows"))
        settle()
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) } // the field → the scope pills → the library row → the addon's row
        waitFor(hasText("Find and watch"))
        settle()
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Movie 1 (in the library) → Far Away Film (not)
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Film") or hasContentDescription("Far Away Film")))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("way-primary"))
    }

    private fun toTheLine() {
        waitFor(hasTestTag("family-line"))
        repeat(4) {
            if (compose.onAllNodes(isFocused() and hasTestTag("family-line"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) return
            key(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        waitFor(isFocused() and hasTestTag("family-line"))
    }

    @Test
    fun theFamilysPlaceInATitleOffTheLibraryIsTakenAndPlayedOnFromItsPage() {
        fake.titleFamily["movie/${FakeServer.OUTSIDE_TMDB}"] = listOf(
            FakeFamilyMember(2, "Anna", 0, positionMs = 34 * 60_000, addonId = "alpha"),
        )
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("Anna", substring = true))
        settle()
        shot("online-tv-title")
        assertTrue(fake.requests.contains("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}/family"))
        toTheLine()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Play from 34:00"))
        assertFocusedText("Anna")
        shot("online-tv-title-panel")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { runs.isNotEmpty() }
        assertEquals(listOf("movie ${FakeServer.OUTSIDE_TMDB} 2 alpha"), fake.adoptedTitles.toList())
        val run = runs.single()
        assertTrue(run, run.contains("\"quick\":true") && run.contains("\"tmdbId\":${FakeServer.OUTSIDE_TMDB}"))
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
    }

    @Test
    fun aTitleNobodyElseHasStartedShowsNoLine() {
        start()
        openTitleOffTheLibrary()
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("family-line"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    /**
     * The player asks for a member's own mark unless the page already shows it: a series page without a mark of its own, whose
     * next episode has one, still lets the player offer it.
     */
    @Test
    fun aPagePlayAsksForTheOwnMarkOfTheEpisodeItPlaysWhenThePageDoesNotShowIt() {
        fake.progress[episodes[1]] = 12 * 60_000L to 45 * 60_000L
        fake.ownMarks[episodes[1]] = FakeOwnMark(episodes[1], positionMs = 43_000, season = 1, episode = 2)
        start(addons = false)
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // hero Play → Details
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("page/detail"))
        settle() // the page's Play has focus
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("resume-own-mark"))
        assertTrue("nothing plays before the viewer chose", fake.plays.isEmpty())
    }

    // region Driving the UI

    private fun runFor(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(8)
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeBy(16)
            left -= 16
        }
        ShadowLooper.idleMainLooper()
    }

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

    private fun assertFocusedText(text: String) {
        waitFor(isFocused() and (hasText(text) or hasAnyDescendant(hasText(text))))
    }

    // The rule's own loop: it moves the test clock a frame at a time, and Compose navigates and starts what comes next
    // only on those frames (a bare looper loop stalls once the server's answer lands after the last key press settled).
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
            shot("online-tv-failure")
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
