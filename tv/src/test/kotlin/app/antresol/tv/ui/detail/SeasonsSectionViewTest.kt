package app.antresol.tv.ui.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.library.EpisodeGuide
import app.antresol.core.library.GuideView
import app.antresol.core.model.AnimeSeason
import app.antresol.core.model.EpisodeCard
import app.antresol.core.model.EpisodeGuideResponse
import app.antresol.core.model.GuideEntry
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.model.SeasonInfo
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.ui.components.FocusMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * «Вид» of an anime's episode guide on the TV, with D-pad key events: the control sits above the season pills, is
 * reached and chosen with the remote like they are, and regroups the page without moving focus off it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeasonsSectionViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 14)
    private val chosen = mutableListOf<GuideView>()

    /** TMDB: one season of five episodes and a special; the anime counts two seasons. */
    private fun guide(anime: List<AnimeSeason>): EpisodeGuide {
        val entries = (1..5).map { GuideEntry(season = 1, number = it, airDate = "2026-01-0$it") } + GuideEntry(season = 0, number = 1, airDate = "2026-02-01")
        return EpisodeGuide.build(ItemDetail(id = 0, kind = Kind.SERIES, tmdbId = 85937), EpisodeGuideResponse(episodes = entries, animeSeasons = anime), today)
    }

    private val map = listOf(
        AnimeSeason(1, "Season 1", listOf(listOf(1, 1), listOf(1, 2))),
        AnimeSeason(2, "Season 2", listOf(listOf(1, 3), listOf(1, 4), listOf(1, 5))),
    )

    private fun show(guide: EpisodeGuide, view: GuideView = GuideView.Released, episodeId: Long? = null) {
        compose.setContent {
            AntresolTvTheme {
                Box(Modifier.fillMaxSize()) {
                    SeasonsSection(
                        guide = guide,
                        initialEpisodeId = episodeId,
                        focus = remember { FocusMemory(null) },
                        onPlayEpisode = {},
                        onOpenEpisode = {},
                        initialView = view,
                        onViewChosen = { chosen += it },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    private fun requestFocusOn(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
    }

    private fun focusedOn(text: String): SemanticsMatcher = isFocused() and (hasText(text) or hasAnyDescendant(hasText(text)))

    private fun assertFocused(text: String) {
        compose.onNode(focusedOn(text)).assertExists("focus is not on «$text»")
    }

    private fun assertShown(text: String) = compose.onNodeWithText(text).assertExists()

    private fun assertGone(text: String) = compose.onNodeWithText(text).assertDoesNotExist()

    @Test
    fun theControlIsAboveTheSeasonsAndTheReleasedViewIsTheDefault() {
        show(guide(map))
        assertShown("As released")
        assertShown("As on TMDB")
        // the anime's seasons and what lies outside them, the specials, last
        assertShown("Season 1")
        assertShown("Season 2")
        assertShown("Specials")
        // each episode of the first season has TMDB's number; there is nothing to add
        assertShown("1. Episode 1")
        assertShown("2. Episode 2")
    }

    @Test
    fun theRemoteReachesTheControlFromTheSeasonsAndChoosesAViewWithOk() {
        show(guide(map))
        requestFocusOn("Season 1")
        assertFocused("Season 1")
        // Up from the season pills: the control, on the view the page is in
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertFocused("As released")
        // passing over «As on TMDB» does not regroup the page: only OK does
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused("As on TMDB")
        assertTrue(chosen.isEmpty())
        assertShown("Season 2")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(GuideView.Tmdb), chosen)
        // TMDB's seasons now, the place on the same episode (the first of the anime's first season is TMDB's season 1)
        assertGone("Season 2")
        assertShown("Specials")
        assertShown("Season 1")
        assertFocused("As on TMDB")
        // Down from the control: the season pills, on the season shown
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocused("Season 1")
        // and back to the releases' view
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertFocused("As on TMDB")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocused("As released")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(GuideView.Tmdb, GuideView.Released), chosen)
        assertShown("Season 2")
    }

    @Test
    fun anEpisodeIsNumberedInsideItsSeasonWithTmdbsBesideItWhenTheyDiffer() {
        show(guide(map))
        requestFocusOn("Season 1")
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // the season pills pick on focus
        assertFocused("Season 2")
        // «1 · 3»: the first episode of the season, TMDB's third; the title falls back to the number in the season
        assertShown("1 · 3. Episode 1")
        assertShown("2 · 4. Episode 2")
        assertShown("3 · 5. Episode 3")
    }

    @Test
    fun theViewTheTitleWasLeftInIsTheOneShown() {
        show(guide(map), GuideView.Tmdb)
        assertShown("Specials")
        assertShown("Season 1")
        assertGone("Season 2")
        // TMDB's own numbers; the season pills pick on focus
        requestFocusOn("Specials")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused("Season 1")
        assertShown("1. Episode 1")
        assertShown("2. Episode 2")
    }

    @Test
    fun withoutTheMapThereIsNoControlAndThePageIsAsBefore() {
        show(guide(emptyList()))
        assertGone("As released")
        assertGone("As on TMDB")
        assertShown("Specials")
        assertShown("Season 1")
    }

    /** TMDB's [seasons] seasons of three episodes, with the first one of season 15 in the library ([IN_SEASON_15]) when [library]. */
    private fun longGuide(seasons: Int, airDate: String = "2026-01-0", library: Boolean = false): EpisodeGuide {
        val entries = (1..seasons).flatMap { season -> (1..3).map { GuideEntry(season = season, number = it, airDate = airDate + it) } }
        val inLibrary = SeasonInfo(id = 15, number = 15, episodes = listOf(EpisodeCard(id = IN_SEASON_15, title = "Here", seasonNo = 15, episodeNo = 1)))
        val item = ItemDetail(id = 7, kind = Kind.SERIES, tmdbId = 1, seasons = if (library) listOf(inLibrary) else emptyList())
        return EpisodeGuide.build(item, EpisodeGuideResponse(episodes = entries), today)
    }

    /** The bounds of the pill that says [text], in dp of the 960 dp canvas, as much of it as is drawn. */
    private fun pill(text: String) = compose.onNode(hasClickAction() and hasText(text)).getBoundsInRoot()

    private fun assertInsideTheMargins(text: String) {
        val pill = pill(text)
        assertTrue("«$text» is at $pill", pill.left >= 47.5.dp && pill.right <= 912.5.dp && pill.right - pill.left > 60.dp)
    }

    @Test
    fun theRemoteReachesTheLastOfManySeasonsAndEachIsWholeOnTheScreen() {
        show(longGuide(seasons = 20), GuideView.Tmdb)
        requestFocusOn("Season 1")
        val width = pill("Season 1").run { right - left }
        for (season in 2..20) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertFocused("Season $season")
            assertInsideTheMargins("Season $season")
        }
        assertTrue("the pill is squeezed", pill("Season 20").run { right - left } >= width)
        // The end of the row holds the focus, and it all goes back.
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused("Season 20")
        for (season in 19 downTo 1) {
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            assertFocused("Season $season")
            assertInsideTheMargins("Season $season")
        }
    }

    @Test
    fun aPageThatOpensOnALateSeasonShowsItsPill() {
        show(longGuide(seasons = 20, library = true), GuideView.Tmdb, episodeId = IN_SEASON_15)
        assertShown("1. Here")
        assertInsideTheMargins("Season 15")
        compose.onNode(hasClickAction() and hasText("Season 15")).assertIsSelected()
    }

    /** The dimmed picture of an episode that is not out yet does not dim the frame that shows where the focus is. */
    @Test
    fun theFrameOfADimmedEpisodeIsWhite() {
        show(longGuide(seasons = 2, airDate = "2027-01-0"), GuideView.Tmdb)
        compose.onNodeWithTag("episode-1-2", useUnmergedTree = true).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val card = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        val view = compose.activity.window.decorView
        val screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(screen)) }
        fun brightest(xs: IntRange, ys: IntRange) = xs.maxOf { x -> ys.maxOf { y -> android.graphics.Color.green(screen.getPixel(x, y)) } }
        val x = card.center.x.toInt()
        val y = card.center.y.toInt()
        val around = -12..12
        assertTrue("the frame above", brightest(x..x, (card.top.toInt() + around.first).coerceAtLeast(0)..card.top.toInt() + around.last) > 240)
        assertTrue("the frame beside", brightest(card.left.toInt() + around.first..card.left.toInt() + around.last, y..y) > 240)
    }

    private companion object {
        const val IN_SEASON_15 = 1501L
    }
}
