package app.antresol.mobile

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.UiDriver
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.search.SearchKeyboard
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
import java.net.URLDecoder
import java.time.Duration
import java.util.concurrent.CountDownLatch

/**
 * The addons' search cards on the phone against [FakeServer] ("alpha" answers a link with cards): the card's choice and
 * run, its progress, «Open» and «Cancel», and when it is asked about. Screenshots go to
 * `mobile/build/screenshots/card-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneCardsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private val ui = UiDriver(compose, fake)

    private val first = "A very long clip title"
    private val link = "https://example.com/v?x=1&y=a+b%20#t=5"

    private fun start(addons: Boolean = true) {
        fake.addons = addons
        fake.searchCards = true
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
        // Screenshots draw the view on a software canvas, which the poster zoom's hardware layers cannot be drawn on.
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(session, state) } } }
        // The tabs are there in every language; the home page behind them loads on its own.
        waitFor(hasTestTag("tab-Search"))
    }

    @After
    fun tearDown() = fake.shutdown()

    private fun paste(text: String = link) {
        compose.onNode(hasTestTag("tab-Search")).performClick()
        waitFor(hasTestTag("search-field"))
        compose.onNode(hasTestTag("search-field")).performTextInput(text)
    }

    @Test
    fun aPastedLinkShowsCardsWhichRunAndEndInOpen() {
        fake.searchLibraryEmpty = true
        start()
        paste()
        waitFor(hasText("From a link"))
        waitFor(inCard(first, "search-card-action"))
        settle()
        // The pasted address reaches the addon as it was typed.
        val asked = fake.addonCalls.last { it.startsWith("GET app/search?q=") }.removePrefix("GET app/search?q=").trim()
        assertEquals(link, URLDecoder.decode(asked, "UTF-8"))
        shot("card-phone-found")

        tap(first, "search-card-action")
        waitFor(hasTestTag("way-step-sheet"))
        waitFor(hasText("about 450 MB"))
        assertTrue(fake.addonCalls.any { it.startsWith("POST app/step") && it.endsWith("""{"way":"fetch","ref":"c-idle"}""") })
        compose.onNode(hasTestTag("way-step-row-0")).performClick()
        waitFor(hasText("Download started"))
        waitFor(hasText("Downloading 70%"))
        assertTrue(fake.addonCalls.any { it.startsWith("POST app/run") && it.endsWith("""{"way":"fetch","ref":"c-idle:1080"}""") })
        assertTrue(compose.onAllNodes(hasTestTag("way-step-sheet")).fetchSemanticsNodes().isEmpty())
        assertTrue(exists(inCard(first, "search-card-cancel")))
        shot("card-phone-running")

        fake.cardStates["c-idle"] = """{"active":false,"libraryItemId":${FakeServer.MOVIE_ID}}"""
        waitAcrossRounds { exists(inCard(first, "search-card-open")) }
        settle()
        shot("card-phone-ready")
        tap(first, "search-card-open")
        waitFor(hasTestTag("detail-play"))
        assertTrue(fake.requests.any { it.startsWith("GET /api/items/${FakeServer.MOVIE_ID}") })
    }

    @Test
    fun cancelOnACardAsksTheAddon() {
        fake.searchLibraryEmpty = true
        start()
        paste()
        waitFor(inCard(first, "search-card-action"))
        tap("Second clip", "search-card-cancel")
        waitFor(hasText("Cancelled"))
        val cancel = fake.addonCalls.single { it.startsWith("POST app/cancel") }
        assertTrue(cancel, cancel.endsWith("""{"way":"fetch","ref":"c-busy"}"""))
        // Looked at again: idle now, the card's button is back.
        waitFor(inCard("Second clip", "search-card-action"))
    }

    @Test
    fun aRefusedRunStaysInTheSheet() {
        fake.searchLibraryEmpty = true
        fake.refuseCardRun = true
        start()
        paste()
        waitFor(inCard(first, "search-card-action"))
        settle()
        tap(first, "search-card-action")
        waitFor(hasText("about 450 MB"))
        compose.onNode(hasTestTag("way-step-row-0")).performClick()
        waitFor(hasTestTag("way-step-error") and hasText("Not enough free space"))
        settle()
        assertTrue(exists(hasTestTag("way-step-sheet")))
    }

    @Test
    fun anotherTextTakesTheCardsAwayAtOnce() {
        fake.searchLibraryEmpty = true
        start()
        paste()
        waitFor(inCard(first, "search-card-action"))
        settle()
        // The second text's search is not answered while this test looks: what goes, goes without it.
        fake.addonSearchHold = CountDownLatch(1)
        compose.onNode(hasTestTag("search-field")).performTextReplacement("https://example.com/second")
        settle()
        assertTrue("the old text's cards are gone before the addon answered", !exists(hasTestTag("search-card")))
        // One of them was working: nothing is asked about it any more.
        val questions = stateQuestions()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        settle()
        assertEquals(questions, stateQuestions())
    }

    @Test
    fun theStateIsAskedOnlyWhileThePageIsShown() {
        fake.searchLibraryEmpty = true
        start()
        paste()
        waitFor(inCard(first, "search-card-action"))
        // One card is working: it is asked about again and again.
        waitAcrossRounds { fake.addonCalls.count { it.startsWith("GET app/state?ref=c-busy") } >= 3 }
        compose.onNode(hasTestTag("tab-Home")).performClick()
        waitFor(hasText("Continue Watching"))
        settle()
        val away = stateQuestions()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        settle()
        assertEquals(away, stateQuestions())
        // Finished while the page was away: back on it, the card says so.
        fake.cardStates["c-busy"] = """{"active":false,"libraryItemId":${FakeServer.MOVIE_ID}}"""
        compose.onNode(hasTestTag("tab-Search")).performClick()
        waitUntil { stateQuestions() > away }
        waitFor(hasTestTag("search-field"))
        scrollTo(inCard("Second clip", "search-card-open"))
    }

    @Test
    fun withoutAddonsNoCardAndNoCardCall() {
        start(addons = false)
        paste()
        waitFor(hasText("Movies & Shows"))
        settle()
        assertTrue(!exists(hasTestTag("search-card")))
        assertTrue(!exists(hasText("From a link")))
        assertTrue(fake.requests.toString(), fake.requests.none { it.contains("/x/app") })
    }

    @Test
    fun aSlowAddonIsNotNoResults() {
        fake.searchLibraryEmpty = true
        val answer = CountDownLatch(1)
        fake.addonSearchHold = answer
        start()
        paste()
        waitUntil { fake.addonCalls.any { it.startsWith("GET app/search?q=") } }
        settle() // the library's empty answer is in, the addon's is not
        val noResults = hasText("No results", substring = true)
        assertTrue(!exists(noResults))
        assertTrue(!exists(hasTestTag("search-card")))
        shot("card-phone-waiting")
        answer.countDown()
        waitFor(hasTestTag("search-card"))
        assertTrue(!exists(noResults))
    }

    @Test
    fun theSearchFieldKeepsPastedTextAsTyped() {
        assertEquals(KeyboardCapitalization.None, SearchKeyboard.capitalization)
        assertEquals(false, SearchKeyboard.autoCorrectEnabled)
        assertEquals(ImeAction.Search, SearchKeyboard.imeAction)
    }

    @Test
    @Config(qualifiers = "en-w360dp-h2000dp-port-xhdpi")
    fun cardStatesInEnglish() = cardStates("card-phone-states-en", open = "Open", cancel = "Cancel", movies = "Movies")

    @Test
    @Config(qualifiers = "ru-w360dp-h2000dp-port-xhdpi")
    fun cardStatesInRussian() = cardStates("card-phone-states-ru", open = "Открыть", cancel = "Отмена", movies = "Фильмы")

    /** Every look of a card at once, under the library's own result and under a filter that has no titles. */
    private fun cardStates(name: String, open: String, cancel: String, movies: String) {
        start()
        paste()
        waitFor(inCard("Fourth clip", "search-card-action"))
        settle()
        assertEquals(4, compose.onAllNodes(hasTestTag("search-card"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(exists(inCard(first, "search-card-action") and labelled("Download")))
        assertTrue(exists(hasText("Downloading 40%")))
        assertTrue(exists(inCard("Second clip", "search-card-cancel") and labelled(cancel)))
        assertTrue(exists(inCard("Third clip", "search-card-open") and labelled(open)))
        assertTrue(exists(hasText("This clip is not available")))
        assertTrue(exists(inCard("Fourth clip", "search-card-action")))
        // One heading for the addon's section.
        assertEquals(1, compose.onAllNodes(hasText("From a link"), useUnmergedTree = true).fetchSemanticsNodes().size)
        shot(name)
        // Cards stay under every filter (the pill is in the list; the bottom bar has a tab of the same name).
        compose.onNode(hasText(movies) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))).performClick()
        settle()
        assertTrue(exists(inCard("Second clip", "search-card-cancel")))
    }

    @Test
    @Config(qualifiers = "en-w1024dp-h768dp-land-mdpi")
    fun cardStatesOnATablet() {
        fake.searchLibraryEmpty = true
        start()
        paste()
        waitFor(inCard(first, "search-card-action"))
        settle()
        shot("card-tablet-states")
        scrollTo(inCard("Third clip", "search-card-open"))
        settle()
        shot("card-tablet-states-more")
        scrollTo(inCard("Fourth clip", "search-card-action"))
        settle()
        shot("card-tablet-states-end")
    }

    /**
     * A book or an album without a picture is a drawn cover: its title and, smaller, its author. A picture the server
     * keeps and one at an absolute address both load; an address that fails leaves the drawn cover.
     */
    @Test
    @Config(qualifiers = "ru-w360dp-h1600dp-port-xhdpi")
    fun aCardWithoutAPictureIsADrawnCover() {
        fake.searchLibraryEmpty = true
        start()
        // The same server by another name: an absolute address that is not the server the app talks to.
        val elsewhere = fake.baseUrl.replace("localhost", "127.0.0.1")
        fun card(ref: String, title: String, detail: String, art: String, poster: String) =
            """{"ref":"$ref","way":"fetch","label":"Download","title":"$title","detail":"$detail","art":"$art","poster":"$poster"}"""
        fake.cardsAnswer = """{"titles":[],"cards":[${
            listOf(
                card("a", "Ведьмак . Комплект из 4 книг . The Witcher", "Алексей Примерный · 2015", "portrait", ""),
                card("b", "Что-то кончается, что-то начинается", "Алексей Примерный", "portrait", "/api/no-such-cover"),
                card("c", "Server cover", "Ann Author · 2001", "portrait", "/api/images/local/71/poster"),
                card("d", "Elsewhere cover", "Bob Writer", "square", "$elsewhere/api/images/local/72/poster"),
                card("e", "Nameless record", "1999", "square", ""),
            ).joinToString(",")
        }]}"""
        paste()
        waitFor(hasTestTag("search-card-cover"))
        waitUntil { exists(cover("Nameless record")) }
        settle()
        fun onCover(title: String, text: String) = exists(hasText(text) and hasAnyAncestor(cover(title)))
        val witcher = "Ведьмак . Комплект из 4 книг . The Witcher"
        assertTrue(onCover(witcher, witcher))
        assertTrue("the author without the year", onCover(witcher, "Алексей Примерный"))
        val ends = "Что-то кончается, что-то начинается"
        waitUntil { fake.requests.any { it.startsWith("GET /api/no-such-cover") } }
        settle()
        assertTrue(onCover(ends, ends))
        // A screen reader hears the words once, from beside the cover: neither the drawn ones nor the picture's name.
        assertEquals(1, compose.onAllNodes(hasText(ends)).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(hasContentDescription(ends)).fetchSemanticsNodes().size)
        waitUntil { listOf("71", "72").all { id -> fake.requests.any { it.startsWith("GET /api/images/local/$id/poster") } } }
        waitUntil { !exists(hasText("Ann Author") and hasAnyAncestor(hasTestTag("search-card-cover"))) }
        waitUntil { !exists(hasText("Bob Writer") and hasAnyAncestor(hasTestTag("search-card-cover"))) }
        // A year alone is nobody's name.
        assertTrue(!exists(hasText("1999") and hasAnyAncestor(hasTestTag("search-card-cover"))))
        shot("card-phone-covers-ru")
    }

    /** The drawn or loaded cover of the card titled [title]. */
    private fun cover(title: String): SemanticsMatcher =
        hasTestTag("search-card-cover") and hasAnyAncestor(hasTestTag("search-card") and hasAnyDescendant(hasText(title, substring = true)))

    /** The node tagged [tag] in the card whose title starts [title]. */
    private fun inCard(title: String, tag: String): SemanticsMatcher =
        hasTestTag(tag) and hasAnyAncestor(hasTestTag("search-card") and hasAnyDescendant(hasText(title, substring = true)))

    /** A button with [text] on it. */
    private fun labelled(text: String): SemanticsMatcher = hasAnyDescendant(hasText(text))

    /** Brings the card's control clear of the bottom bar and taps it. */
    private fun tap(title: String, tag: String) {
        val control = inCard(title, tag)
        scrollTo(control)
        // The list runs on under the floating bar: a control at its edge would give the tap to the bar.
        val bar = compose.onNode(hasTestTag("tab-Search")).fetchSemanticsNode().boundsInRoot.top
        val bottom = compose.onNode(control, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
        if (bottom > bar) {
            list().performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, bottom - bar + 24f) }
            settle()
        }
        compose.onNode(control, useUnmergedTree = true).performClick()
    }

    private fun stateQuestions() = fake.addonCalls.count { it.startsWith("GET app/state?ref=") }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun list() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()

    private fun scrollTo(matcher: SemanticsMatcher) {
        waitUntil {
            runCatching { list().performScrollToNode(matcher) }.isSuccess
        }
    }

    private fun settle() = ui.settle(steps = 25, frames = false)

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                condition()
            }
        } catch (e: Throwable) {
            shot("card-phone-failure")
            throw IllegalStateException("${e.message}; the addon got ${fake.addonCalls}; requests ${fake.requests.takeLast(12)}", e)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 15_000) = waitUntil(timeoutMs) { exists(matcher) }

    /** [waitUntil] for what only a later round of state questions brings: the app's clock runs ten times as fast. */
    private fun waitAcrossRounds(condition: () -> Boolean) = waitUntil {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450))
        condition()
    }

    private fun shot(name: String) = ui.shot(name)
}
