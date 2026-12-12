package app.antresol.tv.ui.detail

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.library.EpisodeGuide
import app.antresol.core.library.GuideView
import app.antresol.core.model.AnimeSeason
import app.antresol.core.model.EpisodeGuideResponse
import app.antresol.core.model.GuideEntry
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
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

    private fun show(guide: EpisodeGuide, view: GuideView = GuideView.Released) {
        compose.setContent {
            AntresolTvTheme {
                Box(Modifier.fillMaxSize()) {
                    SeasonsSection(
                        guide = guide,
                        initialEpisodeId = null,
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
}
