package app.antresol.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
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
import app.antresol.tv.ui.shell.MainShell
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The addons' ways on the TV against [FakeServer] speaking the `x/app` protocol with one addon
 * ("alpha"), with D-pad key events: the ways of a library series, the choice step by step with a
 * held OK, the search row of the addon and the page of a title off the library. Screenshots go to
 * `tv/build/screenshots/ways-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvWaysUiTest {
    /** A TV is never in touch mode: Android then gives the window's focus back the moment nothing has it. Set before the activity. */
    @get:Rule(order = 0)
    val remote = object : org.junit.rules.ExternalResource() {
        override fun before() = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }

    private fun start(addons: Boolean = true) {
        fake.addons = addons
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

    @Test
    fun aLibrarySeriesChoosesItsWayStepByStepAndPlaysThroughTheInputPlayer() {
        start()
        openSeries()
        waitFor(hasTestTag("ways-more"))
        settle()
        shot("ways-tv-series")
        // The keep way is for what is not in the library.
        assertTrue(compose.onAllNodes(hasTestTag("way-keep-keep"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())

        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Play → the chevron beside it
        assertFocusedDescription("More ways to watch")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        // The menu: the ways, the one Play runs checked, and the choice by hand under a line.
        assertFocusedText("Watch from a source")
        waitFor(hasText("Audio & quality…"))
        shot("ways-tv-list")
        key(KeyEvent.KEYCODE_DPAD_CENTER) // a quick run: no remembered choice, so the choice opens
        waitFor(hasText("Source One"))
        assertFocusedText("Source One")
        shot("ways-tv-step-source")
        assertTrue(fake.addonCalls.any { it.startsWith("POST app/run") && it.contains("\"quick\":true") })
        key(KeyEvent.KEYCODE_DPAD_CENTER) // Source One → Quality
        waitFor(hasText("1080p"))
        shot("ways-tv-step-quality")
        // Back returns to the step before; on again to a final row, which runs the way.
        key(KeyEvent.KEYCODE_BACK)
        waitFor(hasText("Source Two"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("1080p"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
        assertTrue(fake.requests.contains("GET /api/play/input/in-1"))
        val run = fake.addonCalls.last { it.startsWith("POST app/run") }
        // The panel starts on its first row after a step back: 1080p.
        assertTrue(run, run.contains("\"ref\":\"q-1080\"") && run.contains("\"tmdbId\":${FakeServer.SERIES_TMDB}"))
        assertTrue("the nav is hidden by the player", compose.onAllNodes(hasText("Movies") and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().isEmpty())
    }

    /** «Audio & quality…» of the menu: the choice of the checked way from its first step, the addon is not asked to decide. */
    @Test
    fun audioAndQualityOfTheMenuOpensTheChoiceOfTheCheckedWay() {
        fake.wayRemembered = true
        start()
        openSeries()
        waitFor(hasTestTag("ways-more"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFocusedText("Watch from a source")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocusedText("Audio & quality…")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Source One"))
        assertTrue("no quick run: the choice was asked for", fake.addonCalls.none { it.startsWith("POST app/run") })
        assertTrue(fake.addonCalls.count { it.startsWith("POST app/step") } == 1)
    }

    /** Hold OK on a way's Play opens the same menu as the chevron. */
    @Test
    fun heldOkOnPlayOfATitleOffTheLibraryOpensTheMenu() {
        start()
        openTitleOffTheLibrary()
        assertFocusedText("Play")
        hold(KeyEvent.KEYCODE_DPAD_CENTER, repeats = 3)
        waitFor(hasText("Audio & quality…"))
        assertFocusedText("Watch from a source")
        assertTrue("no run: only the menu", fake.addonCalls.none { it.startsWith("POST app/run") })
    }

    @Test
    fun episodesNotInTheLibraryOfferTheirWaysOnOkAndTheLibraryOnesOnHeldOk() {
        start()
        openSeries()
        waitFor(hasTestTag("ways-more"))
        key(KeyEvent.KEYCODE_DPAD_DOWN) // season pills
        key(KeyEvent.KEYCODE_DPAD_DOWN) // episodes
        hold(KeyEvent.KEYCODE_DPAD_CENTER, repeats = 3)
        // Beside the episode's own page: the ways that run for an episode (not the keep way).
        waitFor(hasText("Open Episode Page"))
        assertFocusedText("Open Episode Page")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocusedText("Watch from a source")
        shot("ways-tv-episode")
        assertTrue(compose.onAllNodes(hasText("Keep on the server"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Source One"))
        val step = fake.addonCalls.first { it.startsWith("POST app/step") }
        // The first episode of the first season, run as an episode of the series.
        assertTrue(step, step.contains("\"season\":1") && step.contains("\"episode\":"))
    }

    @Test
    fun withoutAddonsNothingNewShows() {
        start(addons = false)
        openSeries()
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("ways-more"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(fake.requests.none { it.contains("/x/app") })
    }

    /** Opens Search from Home and types [query] into its field. */
    private fun searchFor(query: String) {
        key(KeyEvent.KEYCODE_DPAD_UP) // the nav, on Home
        key(KeyEvent.KEYCODE_DPAD_LEFT) // the search pill
        runFor(900)
        key(KeyEvent.KEYCODE_DPAD_DOWN) // into the page: the field
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput(query)
    }

    private val noResults = hasText("No results", substring = true)

    /** The library finds nothing and the addon is still looking: the page waits (no «no results»), then the addon's row comes in. */
    @Test
    fun anEmptyPageWaitsForAnAddonThatStillSearches() {
        fake.searchLibraryEmpty = true
        fake.addonSearchDelayMs = 3_000
        start()
        searchFor("far")
        waitUntil { fake.requests.any { it.startsWith("GET /api/search") } }
        waitUntil { fake.addonCalls.any { it.startsWith("GET app/search?q=far") } }
        settle() // the library's empty answer is in, the addon's is not
        assertTrue(compose.onAllNodes(noResults, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        shot("search-tv-waiting")
        waitFor(hasText("Find and watch"))
        assertTrue(compose.onAllNodes(noResults, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        shot("search-tv-addon-only")
    }

    /** Nothing in the library and no addons to ask: «no results» at once. */
    @Test
    fun withoutAddonsAnEmptyPageSaysNoResults() {
        fake.searchLibraryEmpty = true
        start(addons = false)
        searchFor("far")
        waitFor(noResults)
    }

    /** The TV shows no search cards: an addon that answers only cards found nothing here, and no card is asked about. */
    @Test
    fun cardsNeverShowOnTheTv() {
        fake.searchCards = true
        fake.searchLibraryEmpty = true
        start()
        searchFor("http")
        waitUntil { fake.addonCalls.any { it.startsWith("GET app/search?q=http") } }
        waitFor(noResults)
        settle()
        for (text in listOf("Second clip", "From a link", "Download")) {
            assertTrue(text, compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        }
        assertTrue(fake.addonCalls.toString(), fake.addonCalls.none { it.startsWith("GET app/state?ref=") })
    }

    /** Search for "far" and open the title that is not in the library: its page. */
    private fun openTitleOffTheLibrary() {
        searchFor("far")
        // The library's row first; the addon's row, titled by the addon's own words, below it.
        waitFor(hasText("Movies & Shows"))
        settle()
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) } // the field → the scope pills → the library row → the addon's row
        waitFor(hasText("Find and watch"))
        settle()
        shot("ways-tv-search")
        assertTrue(fake.addonCalls.any { it.startsWith("GET app/search?q=far") })
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Movie 1 (in the library) → Far Away Film (not)
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Film") or androidx.compose.ui.test.hasContentDescription("Far Away Film")))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("way-primary"))
        waitFor(hasTestTag("way-keep-keep"))
        settle()
        shot("ways-tv-title")
        assertTrue(fake.requests.contains("GET /api/title/movie/${FakeServer.OUTSIDE_TMDB}"))
    }

    @Test
    fun searchAddsTheAddonRowAndATitleOffTheLibraryOpensItsPage() {
        fake.keepActive = true
        start()
        openTitleOffTheLibrary()
        // Nothing of the library plays here: «Play» (not a way's own label) runs the way; no watched toggle.
        assertTrue(compose.onAllNodes(hasText("Mark as Watched"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertFocusedText("Play")
        assertTrue(compose.onAllNodes(hasText("Watch from a source"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("More ways to watch"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // The keep way is working: its words and «Cancel» behind its button.
        waitFor(hasText("Saved 40%"))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocusedText("Keep on the server")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Cancel"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.addonCalls.any { it.startsWith("POST app/cancel") } }
        assertFalse(fake.keepActive)
    }

    /**
     * A title off the library has no button until the addons' ways are known. When they arrive after the page, «Play»
     * gets the focus, not the episode Android happened to rest it on meanwhile.
     */
    @Test
    fun aTitleOffTheLibraryWhoseWaysArriveLateStartsOnPlay() {
        start()
        searchFor("far")
        waitFor(hasText("Movies & Shows"))
        settle()
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) } // the field → the scope pills → the library row → the addon's row
        waitFor(hasText("Find and watch"))
        settle()
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Movie 1 → Far Away Film
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Film") or androidx.compose.ui.test.hasContentDescription("Far Away Film")))
        settle()
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<AntresolTvApp>()
        app.ways.invalidate()
        fake.addonListDelayMs = 1_500
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("episode-1-1"))
        waitFor(hasTestTag("way-primary"))
        settle()
        assertFocusedText("Play")
    }

    private fun twoOffers(more: Boolean = false) = fake.offersAnswer(
        fake.offerJson("o-best", resolution = 2160, hdr = true, voice = "Dubbed", label = "First source"),
        fake.offerJson("o-next", resolution = 1080, voice = "Original", label = "Second source"),
        more = more,
    )

    private fun runs() = fake.addonCalls.filter { it.startsWith("POST app/run") }

    /** What can start a title off the library: «Play» says what it starts and starts it, with no choice on the way. */
    @Test
    fun playStartsTheBestOfferAndSaysWhatItIs() {
        fake.offers = { twoOffers() }
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("4K HDR · Dubbed"))
        assertFocusedText("Play")
        settle()
        shot("offers-tv-title")
        assertTrue(fake.offerAsks.single().startsWith("/api/title/movie/${FakeServer.OUTSIDE_TMDB}/offers"))
        assertTrue(fake.offerAsks.single().contains("\"videoCodecs\""))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
        val run = runs().single()
        assertTrue(run, run.contains("\"ref\":\"o-best\"") && !run.contains("quick"))
    }

    /** The habitual voice no offer has is said under «Play», before the voice that plays. */
    @Test
    fun theHabitualVoiceThatIsNotThereIsSaidUnderPlay() {
        fake.offers = { fake.offersAnswer(fake.offerJson("o-best", resolution = 2160, hdr = true, voice = "Dubbed"), lacking = "Studio") }
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("4K HDR · No “Studio” yet · Dubbed"))
        settle()
        shot("offers-tv-habit")
    }

    private fun liveAndStream() = fake.offersAnswer(
        fake.offerJson("o-live", voice = "Habit", start = "prepare", liveInHabit = true),
        fake.offerJson("o-next", voice = "Original"),
    )

    /** A slow start in the habit's voice: after 25 s «Play online» is the main button and takes the focus. */
    @Test
    fun whileASlowStartWaitsTheStreamCanBePlayedInstead() {
        fake.offers = { liveAndStream() }
        fake.heldRef = "o-live"
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("1080p · Habit"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("play-instead"))
        waitFor(hasText("Play online · Original"))
        shot("offers-tv-instead")
        compose.mainClock.advanceTimeBy(26_000)
        waitFor(isFocused() and hasTestTag("play-instead-main"))
        shot("offers-tv-instead-main")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { runs().size == 2 }
        assertTrue(runs().last(), runs().last().contains("\"ref\":\"o-next\""))
        fake.heldRun.countDown()
    }

    /** A viewer who moved the focus keeps it. */
    @Test
    fun theStreamButtonDoesNotTakeTheFocusFromAViewerWhoMovedIt() {
        fake.offers = { liveAndStream() }
        fake.heldRef = "o-live"
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("1080p · Habit"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("play-instead"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocusedDescription("More ways to watch")
        compose.mainClock.advanceTimeBy(26_000)
        waitFor(hasTestTag("play-instead-main"))
        settle()
        assertFocusedDescription("More ways to watch")
        fake.heldRun.countDown()
    }

    /** The same button on the player's waiting screen, while the video is still prepared. */
    @Test
    fun thePlayerWaitingForTheVideoOffersTheStreamToo() {
        fake.offers = { liveAndStream() }
        fake.inputPendingAsks = 1_000
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("1080p · Habit"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
        waitFor(hasTestTag("play-instead"))
        shot("offers-tv-player-waiting")
        compose.mainClock.advanceTimeBy(26_000)
        waitFor(isFocused() and hasTestTag("play-instead-main"))
        shot("offers-tv-player-instead")
        fake.inputPendingAsks = 0
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { runs().size == 2 }
        assertTrue(runs().last(), runs().last().contains("\"ref\":\"o-next\""))
    }

    /** The list beside «Play»: a row plays that offer and is the title's choice from then on. */
    @Test
    fun aRowOfTheListPlaysItAndIsTheTitlesChoice() {
        fake.offers = { twoOffers() }
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("4K HDR · Dubbed"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Play → the chevron
        assertFocusedDescription("More ways to watch")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFocusedText("Dubbed") // opened on the one «Play» starts
        waitFor(hasText("Second source"))
        waitFor(hasText("Audio & quality…"))
        settle()
        shot("offers-tv-list")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocusedText("Original")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
        assertTrue(runs().single().contains("\"ref\":\"o-next\""))
        assertEquals("alpha/watch", app.wayDefaults.get("movie", FakeServer.OUTSIDE_TMDB))
        assertEquals("Original", app.wayDefaults.offer("movie", FakeServer.OUTSIDE_TMDB)?.sound)
    }

    /** Offers still coming while the list is open: the row under focus stays where it is, new ones are added below. */
    @Test
    fun rowsThatComeWhileTheListIsOpenAreAddedBelowWithoutMovingTheFocus() {
        val later = java.util.concurrent.atomic.AtomicBoolean()
        fake.offers = { _ ->
            if (!later.get()) {
                fake.offersAnswer(fake.offerJson("o-first", resolution = 1080, voice = "Dubbed"), more = true)
            } else {
                fake.offersAnswer(
                    fake.offerJson("o-better", resolution = 2160, voice = "Original"),
                    fake.offerJson("o-first", resolution = 1080, voice = "Dubbed"),
                )
            }
        }
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("1080p · Dubbed"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFocusedText("Dubbed")
        later.set(true)
        runFor(2_500)
        waitFor(hasText("Original"))
        settle()
        assertFocusedText("Dubbed")
        val dubbed = compose.onNode(hasText("Dubbed"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val original = compose.onNode(hasText("Original"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the new row is below", original.top > dubbed.top)
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedDescription("More ways to watch")
        // Closed, the button says what the server ranks first now.
        waitFor(hasText("4K · Original"))
    }

    /** «Audio & quality…» under the rows: today's sheet of the one way. */
    @Test
    fun audioAndQualityUnderTheRowsOpensTheWaysSheet() {
        fake.offers = { twoOffers() }
        start()
        openTitleOffTheLibrary()
        waitFor(hasText("4K HDR · Dubbed"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFocusedText("Dubbed")
        key(KeyEvent.KEYCODE_DPAD_DOWN, times = 2)
        assertFocusedText("Audio & quality…")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Source One"))
        assertFocusedText("Source One")
        assertTrue(runs().isEmpty())
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedDescription("More ways to watch")
    }

    /** A server without the call, or an addon with nothing to offer: «Play» is as it was. */
    @Test
    fun withoutOffersPlayIsAsBefore() {
        start()
        openTitleOffTheLibrary()
        runFor(2_000)
        assertEquals(1, fake.offerAsks.size)
        assertFocusedText("Play")
        assertTrue(compose.onAllNodes(hasText("·", substring = true) and hasText("Dubbed", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // the menu of the ways, not a list of offers
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFocusedText("Watch from a source")
        key(KeyEvent.KEYCODE_BACK)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocusedText("Play")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Source One")) // the quick run answers «pick»
        assertTrue(runs().single().contains("\"quick\":true"))
    }

    /** The Movies tab, entered from the nav: focus on the library's first card. */
    private fun openMovies() {
        key(KeyEvent.KEYCODE_DPAD_UP) // hero Play → the nav
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Movies
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Movie 1"))
        key(KeyEvent.KEYCODE_DPAD_DOWN) // into the page
        assertFocusedCard("Movie 1")
    }

    private fun assertFocusedCard(title: String) {
        waitFor(isFocused() and (androidx.compose.ui.test.hasContentDescription(title) or hasAnyDescendant(androidx.compose.ui.test.hasContentDescription(title) or hasText(title))))
    }

    /** From the grid's first row to the catalogue: the switch above, its second segment. */
    private fun chooseTheCatalogue() {
        waitFor(hasText("Source shelf"))
        settle()
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertFocusedText("Library")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocusedText("Source shelf")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Shelf 1"))
        settle()
        assertFocusedText("Source shelf")
    }

    /** Down from the header lands on the card under it; Left as far as it goes is the row's first. */
    private fun intoTheCatalogue() {
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_LEFT, times = 5)
        assertFocusedCard("Shelf 1")
    }

    @Test
    fun theCatalogueBesideTheLibraryOpensATitleAndBackReturnsToItsCard() {
        fake.catalogLabel = "Source shelf"
        start()
        openMovies()
        chooseTheCatalogue()
        shot("catalog-tv-grid")
        assertTrue(compose.onAllNodes(hasText("Movie 1"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        intoTheCatalogue()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("page/detail"))
        assertTrue(fake.addonCalls.any { it.startsWith("POST app/catalog/open") && it.contains("\"ref\":\"t-1\"") })
        waitFor(hasText("Far Away Film"))
        settle()
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedCard("Shelf 1")
        // Another tab and back: the catalogue is still the one shown.
        key(KeyEvent.KEYCODE_BACK) // the top of the grid → Home
        waitFor(hasText("Continue Watching"))
        settle()
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Shelf 1"))
    }

    @Test
    fun theGenreAndSortPillsOpenMenusAndGetFocusBack() {
        fake.catalogLabel = "Source shelf"
        start()
        openMovies()
        chooseTheCatalogue()
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // → genre
        assertFocusedText("All genres")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Science fiction"))
        assertFocusedText("All genres")
        shot("catalog-tv-genres")
        key(KeyEvent.KEYCODE_DPAD_DOWN, times = 2)
        assertFocusedText("Science fiction")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Space 1"))
        settle()
        assertFocusedText("Science fiction")
        assertTrue(fake.addonCalls.any { it.startsWith("GET app/catalog/items?kind=movie&genre=g2&sort=new") })
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // → sort
        assertFocusedText("New releases")
        compose.onNode(hasContentDescription("Show: New releases")).assertExists()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        // The menu is «Show»: what it lists may be sections of the catalogue, not orders.
        waitFor(hasText("Show"))
        // With a genre only its sorts are offered.
        assertTrue(compose.onAllNodes(hasText("By rating"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedText("New releases")
    }

    @Test
    fun aTitleWithoutATmdbIdOpensItsWaysStepsAndPlaysByTheRef() {
        fake.catalogLabel = "Source shelf"
        start()
        openMovies()
        chooseTheCatalogue()
        intoTheCatalogue()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocusedCard("Shelf 2")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Voice One"))
        assertFocusedText("Voice One")
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedCard("Shelf 2")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Voice One"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("POST /api/play/input/in-1") }
        val step = fake.addonCalls.first { it.startsWith("POST app/step") }
        assertTrue(step, step.contains("\"ref\":\"cat-ref\"") && !step.contains("tmdbId"))
        val run = fake.addonCalls.last { it.startsWith("POST app/run") }
        assertTrue(run, run.contains("\"ref\":\"v-1\"") && !run.contains("tmdbId"))
    }

    @Test
    fun theCatalogueGoesOnPastAnEmptyPageAsTheFocusNearsTheEnd() {
        fake.catalogLabel = "Source shelf"
        start()
        openMovies()
        chooseTheCatalogue()
        intoTheCatalogue()
        repeat(8) { key(KeyEvent.KEYCODE_DPAD_DOWN) } // 70 titles in rows of six
        waitFor(hasText("Shelf 49"))
        assertTrue(fake.addonCalls.any { it.startsWith("GET app/catalog/items?kind=movie&sort=new&cursor=p1") })
        assertTrue(fake.addonCalls.any { it.startsWith("GET app/catalog/items?kind=movie&sort=new&cursor=p2") })
        assertFocusedCard("Shelf 49")
        // Back from deep in the grid returns to its top first.
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedCard("Shelf 1")
    }

    private fun isOnEpisode(n: Int) =
        compose.onAllNodes(isFocused() and hasTestTag("episode-1-$n"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Along the episode row to episode [n] of the first season. */
    private fun toEpisode(n: Int, from: Int) {
        repeat(kotlin.math.abs(n - from)) { key(if (n > from) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT) }
        waitFor(isFocused() and hasTestTag("episode-1-$n"))
        settle()
    }

    /** The series page, focus on the episode «Play» offers (the second). */
    private fun openTheEpisodes() {
        fake.longSeason = 12
        start()
        openSeries()
        waitFor(hasTestTag("ways-more"))
        settle()
        repeat(3) { if (!isOnEpisode(2)) key(KeyEvent.KEYCODE_DPAD_DOWN) }
        waitFor(isFocused() and hasTestTag("episode-1-2"))
    }

    /** Hold OK, «Open Episode Page» of the menu, and back by [goBack] (Back) or «Go to Show»: focus is on that episode. */
    private fun intoItsPageAndBack(n: Int, goBack: Boolean) {
        hold(KeyEvent.KEYCODE_DPAD_CENTER, repeats = 30)
        waitFor(hasText("Open Episode Page"))
        assertFocusedText("Open Episode Page")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("action-series"))
        settle()
        if (goBack) {
            key(KeyEvent.KEYCODE_BACK)
        } else {
            repeat(4) {
                if (compose.onAllNodes(isFocused() and hasTestTag("action-series"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                }
            }
            waitFor(isFocused() and hasTestTag("action-series"))
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        waitFor(hasTestTag("episode-1-$n"))
        settle()
        val focused = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) }
        assertTrue("after ${if (goBack) "Back" else "Go to Show"} from episode $n, focus is on $focused", isOnEpisode(n))
    }

    /**
     * A tester's report: hold OK on an episode, «Open Episode Page» of the menu (there is one because an addon has ways),
     * come back: focus stood on the episode to watch, not on the one that was left.
     */
    @Test
    fun backFromAnEpisodesPageOpenedFromTheMenuReturnsToThatEpisode() {
        openTheEpisodes()
        toEpisode(3, from = 2)
        intoItsPageAndBack(3, goBack = true)
        intoItsPageAndBack(3, goBack = false)
        toEpisode(1, from = 3)
        intoItsPageAndBack(1, goBack = true)
        intoItsPageAndBack(1, goBack = false)
    }

    /** The same menu only closed: no page left, the focus is on the episode it was opened from. */
    @Test
    fun closingAnEpisodesMenuReturnsToThatEpisode() {
        openTheEpisodes()
        for ((episode, from) in listOf(3 to 2, 1 to 3)) {
            toEpisode(episode, from)
            hold(KeyEvent.KEYCODE_DPAD_CENTER, repeats = 30)
            waitFor(hasText("Open Episode Page"))
            key(KeyEvent.KEYCODE_BACK)
            settle()
            assertTrue("closing the menu of episode $episode", isOnEpisode(episode))
        }
    }

    /** A report from a real TV: the menu closed, the row of episodes stood lower than before until the next key. */
    @Test
    fun closingAnEpisodesMenuLeavesThePageWhereItWas() {
        openTheEpisodes()
        for ((episode, from) in listOf(3 to 2, 1 to 3)) {
            toEpisode(episode, from)
            settle()
            val before = topOf("episode-1-$episode")
            hold(KeyEvent.KEYCODE_DPAD_CENTER, repeats = 30)
            waitFor(hasText("Open Episode Page"))
            settle()
            key(KeyEvent.KEYCODE_BACK)
            settle()
            assertEquals("episode $episode after its menu", before, topOf("episode-1-$episode"), 1f)
        }
    }

    private fun topOf(tag: String): Float = compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

    /** The same far along a long season, where the row has to come back scrolled to it. */
    @Test
    fun backFromAnEpisodeFarAlongALongSeasonReturnsToIt() {
        openTheEpisodes()
        toEpisode(9, from = 2)
        intoItsPageAndBack(9, goBack = true)
        intoItsPageAndBack(9, goBack = false)
    }

    /** Like the web's «Скачать»: OK on a keep way opens the choice and never runs by itself. */
    @Test
    fun okOnAKeepWayOpensTheChoiceAndRunsFromAFinalRow() {
        start()
        openTitleOffTheLibrary()
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocusedText("Keep on the server")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Source One"))
        shot("ways-tv-keep-step")
        assertTrue("OK asked for the first step, not for a run", fake.addonCalls.none { it.startsWith("POST app/run") })
        key(KeyEvent.KEYCODE_DPAD_CENTER) // Source One → Quality
        waitFor(hasText("1080p"))
        key(KeyEvent.KEYCODE_DPAD_CENTER) // 1080p, final
        waitFor(hasText("Started"))
        val run = fake.addonCalls.last { it.startsWith("POST app/run") }
        assertTrue(run, run.contains("\"way\":\"keep\"") && run.contains("\"ref\":\"q-1080\"") && !run.contains("quick"))
    }

    /** The menu of a title off the library: a pick is remembered for the title, and Play then runs it. */
    @Test
    fun aWayPickedInTheMenuBecomesWhatPlayRunsForThatTitle() {
        fake.secondWay = true
        start()
        openTitleOffTheLibrary()
        assertFocusedText("Play")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocusedDescription("More ways to watch")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFocusedText("Watch from a source")
        waitFor(hasText("Second source"))
        shot("ways-tv-menu-two")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocusedText("Second source")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        // Picked: it runs (the addon has nothing remembered, so the choice opens) and is the title's way from now on.
        waitFor(hasText("Source One"))
        val run = fake.addonCalls.last { it.startsWith("POST app/run") }
        assertTrue(run, run.contains("\"way\":\"watch2\"") && run.contains("\"quick\":true"))
        assertEquals("alpha/watch2", app.wayDefaults.get("movie", FakeServer.OUTSIDE_TMDB))
        key(KeyEvent.KEYCODE_BACK) // the choice closes: focus is back on the chevron that opened the menu
        assertFocusedDescription("More ways to watch")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        // The menu opens on the checked one.
        assertFocusedText("Second source")
        key(KeyEvent.KEYCODE_BACK)
        assertFocusedDescription("More ways to watch")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocusedText("Play")
        val before = fake.addonCalls.count { it.startsWith("POST app/run") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.addonCalls.count { it.startsWith("POST app/run") } > before }
        assertTrue(fake.addonCalls.last { it.startsWith("POST app/run") }.contains("\"way\":\"watch2\""))
    }

    /** A run for one episode spins that episode's tile alone: not the title's Play, nor another episode. */
    @Test
    fun aRunForOneEpisodeShowsOpeningOnItsOwnTileOnly() {
        fake.searchSeries = true
        fake.runDelayMs = 1_500
        start()
        key(KeyEvent.KEYCODE_DPAD_UP) // the nav, on Home
        key(KeyEvent.KEYCODE_DPAD_LEFT) // the search pill
        runFor(900)
        key(KeyEvent.KEYCODE_DPAD_DOWN) // into the page: the field
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("far")
        waitFor(hasText("Movies & Shows"))
        settle()
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) } // the field → the scope pills → the library row → the addon's row
        waitFor(hasText("Find and watch"))
        settle()
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // Movie 1 → Far Away Film
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // → Far Away Show
        waitFor(isFocused() and hasAnyDescendant(hasText("Far Away Show") or androidx.compose.ui.test.hasContentDescription("Far Away Show")))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("way-primary"))
        waitFor(hasTestTag("episode-1-2"))
        settle()
        shot("ways-tv-title-series")
        // The episodes are not in the library: down to them, and on to the second.
        repeat(4) {
            if (compose.onAllNodes(isFocused() and hasTestTag("episode-1-1"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
            }
        }
        waitFor(isFocused() and hasTestTag("episode-1-1"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor(isFocused() and hasTestTag("episode-1-2"))
        assertTrue(compose.onAllNodes(hasTestTag("episode-way-busy"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        // The run is waiting for the addon: «Opening…» on episode 2's tile, once; the title's own Play is not busy.
        waitFor(hasTestTag("episode-way-busy"))
        assertEquals(1, compose.onAllNodes(hasTestTag("episode-way-busy"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodes(hasText("Opening…"), useUnmergedTree = true).fetchSemanticsNodes().size)
        // One run at a time: the title's Play waits (disabled) but does not say «Opening…».
        compose.onNode(hasTestTag("way-primary"), useUnmergedTree = true).assertIsNotEnabled().assert(hasAnyDescendant(hasText("Play")))
        val run = fake.addonCalls.last { it.startsWith("POST app/run") }
        // Run as an episode of the series: the title's way, quick, for season 1 episode 2.
        assertTrue(run, run.contains("\"season\":1") && run.contains("\"episode\":2") && run.contains("\"quick\":true"))
        // The addon answers `pick`: the choice opens and nothing spins any more.
        waitFor(hasText("Source One"))
        assertTrue(compose.onAllNodes(hasTestTag("episode-way-busy"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    // region Helpers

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

    private fun hold(code: Int, repeats: Int) {
        val down = android.os.SystemClock.uptimeMillis()
        compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0)) }
        for (i in 1..repeats) {
            Thread.sleep(50)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
            val flags = if (i == 1) KeyEvent.FLAG_LONG_PRESS else 0
            compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(down, down + i * 50, KeyEvent.ACTION_DOWN, code, i, 0, -1, 0, flags)) }
        }
        compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(down, down + repeats * 50 + 50, KeyEvent.ACTION_UP, code, 0)) }
        compose.waitForIdle()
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

    private fun assertFocusedDescription(description: String) {
        waitFor(isFocused() and androidx.compose.ui.test.hasContentDescription(description))
    }

    private fun assertFocusedText(text: String) {
        waitFor(isFocused() and (hasText(text) or hasAnyDescendant(hasText(text))))
    }

    /**
     * Waits for [condition] on something the app does off the main thread (a request the fake server saw). The loop
     * is the rule's own, which moves the test clock a frame at a time: Compose draws, navigates and starts what
     * comes next only on those frames, so a loop that only idles the main looper stalls on a machine where the
     * answer arrives after the last key press has settled.
     */
    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                Thread.sleep(10)
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(16)
                condition()
            }
        } catch (e: Throwable) {
            throw IllegalStateException("${e.message}; the addon got ${fake.addonCalls}; requests ${fake.requests.takeLast(12)}", e)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 10_000) {
        try {
            waitUntil(timeoutMs) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("ways-tv-failure")
            throw e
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
