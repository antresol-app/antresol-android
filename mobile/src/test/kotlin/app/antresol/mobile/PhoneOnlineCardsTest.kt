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
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Card
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.FakeServer.FakeFamilyMember
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.components.posterKey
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
 * Titles watched outside the library on the phone (Family & TV, plan D task 6) against [FakeServer] with one addon ("alpha"):
 * Home asks for the addons' and the Family's cards, a tap on one in Continue Watching runs the addon's way at once (`quick`,
 * a member's place taken first), an addon that needs a choice opens the title's page, and that page lists where the others
 * stopped («Anna: 34:00 — continue from here») and continues from there. Screenshots go to `mobile/build/screenshots/task6-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneOnlineCardsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }

    private val runs get() = fake.addonCalls.filter { it.startsWith("POST app/run") }

    @After
    fun tearDown() {
        fake.shutdown()
    }

    private fun start(remembered: Boolean = true) {
        fake.addons = true
        fake.wayRemembered = remembered
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        val state = app.session.state.value as AuthState.SignedIn
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(app.session, state) } } }
        waitFor(hasText("Continue Watching"))
    }

    private fun card(title: String) = compose.onAllNodes(titled(title), useUnmergedTree = true).onFirst()

    /** One title from two addons is two tiles of one shelf: each has its own poster key (the zoom's shared bounds). */
    @Test
    fun twoCardsOfOneTitleHaveTheirOwnPosterKeys() {
        val alpha = Card(id = 0, kind = "series", title = "S", tmdbId = 9002, addonId = "alpha", key = "addon:alpha:series-9002")
        val beta = alpha.copy(addonId = "beta", key = "addon:beta:series-9002")
        assertTrue(posterKey("continue", alpha) != posterKey("continue", beta))
        assertEquals(posterKey("continue", alpha), posterKey("continue", alpha.copy()))
        // the library's cards keep one key per item
        val item = Card(id = 7, kind = "movie", title = "Film", tmdbId = 603)
        assertTrue(posterKey("continue", item) != posterKey("continue", item.copy(id = 8)))
    }

    @Test
    fun homeAsksForTheAddonsAndTheFamilyAndShowsTheOnlineCards() {
        fake.onlineHome = true
        start()
        assertTrue(fake.requests.toString(), fake.requests.contains("GET /api/home?addons=1&family=1"))
        waitFor(titled("Far Away Film"))
        waitFor(titled("Far Away Show"))
        waitFor(hasText("Anna · 0:43"))
        // Continue Watching at the top of the screen, under the hero.
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
            .performScrollToIndex(1)
        settle()
        shot("task6-android-home")
    }

    @Test
    fun aTapOnTheAddonsOwnPlaceRunsItsWayAtOnceForTheTitle() {
        fake.onlineHome = true
        start()
        waitFor(titled("Far Away Film"))
        card("Far Away Film").performClick()
        waitUntil { runs.isNotEmpty() }
        val run = runs.single()
        assertTrue(run, run.contains("\"quick\":true") && run.contains("\"kind\":\"movie\"") && run.contains("\"tmdbId\":${FakeServer.OUTSIDE_TMDB}"))
        // The title, not an episode; nothing was taken from anybody.
        assertTrue(run, !run.contains("\"season\""))
        assertTrue(fake.adoptedTitles.isEmpty())
        // The stream goes to the player.
        waitUntil { shadowOf(compose.activity).peekNextStartedActivity() != null }
    }

    @Test
    fun aTapOnAMembersPlaceTakesItBeforeTheWayPlaysOn() {
        fake.onlineHome = true
        fake.titleFamily["series/${FakeServer.OUTSIDE_SERIES_TMDB}"] = listOf(
            FakeFamilyMember(2, "Anna", 0, positionMs = 43_000, season = 1, episode = 2, addonId = "alpha"),
        )
        start()
        waitFor(titled("Far Away Show"))
        card("Far Away Show").performClick()
        waitUntil { runs.isNotEmpty() }
        assertEquals(listOf("series ${FakeServer.OUTSIDE_SERIES_TMDB} 2 alpha"), fake.adoptedTitles.toList())
        val adopt = fake.requests.indexOfFirst { it.startsWith("POST /api/title/series/${FakeServer.OUTSIDE_SERIES_TMDB}/adopt") }
        assertTrue(fake.requests.toString(), adopt >= 0)
        val run = runs.single()
        assertTrue(run, run.contains("\"quick\":true") && run.contains("\"tmdbId\":${FakeServer.OUTSIDE_SERIES_TMDB}") && !run.contains("\"season\""))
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
        waitFor(titled("Far Away Show"))
        card("Far Away Show").performClick()
        waitFor(hasText("Nothing to continue from here"))
        waitFor(hasTestTag("way-primary"))
        // The words stay over the page (Home is gone by now).
        assertTrue(compose.onAllNodes(hasText("Nothing to continue from here"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(fake.requests.toString(), fake.requests.any { it.startsWith("GET /api/title/series/${FakeServer.OUTSIDE_SERIES_TMDB}") })
        assertTrue(runs.isEmpty())
        assertTrue(fake.adoptedTitles.isEmpty())
        settle()
        shot("online-fail-android-title")
    }

    /** A run the addon answers with an error (owner decision 07.12): its words show, and the title's page opens. */
    @Test
    fun aRunThatFailsOpensTheTitlesPageAndSaysWhy() {
        fake.onlineHome = true
        fake.runFailure = 409 to "The addon has no source for this title"
        start()
        waitFor(titled("Far Away Film"))
        card("Far Away Film").performClick()
        waitFor(hasText("The addon has no source for this title"))
        waitFor(hasTestTag("way-primary"))
        waitFor(hasTestTag("detail-title") and hasText("Far Away Film"))
        assertTrue(compose.onAllNodes(hasText("The addon has no source for this title"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(1, runs.size)
        assertTrue(fake.requests.toString(), fake.requests.any { it.startsWith("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}") })
    }

    /** An error the whole app answers (the session is gone) opens no page: it says why and stays on Home. */
    @Test
    fun aRunThatMeetsASessionGoneOpensNoPage() {
        fake.onlineHome = true
        fake.runFailure = 401 to "Sign in required"
        start()
        waitFor(titled("Far Away Film"))
        card("Far Away Film").performClick()
        waitFor(hasText("Sign in required"))
        waitUntil { runs.isNotEmpty() }
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("way-primary"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(fake.requests.toString(), fake.requests.none { it.startsWith("GET /api/title/") })
    }

    /** No remembered choice: the quick run answers `pick`, and the title's page (which has the choice) opens. */
    @Test
    fun anAddonThatNeedsAChoiceOpensTheTitlesPage() {
        fake.onlineHome = true
        start(remembered = false)
        waitFor(titled("Far Away Film"))
        card("Far Away Film").performClick()
        waitUntil { runs.isNotEmpty() }
        assertTrue(runs.single(), runs.single().contains("\"quick\":true"))
        waitFor(hasTestTag("way-primary"))
        waitFor(hasTestTag("detail-title") and hasText("Far Away Film"))
    }

    /** A long press opens the title's page (by its TMDB id, not the library's item 0) and runs nothing. */
    @Test
    fun aLongPressOpensTheTitlesPage() {
        fake.onlineHome = true
        start()
        waitFor(titled("Far Away Film"))
        card("Far Away Film").performTouchInput { longClick() }
        waitFor(hasTestTag("way-primary"))
        assertTrue(fake.requests.toString(), fake.requests.any { it.startsWith("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}") })
        assertTrue(fake.requests.none { it.startsWith("GET /api/items/0") })
        assertTrue(runs.isEmpty())
    }

    /** «See all» of Continue Watching lists the online cards too; one opens its title page, never `/api/items/0`. */
    @Test
    fun seeAllOpensAnOnlineCardByItsTitlePage() {
        fake.onlineHome = true
        start()
        waitFor(titled("Far Away Film"))
        compose.onAllNodes(hasText("Continue Watching"), useUnmergedTree = true).onFirst().performClick()
        waitUntil { fake.requests.count { it == "GET /api/home?addons=1&family=1" } >= 2 }
        settle()
        compose.onAllNodes(titled("Far Away Show"), useUnmergedTree = true).onFirst().performClick()
        waitFor(hasTestTag("way-primary"))
        assertTrue(fake.requests.toString(), fake.requests.any { it.startsWith("GET /api/title/series/${FakeServer.OUTSIDE_SERIES_TMDB}") })
        assertTrue(fake.requests.none { it.startsWith("GET /api/items/0") })
        assertTrue(runs.isEmpty())
    }

    // region The page of a title off the library

    /** Search for "far" and open the film that is not in the library: its page. */
    private fun openFarAwayFilm() {
        compose.onNode(hasTestTag("tab-Search")).performClick()
        waitFor(hasTestTag("search-field"))
        compose.onNode(hasTestTag("search-field")).performTextInput("far")
        waitFor(titled("Far Away Film"))
        settle()
        card("Far Away Film").performClick()
        waitFor(hasTestTag("way-primary"))
    }

    @Test
    fun theFamilysPlaceInATitleOffTheLibraryIsTakenAndPlayedOnFromItsPage() {
        fake.titleFamily["movie/${FakeServer.OUTSIDE_TMDB}"] = listOf(
            FakeFamilyMember(2, "Anna", 0, positionMs = 34 * 60_000, addonId = "alpha"),
            // Finished: nothing to continue from.
            FakeFamilyMember(3, "Boris", 0, positionMs = 90 * 60_000, finished = true, addonId = "alpha"),
        )
        start()
        openFarAwayFilm()
        waitFor(hasText("Anna: 34:00 — continue from here"))
        assertTrue(fake.requests.contains("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}/family"))
        assertTrue(compose.onAllNodes(hasText("Boris", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        settle()
        shot("task6-android-title-family")
        compose.onNode(hasTestTag("title-family-2"), useUnmergedTree = true).performClick()
        waitUntil { runs.isNotEmpty() }
        assertEquals(listOf("movie ${FakeServer.OUTSIDE_TMDB} 2 alpha"), fake.adoptedTitles.toList())
        val run = runs.single()
        assertTrue(run, run.contains("\"quick\":true") && run.contains("\"tmdbId\":${FakeServer.OUTSIDE_TMDB}"))
    }

    @Test
    fun aTitleNobodyElseHasStartedShowsNoLine() {
        start()
        openFarAwayFilm()
        settle()
        assertTrue(fake.requests.contains("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}/family"))
        assertTrue(compose.onAllNodes(hasTestTag("title-family"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    // endregion

    // region Driving the UI

    private fun titled(title: String) = hasText(title) or hasContentDescription(title)

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                condition()
            }
        } catch (e: Throwable) {
            shot("task6-android-failure")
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

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 15_000) = waitUntil(timeoutMs) {
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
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
