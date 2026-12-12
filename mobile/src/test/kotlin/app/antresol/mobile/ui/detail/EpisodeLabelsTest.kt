package app.antresol.mobile.ui.detail

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.library.EpisodeState
import app.antresol.core.library.GuideEpisode
import app.antresol.core.library.GuideSeason
import app.antresol.core.library.GuideView
import app.antresol.core.library.SeasonKind
import app.antresol.ui.format.EpisodeLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

/** The guide's marks in both languages (ui-common strings; run here, where the resources are merged). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EpisodeLabelsTest {
    private val today = LocalDate.of(2026, 11, 14)

    private fun episode(state: EpisodeState, airDate: LocalDate? = null) =
        GuideEpisode(season = 1, number = 1, title = "", airDate = airDate, state = state, card = null, watched = false, progress = 0.0)

    @Test
    @Config(qualifiers = "en")
    fun englishMarks() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        assertNull(EpisodeLabels.state(res, episode(EpisodeState.Downloaded), guided = false, today))
        assertEquals("Downloaded", EpisodeLabels.state(res, episode(EpisodeState.Downloaded), guided = true, today))
        assertEquals("Not downloaded", EpisodeLabels.state(res, episode(EpisodeState.NotDownloaded), guided = true, today))
        assertEquals("Not aired yet", EpisodeLabels.state(res, episode(EpisodeState.Upcoming), guided = true, today))
        assertEquals("Specials", EpisodeLabels.season(res, GuideSeason(0, "", null, emptyList())))
        assertEquals("Season 3", EpisodeLabels.season(res, GuideSeason(3, "", null, emptyList())))
        assertEquals("Book One", EpisodeLabels.season(res, GuideSeason(1, "Book One", 5, emptyList())))
    }

    /** «Вид» of an anime's guide: the control's segments, and what the released view calls the seasons it lists. */
    @Test
    @Config(qualifiers = "en")
    fun englishViewsAndTheSeasonsOfTheReleasedView() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals("As released", EpisodeLabels.view(res, GuideView.Released))
        assertEquals("As on TMDB", EpisodeLabels.view(res, GuideView.Tmdb))
        // the anime's own season is a season; what lies outside them says it is TMDB's, the specials keep their name
        assertEquals("Season 2", EpisodeLabels.season(res, GuideSeason(2, "", null, emptyList(), SeasonKind.Anime)))
        assertEquals("Season 3 on TMDB", EpisodeLabels.season(res, GuideSeason(3, "", null, emptyList(), SeasonKind.Rest)))
        assertEquals("Season 3 on TMDB", EpisodeLabels.season(res, GuideSeason(3, "Book Three", 5, emptyList(), SeasonKind.Rest)))
        assertEquals("Specials", EpisodeLabels.season(res, GuideSeason(0, "", null, emptyList(), SeasonKind.Rest)))
        // TMDB's own view is as before
        assertEquals("Book Three", EpisodeLabels.season(res, GuideSeason(3, "Book Three", 5, emptyList(), SeasonKind.Tmdb)))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianViewsAndTheSeasonsOfTheReleasedView() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals("Как в релизах", EpisodeLabels.view(res, GuideView.Released))
        assertEquals("Как в TMDB", EpisodeLabels.view(res, GuideView.Tmdb))
        assertEquals("Сезон 2", EpisodeLabels.season(res, GuideSeason(2, "", null, emptyList(), SeasonKind.Anime)))
        assertEquals("Сезон 3 в TMDB", EpisodeLabels.season(res, GuideSeason(3, "", null, emptyList(), SeasonKind.Rest)))
        assertEquals("Спецвыпуски", EpisodeLabels.season(res, GuideSeason(0, "", null, emptyList(), SeasonKind.Rest)))
        assertEquals("Вид", res.getString(app.antresol.ui.R.string.episode_view))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianAirDate() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        val ru = Locale("ru")
        assertEquals("21 ноября", EpisodeLabels.airDate(LocalDate.of(2026, 11, 21), today, ru))
        assertEquals(true, EpisodeLabels.airDate(LocalDate.of(2027, 1, 2), today, ru).contains("2027"))
        val label = EpisodeLabels.state(res, episode(EpisodeState.Upcoming, LocalDate.of(2026, 11, 21)), guided = true, today)
        assertEquals(true, label!!.startsWith("Выйдет "))
        assertEquals("Не скачана", EpisodeLabels.state(res, episode(EpisodeState.NotDownloaded), guided = true, today))
    }
}
