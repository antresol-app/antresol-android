package app.antresol.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.library.GuideView
import app.antresol.core.model.Kind
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.shell.MainShell
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
 * «Вид» on the phone's series page against [FakeServer] answering an anime's guide with its own seasons: the control above the
 * season pills, the anime's seasons with each episode numbered inside its season and TMDB's number beside it, the switch to
 * TMDB's seasons keeping the place, and the choice kept per title. Screenshots go to `mobile/build/screenshots/anime-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneAnimeSeasonsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }

    private fun start(anime: Boolean = true) {
        fake.animeSeasons = anime
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        val state = session.state.value as AuthState.SignedIn
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(session, state) } } }
        waitFor(hasText("Continue Watching"))
    }

    @After
    fun tearDown() = fake.shutdown()

    private fun openSeries() {
        list().performScrollToNode(hasText("New Series"))
        compose.onAllNodes(hasText("The Test Show"), useUnmergedTree = true).onFirst().performClick()
        waitFor(hasTestTag("detail-play"))
    }

    /** Scrolls the page to [text] (a row or a pill), which then exists on screen. */
    private fun scrollTo(text: String) {
        try {
            list().performScrollToNode(hasText(text))
        } catch (e: AssertionError) {
            shot("anime-phone-failure")
            throw e
        }
        waitFor(hasText(text))
    }

    private fun tap(text: String) {
        scrollTo(text)
        // a pill may lie past the edge of the scrolling row
        compose.onAllNodes(hasText(text)).onLast().performScrollTo()
        // the list runs on under the floating bar: a control at its edge would give the tap to the bar
        val bar = compose.onNode(hasTestTag("tab-Search")).fetchSemanticsNode().boundsInRoot.top
        val bottom = compose.onAllNodes(hasText(text)).onLast().fetchSemanticsNode().boundsInRoot.bottom
        if (bottom > bar) {
            list().performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, bottom - bar + 24f) }
            settle()
        }
        compose.onAllNodes(hasText(text)).onLast().performClick()
        settle()
    }

    private fun assertShown(text: String) = assertTrue("«$text» is not shown", compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

    private fun assertGone(text: String) = assertTrue("«$text» is shown", compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())

    @Test
    fun theAnimeOpensInItsOwnSeasonsWithTmdbsNumbersBesideTheEpisodesOfTheLaterOnes() {
        start()
        openSeries()
        waitFor(hasTestTag("episode-view"))
        scrollTo("As released")
        assertShown("As on TMDB")
        // the anime's two seasons, and the library's second season outside them, under TMDB's
        scrollTo("Season 1")
        assertShown("Season 2")
        assertShown("Season 2 on TMDB")
        // opened on the first season with something to watch: its episodes are TMDB's first two, so nothing is added
        scrollTo("S1 · E1")
        shot("anime-phone-released-1")

        tap("Season 2")
        // «E1 · 3»: the first of the season, TMDB's third (the last two are not downloaded, the rows read alike)
        scrollTo("S2 · E1 · 3")
        scrollTo("S2 · E2 · 4")
        scrollTo("S2 · E3 · 5")
        scrollTo("S2 · E4 · 6")
        // (the page's own «Up next» is TMDB's S1 · E2, and stays so)
        assertGone("S1 · E1")
        shot("anime-phone-released-2")

        // what the anime's seasons lack follows under its TMDB season, numbered as TMDB does
        tap("Season 2 on TMDB")
        scrollTo("S2 · E1")
        assertGone("S2 · E1 · 3")
    }

    @Test
    fun tmdbsViewKeepsThePlaceAndIsRememberedForTheTitle() {
        start()
        openSeries()
        waitFor(hasTestTag("episode-view"))
        tap("Season 2")
        scrollTo("S2 · E1 · 3")

        tap("As on TMDB")
        // TMDB's seasons (1 and 2): the place stays on the same episode, TMDB's first season, numbered as TMDB does
        scrollTo("S1 · E3")
        scrollTo("S1 · E6")
        assertGone("S2 · E1 · 3")
        assertGone("Season 2 on TMDB")
        shot("anime-phone-tmdb")
        assertEquals(GuideView.Tmdb, app.episodeViews.get(Kind.SERIES, FakeServer.SERIES_TMDB))
        tap("Season 2")
        scrollTo("S2 · E1")
        assertGone("S2 · E1 · 3")

        tap("As released")
        scrollTo("Season 2 on TMDB")
        assertEquals(GuideView.Released, app.episodeViews.get(Kind.SERIES, FakeServer.SERIES_TMDB))
    }

    @Test
    fun aSeriesWithoutTheMapHasNoControlAndIsAsBefore() {
        start(anime = false)
        openSeries()
        waitFor(hasTestTag("detail-play"))
        scrollTo("Season 2")
        scrollTo("S1 · E1")
        assertGone("As released")
        assertTrue(compose.onAllNodes(hasTestTag("episode-view"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    // region helpers

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                condition()
            }
        } catch (e: Throwable) {
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}", e)
        }
    }

    private fun list() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()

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
            shot("anime-phone-failure")
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}", e)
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
