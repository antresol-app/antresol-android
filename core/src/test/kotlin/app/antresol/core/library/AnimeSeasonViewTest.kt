package app.antresol.core.library

import app.antresol.core.model.AnimeSeason
import app.antresol.core.model.EpisodeCard
import app.antresol.core.model.EpisodeGuideResponse
import app.antresol.core.model.GuideEntry
import app.antresol.core.model.GuideSource
import app.antresol.core.model.GuideSourceMeta
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.model.SeasonInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** An anime TMDB lists as one season, shown by its own seasons («Как в релизах») or TMDB's («Как в TMDB»). */
class AnimeSeasonViewTest {
    private val today = LocalDate.of(2026, 12, 12)

    private fun card(id: Long, season: Int, no: Int, watched: Boolean = false) =
        EpisodeCard(id = id, title = "File $season×$no", seasonNo = season, episodeNo = no, watched = watched)

    private fun library(itemId: Long) = GuideSource(kind = GuideSource.KIND_LIBRARY, ref = "item:$itemId", meta = GuideSourceMeta(itemId = itemId))

    private fun entry(season: Int, no: Int, vararg sources: GuideSource, watched: Boolean = false, airDate: String = "2026-01-01") =
        GuideEntry(season = season, number = no, name = "TMDB $season×$no", airDate = airDate, watched = watched, sources = sources.toList())

    private fun anime(season: Int, vararg keys: Pair<Int, Int>) = AnimeSeason(season, "Season $season", keys.map { listOf(it.first, it.second) })

    /** TMDB: one season of five episodes (the first two in the library) and a special. The anime counts two seasons. */
    private val series = ItemDetail(
        id = 1,
        kind = Kind.SERIES,
        tmdbId = 85937,
        seasons = listOf(
            SeasonInfo(id = 10, number = 1, title = "Season 1", episodes = listOf(card(11, 1, 1, watched = true), card(12, 1, 2))),
            SeasonInfo(id = 90, number = 0, title = "", episodes = listOf(card(91, 0, 1))),
        ),
    )
    private val tmdbEpisodes: List<GuideEntry> = listOf(
        entry(1, 1, library(11)), entry(1, 2, library(12)), entry(1, 3), entry(1, 4), entry(1, 5), entry(0, 1, library(91)),
    )
    private val twoSeasons: List<AnimeSeason> = listOf(anime(1, 1 to 1, 1 to 2), anime(2, 1 to 3, 1 to 4, 1 to 5))

    private fun guide(map: List<AnimeSeason> = twoSeasons, episodes: List<GuideEntry> = tmdbEpisodes): EpisodeGuide =
        EpisodeGuide.build(series, EpisodeGuideResponse(episodes = episodes, animeSeasons = map), today)

    private fun GuideSeason.numbers() = episodes.map { it.shownNumber to it.tmdbNumber }

    @Test
    fun theMapRegroupsTheEpisodesIntoTheAnimesSeasons() {
        val g = guide()
        assertTrue(g.hasReleasedView)
        val released = requireNotNull(g.released)
        assertEquals(listOf("a1", "a2", "t0"), released.map { it.id })
        assertEquals(listOf(SeasonKind.Anime, SeasonKind.Anime, SeasonKind.Rest), released.map { it.kind })
        assertEquals(listOf(1, 2, 0), released.map { it.number })
        // TMDB's own grouping is untouched
        assertEquals(listOf("t0", "t1"), g.seasons.map { it.id })
        assertEquals(listOf(SeasonKind.Tmdb, SeasonKind.Tmdb), g.seasons.map { it.kind })
        assertEquals(listOf(1, 2, 3, 4, 5), g.seasons[1].episodes.map { it.number })
        assertTrue(g.seasons.flatMap { it.episodes }.all { it.animeNumber == null && it.tmdbNumber == null })
        assertSame(g.seasons, g.seasonsIn(GuideView.Tmdb))
        assertSame(released, g.seasonsIn(GuideView.Released))
    }

    @Test
    fun anEpisodeIsNumberedByItsPlaceInTheSeasonWithTmdbsBesideItWhenDifferent() {
        val released = requireNotNull(guide().released)
        // the first season is TMDB's own numbering: nothing to add
        assertEquals(listOf(1 to null, 2 to null), released[0].numbers())
        // «1 · 3»: the first of the season, the third of TMDB's
        assertEquals(listOf(1 to 3, 2 to 4, 3 to 5), released[1].numbers())
        assertEquals(listOf(1 to null), released[2].numbers())
    }

