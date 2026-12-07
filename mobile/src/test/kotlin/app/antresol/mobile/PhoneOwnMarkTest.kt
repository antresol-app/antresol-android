package app.antresol.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.FakeServer.FakeOwnMark
import app.antresol.mobile.player.VideoPlayerActivity
import app.antresol.mobile.player.VideoPlayerScreen
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.shell.MainShell
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.playback.VideoPlayerOptions
import app.antresol.ui.playback.VideoPlayerViewModel
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * «Вернуться к своей отметке» on the phone: «Семья» watching on its own profile moved a member's place, and the member goes back
 * to its own mark. The phone player's resume prompt names the Family's place and offers the mark under it; a series page has the
 * second button too (one `POST /api/progress/{seriesId}/own`, then the own episode from its place); the page of a title off the
 * library puts the addon's history back (`POST x/app/own`) and then runs the way at once (`quick`). Against [FakeServer].
 * Screenshots go to `mobile/build/screenshots/task4-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneOwnMarkTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }
    private val store = ViewModelStore()

    private val movie = FakeServer.MOVIE_ID
    private val series = FakeServer.SERIES_ID
    private val episodes = FakeServer.EPISODE_IDS
    private val min = 60_000L

    @After
    fun tearDown() {
        store.clear()
        fake.shutdown()
    }

    private fun signIn(addons: Boolean = false) {
        fake.addons = addons
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
    }

    /** The phone's player as its activity makes it (no family rows: `familyResume` stays off). */
    private fun player(itemId: Long, mode: ResumeMode, key: String = "player"): VideoPlayerViewModel {
        val client = requireNotNull(app.session.client)
        return ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = VideoPlayerViewModel(
                    context = app,
                    client = client,
                    appScope = app.appScope,
                    itemId = itemId,
                    resume = mode,
                    options = VideoPlayerOptions(limitToDisplay = false),
                    pendingWrites = app.pendingWrites,
                    waysSource = app.ways,
                ) as T
            },
        )[key, VideoPlayerViewModel::class.java]
    }

    private fun shell() {
        val state = app.session.state.value as AuthState.SignedIn
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(app.session, state) } } }
        waitFor(hasText("Continue Watching"))
    }

    // region The resume prompt

    @Test
    @Config(qualifiers = "en-w780dp-h360dp-land-xxhdpi")
    fun withAnOwnMarkThePromptHasTwoButtons() {
        // The Family watched on to 12:00; the member's own place was 0:43.
        fake.progress[movie] = 12 * min to 104 * min
        fake.ownMarks[movie] = FakeOwnMark(movie, positionMs = 43_000)
        signIn()
        val player = player(movie, ResumeMode.Ask)
        waitUntil { player.phase is PlayerPhase.AskResume || player.phase is PlayerPhase.Failed }
        assertNotNull((player.phase as PlayerPhase.AskResume).own)
        compose.setContent { AntresolTheme { VideoPlayerScreen(player, inPictureInPicture = false, canPictureInPicture = false, onPictureInPicture = {}, onExit = {}) } }
        waitFor(hasText("Resume from 12:00 · Family"))
        waitFor(hasText("Back to my mark 0:43"))
        settle()
        shot("task4-android-resume-prompt")
        compose.onNode(hasTestTag("player-own-mark"), useUnmergedTree = true).performClick()
        waitUntil { fake.plays.isNotEmpty() }
        assertEquals(listOf(movie), fake.restoredOwn)
        assertEquals(1000L + movie, fake.plays.single().substringBefore(' ').toLong())
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":43"))
    }

    @Test
    @Config(qualifiers = "en-w780dp-h360dp-land-xxhdpi")
    fun withoutAnOwnMarkThePromptHasOneButton() {
        fake.progress[movie] = 12 * min to 104 * min
        signIn()
        val player = player(movie, ResumeMode.Ask)
        waitUntil { player.phase is PlayerPhase.AskResume || player.phase is PlayerPhase.Failed }
        assertNull((player.phase as PlayerPhase.AskResume).own)
        compose.setContent { AntresolTheme { VideoPlayerScreen(player, inPictureInPicture = false, canPictureInPicture = false, onPictureInPicture = {}, onExit = {}) } }
        waitFor(hasText("Resume from 12:00"))
        assertTrue(compose.onAllNodes(hasTestTag("player-own-mark"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("· Family", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    /**
     * Review Focus 5: the Family finished the movie, the member chooses its own mark in the prompt: it plays from 0:43, and the
     * movie is not «watched» for the member afterwards.
     */
    @Test
    fun restoreThenPlaysFromOwn() {
        fake.progress[movie] = 104 * min to 104 * min
        fake.finishedItems += movie
        fake.ownMarks[movie] = FakeOwnMark(movie, positionMs = 43_000)
        signIn()
        val player = player(movie, ResumeMode.Resume)
        waitUntil { player.phase is PlayerPhase.AskResume || player.phase is PlayerPhase.Failed }
        player.chooseOwnMark()
        waitUntil { fake.plays.isNotEmpty() }
        assertEquals(listOf(movie), fake.restoredOwn)
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":43"))
        val after = runBlocking { requireNotNull(app.session.client).progress(movie) }
        assertFalse("not watched after going back", after.finished)
        assertEquals(43_000L, after.positionMs)
    }

    @Test
    fun aPageThatOfferedTheMarkIsNotAskedAgain() {
        fake.progress[movie] = 12 * min to 104 * min
        fake.ownMarks[movie] = FakeOwnMark(movie, positionMs = 43_000)
        signIn()
        val client = requireNotNull(app.session.client)
        val player = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = VideoPlayerViewModel(
                    app, client, app.appScope, movie, ResumeMode.Resume, VideoPlayerOptions(limitToDisplay = false), app.pendingWrites,
                    asksOwnMark = false,
                ) as T
            },
        )["quiet", VideoPlayerViewModel::class.java]
        waitUntil { fake.plays.isNotEmpty() }
        assertTrue(player.phase !is PlayerPhase.AskResume)
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":720"))
    }

    // endregion

    // region Pages

    /**
     * The Family watched E3–E5 on its own profile, which moved the member's series on; the member's own mark is E2 at 0:43. The
     * series page has the second button: one `POST` of the series, then E2 plays from 0:43 with nothing asked.
     */
    @Test
    fun seriesRestoreRewindsToOwnEpisode() {
        fake.ownMarks[series] = FakeOwnMark(episodes[1], positionMs = 43_000, season = 1, episode = 2)
        signIn()
        shell()
        list().performScrollToNode(hasText("New Series"))
        compose.onAllNodes(hasText("The Test Show"), useUnmergedTree = true).onFirst().performClick()
        waitFor(hasTestTag("detail-play"))
        waitFor(hasText("Back to my mark S1 E2 0:43"))
        settle()
        shot("task4-android-series-page")
        // The main button plays without offering the mark again (the page shows it).
        compose.onNode(hasTestTag("detail-play")).performClick()
        waitUntil { shadowOf(compose.activity).peekNextStartedActivity() != null }
        assertFalse(shadowOf(compose.activity).nextStartedActivity.getBooleanExtra("asksOwnMark", true))

        compose.onNode(hasTestTag("detail-own-mark"), useUnmergedTree = true).performClick()
        waitUntil { shadowOf(compose.activity).peekNextStartedActivity() != null }
        val started = shadowOf(compose.activity).nextStartedActivity
        assertEquals(VideoPlayerActivity::class.java.name, started?.component?.className)
        assertEquals(episodes[1], started?.getLongExtra("itemId", -1))
        assertEquals("Chosen", started?.getStringExtra("resume"))
        assertEquals(listOf(series), fake.restoredOwn)
        assertEquals(listOf("POST /api/progress/$series/own"), fake.requests.filter { it.startsWith("POST /api/progress/") })
        // The player that intent starts: E2 from 0:43, nothing asked.
        val player = player(episodes[1], ResumeMode.Chosen, "after")
        waitUntil { fake.plays.isNotEmpty() }
        assertTrue(player.phase !is PlayerPhase.AskResume)
        assertEquals(1000L + episodes[1], fake.plays.single().substringBefore(' ').toLong())
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"startSec\":43"))
    }

    /** A title off the library: the addon's mark (`x/app/own`) is the second button; it puts the history back, then runs quick. */
    @Test
    fun onlineRestoresThenRunsQuick() {
        fake.addonOwnJson = """{"own":{"season":0,"episode":0,"positionMs":43000},"current":{"season":0,"episode":0,"positionMs":720000},"viaFamily":"Family"}"""
        signIn(addons = true)
        shell()
        compose.onNode(hasTestTag("tab-Search")).performClick()
        waitFor(hasTestTag("search-field"))
        compose.onNode(hasTestTag("search-field")).performTextInput("far")
        waitFor(titled("Far Away Film"))
        settle()
        compose.onAllNodes(titled("Far Away Film"), useUnmergedTree = true).onFirst().performClick()
        waitFor(hasTestTag("way-primary"))
        waitFor(hasText("Back to my mark 0:43"))
        waitFor(hasText("Resume from 12:00 · Family"))
        settle()
        shot("task4-android-online-page")
        compose.onNode(hasTestTag("detail-own-mark"), useUnmergedTree = true).performClick()
        waitUntil { fake.addonCalls.any { it.startsWith("POST app/run") } }
        val calls = fake.addonCalls.filter { it.startsWith("POST app/own") || it.startsWith("POST app/run") }
        assertTrue(calls.toString(), calls.first().startsWith("POST app/own"))
        assertTrue(calls.first(), calls.first().contains("\"tmdbId\":${FakeServer.OUTSIDE_TMDB}"))
        assertTrue(calls[1], calls[1].contains("\"quick\":true"))
    }

    /** The addon refuses to put the mark back (409, its own words): the page says them and nothing runs. */
    @Test
    fun aRefusedRestoreShowsTheServersWords() {
        fake.addonOwnJson = """{"own":{"season":0,"episode":0,"positionMs":43000},"current":{"season":0,"episode":0,"positionMs":720000},"viaFamily":"Family"}"""
        signIn(addons = true)
        shell()
        compose.onNode(hasTestTag("tab-Search")).performClick()
        waitFor(hasTestTag("search-field"))
        compose.onNode(hasTestTag("search-field")).performTextInput("far")
        waitFor(titled("Far Away Film"))
        settle()
        compose.onAllNodes(titled("Far Away Film"), useUnmergedTree = true).onFirst().performClick()
        waitFor(hasText("Back to my mark 0:43"))
        settle()
        // Meanwhile the mark is gone on the addon's side: it answers 409 «No own place here».
        fake.addonOwnJson = """{"own":null,"current":{"season":0,"episode":0,"positionMs":720000},"viaFamily":"Family"}"""
        compose.onNode(hasTestTag("detail-own-mark"), useUnmergedTree = true).performClick()
        waitFor(hasText("No own place here"))
        assertTrue(fake.addonCalls.none { it.startsWith("POST app/run") && it.contains("\"quick\":true") })
    }

    // endregion

    // region Driving the UI

    private fun titled(title: String) = hasText(title) or hasContentDescription(title)

    private fun list() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                condition()
            }
        } catch (e: Throwable) {
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}; addon ${fake.addonCalls.takeLast(6)}", e)
        }
    }

    private fun settle() {
        repeat(25) {
            Thread.sleep(40)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 15_000) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            shot("task4-android-failure")
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}; addon ${fake.addonCalls.takeLast(6)}", e)
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // endregion
}
