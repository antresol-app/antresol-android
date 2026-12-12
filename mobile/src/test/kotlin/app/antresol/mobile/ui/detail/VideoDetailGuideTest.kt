package app.antresol.mobile.ui.detail

import app.antresol.core.library.GuideView
import app.antresol.core.model.AnimeSeason
import app.antresol.core.model.EpisodeGuideResponse
import app.antresol.core.model.GuideEntry
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.model.TitleInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The series page's guide: an anime TMDB lists as one season also has its own, and the page remembers the view per title. */
class VideoDetailGuideTest {
    private val today = LocalDate.of(2026, 11, 14)
    private val series = ItemDetail(id = 1, kind = Kind.SERIES, tmdbId = 85937, title = "Show")
    private val episodes = (1..5).map { GuideEntry(season = 1, number = it, airDate = "2026-01-0$it") }
    private val anime = listOf(
        AnimeSeason(1, "Season 1", listOf(listOf(1, 1), listOf(1, 2))),
        AnimeSeason(2, "Season 2", listOf(listOf(1, 3), listOf(1, 4), listOf(1, 5))),
    )

    @Test
    fun aGuideWithTheAnimesSeasonsOffersBothViews() {
        val guide = VideoDetail(series, watched = false, guide = EpisodeGuideResponse(episodes = episodes, animeSeasons = anime)).episodeGuide(today)
        assertTrue(guide.hasReleasedView)
        assertEquals(listOf("a1", "a2"), guide.seasonsIn(GuideView.Released).map { it.id })
        assertEquals(listOf("t1"), guide.seasonsIn(GuideView.Tmdb).map { it.id })
        // the second of the anime's second season is TMDB's fourth
        assertEquals(2 to 4, guide.released!![1].episodes[1].let { it.shownNumber to it.number })
    }

    @Test
    fun aTitleOffTheLibraryHasThemToo() {
        val title = TitleInfo(tmdbId = 85937, kind = Kind.SERIES, title = "Show")
        val detail = VideoDetail(title.asItem(), watched = false, guide = EpisodeGuideResponse(episodes = episodes, animeSeasons = anime), title = title)
        assertTrue(detail.episodeGuide(today).hasReleasedView)
    }

    @Test
    fun withoutTheMapThePageIsAsBefore() {
        val guide = VideoDetail(series, watched = false, guide = EpisodeGuideResponse(episodes = episodes)).episodeGuide(today)
        assertFalse(guide.hasReleasedView)
        assertEquals(listOf("t1"), guide.seasonsIn(GuideView.Released).map { it.id })
        assertFalse(VideoDetail(series, watched = false).episodeGuide(today).hasReleasedView)
    }
}