    @Test
    fun theRowsAreTheSameEpisodesWithTheirTmdbKeysAndCards() {
        val g = guide()
        val tmdbRows = g.seasons.flatMap { it.episodes }.associateBy { it.key }
        val releasedRows = requireNotNull(g.released).flatMap { it.episodes }
        assertEquals(tmdbRows.keys, releasedRows.map { it.key }.toSet())
        for (row in releasedRows) {
            val same = tmdbRows.getValue(row.key)
            // what the ways, the server and the player name it by stays TMDB's; the card and the state are the same
            assertEquals(same.season, row.season)
            assertEquals(same.number, row.number)
            assertSame(same.card, row.card)
            assertEquals(same.state, row.state)
            assertEquals(same.watched, row.watched)
            assertEquals(same, row.copy(animeNumber = null))
        }
        // a downloaded episode stays playable by the card it had
        assertEquals(12L, requireNotNull(g.released)[0].episodes[1].card?.id)
        assertTrue(g.released!![0].episodes[1].isPlayable)
    }

    @Test
    fun anEpisodeTheListLacksKeepsItsPlaceSoTheNextOneIsNumberedAsTheServerCounts() {
        val g = guide(map = listOf(anime(2, 1 to 3, 1 to 99, 1 to 4, 1 to 5)))
        val released = requireNotNull(g.released)
        assertEquals(listOf(1 to 3, 3 to 4, 4 to 5), released[0].numbers())
        // what the map does not name stays under TMDB's seasons: the first two and the special
        assertEquals(listOf("a2", "t1", "t0"), released.map { it.id })
        assertEquals(listOf(1, 2), released[1].episodes.map { it.number })
    }

    @Test
    fun anEpisodeNamedBySeveralSeasonsGoesToTheFirstAndTheSeasonsKeepTheirOrderOfNumber() {
        val g = guide(map = listOf(anime(3, 1 to 1, 1 to 5), anime(1, 1 to 1, 1 to 2)))
        val released = requireNotNull(g.released)
        // season 1 first (by number); 1×1 is its, so season 3 has only 1×5, placed second
        assertEquals(listOf("a1", "a3"), released.take(2).map { it.id })
        assertEquals(listOf(1 to null, 2 to null), released[0].numbers())
        assertEquals(listOf(2 to 5), released[1].numbers())
    }

    @Test
    fun aMalformedPairLeavesAHoleNotAShift() {
        val g = guide(map = listOf(AnimeSeason(1, "", listOf(listOf(1, 1), listOf(9), listOf(1, 3)))))
        assertEquals(listOf(1 to null, 3 to null), requireNotNull(g.released)[0].numbers())
    }

    @Test
    fun whatLiesOutsideTheAnimesSeasonsFollowsUnderItsTmdbSeasonWithSpecialsLast() {
        val extra = listOf(entry(2, 1), entry(3, 1), entry(3, 2))
        val g = guide(map = listOf(anime(1, 1 to 1, 1 to 2)), episodes = tmdbEpisodes + extra)
        val released = requireNotNull(g.released)
        assertEquals(listOf("a1", "t1", "t2", "t3", "t0"), released.map { it.id })
        assertEquals(listOf(SeasonKind.Anime, SeasonKind.Rest, SeasonKind.Rest, SeasonKind.Rest, SeasonKind.Rest), released.map { it.kind })
        // season 1 lost its first two episodes to the anime's season
        assertEquals(listOf(3, 4, 5), released[1].episodes.map { it.number })
        assertTrue(released[1].episodes.all { it.animeNumber == null })
    }

    @Test
    fun aSeasonOfTheLibraryKeepsItsMarkAllWatchedOnlyWhileNothingWasTakenOutOfIt() {
        val g = guide(map = listOf(anime(1, 1 to 1, 1 to 2)))
        val released = requireNotNull(g.released).associateBy { it.id }
        // the specials were not touched
        assertEquals(90L, released.getValue("t0").libraryId)
        // season 1 is now a part of itself, and the anime's season is no library season
        assertNull(released.getValue("t1").libraryId)
        assertNull(released.getValue("a1").libraryId)
        assertEquals(listOf(11L, 12L), released.getValue("a1").libraryEpisodes.map { it.id })
    }

    @Test
    fun noMapMeansNoReleasedViewAndThePageAsBefore() {
        val without = EpisodeGuide.build(series, EpisodeGuideResponse(episodes = tmdbEpisodes), today)
        assertNull(without.released)
        assertFalse(without.hasReleasedView)
        assertSame(without.seasons, without.seasonsIn(GuideView.Released))
        // the same seasons, rows and numbers as a guide answered with a map has in TMDB's view
        assertEquals(without.seasons, guide().seasons)
        // the library's list, an unavailable guide and a title off the library have none either
        assertNull(EpisodeGuide.build(series, null, today).released)
        assertNull(EpisodeGuide.library(series).released)
        assertFalse(EpisodeGuide(emptyList(), fromServer = false).hasReleasedView)
    }

    @Test
    fun aMapThatHoldsNoEpisodeOfTheListAddsNoView() {
        assertNull(guide(map = listOf(anime(1, 7 to 1, 7 to 2))).released)
        assertNull(guide(map = listOf(AnimeSeason(1, "", emptyList()))).released)
        assertNull(AnimeSeasonView.released(emptyList(), twoSeasons))
    }

