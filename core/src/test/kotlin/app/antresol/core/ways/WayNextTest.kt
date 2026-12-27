package app.antresol.core.ways

import app.antresol.core.model.GuideEntry
import app.antresol.core.model.InputTitle
import app.antresol.core.model.RunResult
import app.antresol.core.model.WayPlay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WayNextTest {
    private val today = LocalDate.of(2026, 12, 16)
    private val series = WayTarget("series", 86831, inLibrary = false, title = "Anthology", poster = "/p", backdrop = "/b")
    private val watch = way("watch", episodes = true)

    private fun ep(season: Int, number: Int, air: String = "2019-03-15", name: String = "E$number") =
        GuideEntry(season = season, number = number, name = name, airDate = air)

    @Test
    fun theNextEpisodeOfTheSeason() {
        val guide = listOf(ep(1, 2), ep(1, 1), ep(1, 3))
        assertEquals(ep(1, 2), WayNext.after(guide, 1, 1, today))
    }

    @Test
    fun theLastOfASeasonGoesOnToTheNextSeasonAndSkipsSpecials() {
        val guide = listOf(ep(0, 1), ep(1, 1), ep(1, 2), ep(2, 1))
        assertEquals(ep(2, 1), WayNext.after(guide, 1, 2, today))
    }

    @Test
    fun nothingAfterTheLastOrBeforeItAirs() {
        val guide = listOf(ep(1, 1), ep(1, 2, air = "2027-01-01"), ep(1, 3, air = ""))
        assertNull(WayNext.after(guide, 1, 1, today))
        assertNull(WayNext.after(listOf(ep(1, 1), ep(1, 2, air = "")), 1, 1, today))
        assertNull(WayNext.after(listOf(ep(1, 1)), 1, 1, today))
        assertEquals(ep(1, 2, air = "2026-12-16"), WayNext.after(listOf(ep(1, 1), ep(1, 2, air = "2026-12-16")), 1, 1, today))
    }

    @Test
    fun theEpisodeOfTheCallElseOfItsInput() {
        assertEquals(1 to 3, WayNext.episodeOf(WayCall(watch, series, season = 1, episode = 3)))
        // The season and the episode were picked in the addon's own steps: the core's input names them.
        val input = InputTitle(kind = "series", tmdbId = 86831, season = 1, episode = 2)
        assertEquals(1 to 2, WayNext.episodeOf(WayCall(watch, series), input))
        assertEquals(1 to 3, WayNext.episodeOf(WayCall(watch, series, season = 1, episode = 3), input))
        assertNull(WayNext.episodeOf(WayCall(watch, series)))
        assertNull(WayNext.episodeOf(WayCall(watch, series), input.copy(tmdbId = 1)))
        assertNull(WayNext.episodeOf(WayCall(watch, series), input.copy(episode = 0)))
        assertNull(WayNext.episodeOf(WayCall(watch, series), input.copy(kind = "movie")))
        assertNull(WayNext.episodeOf(WayCall(watch, series.copy(kind = "movie"), season = 1, episode = 1)))
    }

    @Test
    fun theNextCallStartsFromTheBeginning() {
        val call = WayCall(watch, series, season = 1, episode = 1, startSec = 812.0, byHand = true, voices = listOf("One"))
        val next = WayNext.callFor(call, ep(1, 2))
        // the next episode's voice is nobody's pick
        assertFalse(next.byHand)
        assertEquals(emptyList<String>(), next.voices)
        assertEquals(1, next.season)
        assertEquals(2, next.episode)
        assertNull(next.startSec)
        assertEquals(2, next.display.episode)
        assertEquals("Anthology", next.display.title)
    }

    @Test
    fun aQuickRunOfTheNextEpisode() = runTest {
        val api = FakeWaysApi().apply { runs = { RunResult(input = "in-2") } }
        val call = WayCall(watch, series, season = 1, episode = 2)
        val played = WayNext.run(api, call, maxHeight = 1080) as WayPlayback.Input
        assertEquals("in-2", played.id)
        assertEquals(call, played.call)
        val request = api.runRequests.single()
        assertEquals(true, request.quick)
        assertNull(request.ref)
        assertEquals(1, request.season)
        assertEquals(2, request.episode)
        assertEquals(1080, request.maxHeight)
        assertNull(request.startSec)
    }

    @Test
    fun aStreamTheAddonServesItself() = runTest {
        val api = FakeWaysApi().apply { runs = { RunResult(play = WayPlay(url = "/x/s", durationMs = 1000)) } }
        val played = WayNext.run(api, WayCall(watch, series, season = 1, episode = 2), maxHeight = null) as WayPlayback.Direct
        assertEquals("alpha", played.addonId)
        assertEquals("/x/s", played.play.url)
    }

    @Test
    fun aPickOrADoneIsNothingToPlay() = runTest {
        val api = FakeWaysApi().apply { runs = { RunResult(pick = true) } }
        assertNull(WayNext.run(api, WayCall(watch, series, season = 1, episode = 2), maxHeight = null))
        api.runs = { RunResult(done = "queued") }
        assertNull(WayNext.run(api, WayCall(watch, series, season = 1, episode = 2), maxHeight = null))
    }
}