    @Test
    fun aTitleOffTheLibraryHasTheViewToo() {
        val title = app.antresol.core.model.TitleInfo(tmdbId = 85937, kind = Kind.SERIES, title = "Show")
        val g = EpisodeGuide.forTitle(title, EpisodeGuideResponse(episodes = tmdbEpisodes, animeSeasons = twoSeasons), today)
        assertEquals(listOf("a1", "a2", "t0"), requireNotNull(g.released).map { it.id })
    }

    @Test
    fun releasedViewOpensOnTheFirstSeasonWithSomethingLeftToWatch() {
        // the first season's episodes are watched; the page's own next episode (a TMDB one) is not what decides
        val watched = listOf(
            entry(1, 1, library(11), watched = true), entry(1, 2, library(12), watched = true), entry(1, 3), entry(1, 4), entry(1, 5), entry(0, 1, library(91)),
        )
        val g = EpisodeGuide.build(
            series.copy(seasons = series.seasons.map { s -> s.copy(episodes = s.episodes.map { it.copy(watched = it.seasonNo == 1) }) }),
            EpisodeGuideResponse(episodes = watched, animeSeasons = twoSeasons),
            today,
        )
        assertEquals("a2", g.seasonShown(GuideView.Released, null, nextEpisodeId = 11)?.id)
        // TMDB's view goes by the next episode, as before
        assertEquals("t1", g.seasonShown(GuideView.Tmdb, null, nextEpisodeId = 12)?.id)
        assertEquals("t0", g.seasonShown(GuideView.Tmdb, null, nextEpisodeId = 91)?.id)
        // nothing left to watch: the first season
        val done = (1..5).map { entry(1, it, watched = true) }
        val all = EpisodeGuide.build(series.copy(seasons = emptyList()), EpisodeGuideResponse(episodes = done, animeSeasons = twoSeasons), today)
        assertTrue(all.seasons.flatMap { it.episodes }.all { it.watched })
        assertEquals("a1", all.seasonShown(GuideView.Released, null, null)?.id)
    }

    @Test
    fun anEpisodeNotAiredYetIsNotSomethingLeftToWatch() {
        val list = listOf(entry(1, 1, watched = true), entry(1, 2, airDate = "2027-01-01"), entry(1, 3))
        val seasons = listOf(anime(1, 1 to 1), anime(2, 1 to 2), anime(3, 1 to 3))
        val g = EpisodeGuide.build(series.copy(seasons = emptyList()), EpisodeGuideResponse(episodes = list, animeSeasons = seasons), today)
        // the second season holds only what is to come: the page opens on the third
        assertEquals(EpisodeState.Upcoming, g.released!![1].episodes.single().state)
        assertEquals("a3", g.seasonShown(GuideView.Released, null, null)?.id)
    }

    @Test
    fun theSelectedSeasonWinsWhileItIsInTheView() {
        val g = guide()
        assertEquals("a2", g.seasonShown(GuideView.Released, "a2", null)?.id)
        // the id of the other grouping is not a season of this one: the page's own
        assertEquals("a1", g.seasonShown(GuideView.Released, "t1", null)?.id)
        assertEquals("t1", g.seasonShown(GuideView.Tmdb, "t1", null)?.id)
    }

    @Test
    fun switchingTheViewKeepsThePlaceOnTheSameEpisode() {
        val g = guide()
        val released = requireNotNull(g.released)
        // from the anime's second season (TMDB episodes 3-5) to TMDB's season 1
        assertEquals("t1", g.seasonKeeping(released[1], GuideView.Tmdb))
        // and back from TMDB's season 1 (it starts with 1×1) to the anime's first season
        assertEquals("a1", g.seasonKeeping(g.seasons[1], GuideView.Released))
        // the specials stay the specials
        assertEquals("t0", g.seasonKeeping(g.seasons[0], GuideView.Released))
        assertNull(g.seasonKeeping(null, GuideView.Tmdb))
    }

    @Test
    fun theViewIsRememberedPerTitleAndTheDefaultIsTheReleasesOne() {
        val memory = MemoryEpisodeViewMemory()
        assertEquals(GuideView.Released, memory.get(Kind.SERIES, 85937))
        memory.set(Kind.SERIES, 85937, GuideView.Tmdb)
        assertEquals(GuideView.Tmdb, memory.get(Kind.SERIES, 85937))
        assertEquals(GuideView.Released, memory.get(Kind.SERIES, 1))
        assertEquals(GuideView.Released, memory.get(Kind.MOVIE, 85937))
        memory.set(Kind.SERIES, 85937, GuideView.Released)
        assertEquals(GuideView.Released, memory.get(Kind.SERIES, 85937))
        assertEquals(GuideView.Released, GuideView.of(null))
        assertEquals(GuideView.Released, GuideView.of("anything"))
        assertEquals(GuideView.Tmdb, GuideView.of(GuideView.Tmdb.key))
    }
}
