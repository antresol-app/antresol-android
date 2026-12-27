package app.antresol.core.ways

import app.antresol.core.api.ApiException
import app.antresol.core.library.EpisodeGuide
import app.antresol.core.library.EpisodeState
import app.antresol.core.library.GuideEpisode
import app.antresol.core.library.GuideSeason
import app.antresol.core.model.AddonWay
import app.antresol.core.model.OfferCaps
import app.antresol.core.model.OfferStart
import app.antresol.core.model.OfferChoice
import app.antresol.core.model.OffersRequest
import app.antresol.core.model.OffersResponse
import app.antresol.core.model.RankedOffer
import app.antresol.core.model.RunResult
import app.antresol.core.model.SeasonCount
import app.antresol.core.model.TitleInfo
import app.antresol.core.model.VoiceHabit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** A scripted [OffersApi]: every ask recorded with the time it went out. */
private class FakeOffersApi(private val now: () -> Long) : OffersApi {
    override var owner: String = "server token"

    /** By the ask's number. */
    var answers: (Int) -> OffersResponse = { OffersResponse() }
    var failure: Exception? = null
    var answerAfterMs = 0L
    var inContinue = false
    var continueAfterMs = 0L
    val asks = mutableListOf<Pair<Long, OffersRequest>>()
    var continueAsks = 0

    override suspend fun offers(kind: String, tmdbId: Long, request: OffersRequest): OffersResponse {
        val number = asks.size
        asks += now() to request
        if (answerAfterMs > 0) delay(answerAfterMs)
        failure?.let { throw it }
        return answers(number)
    }

    override suspend fun inContinue(kind: String, tmdbId: Long): Boolean {
        continueAsks++
        if (continueAfterMs > 0) delay(continueAfterMs)
        return inContinue
    }
}

private fun offer(ref: String, resolution: Int = 1080, voice: String = "Dub $ref", way: String = "watch", addon: String = "alpha", start: String = "now", hdr: Boolean = false) =
    RankedOffer(addonId = addon, label = "Source", way = way, ref = ref, resolution = resolution, voice = voice, start = start, hdr = hdr)

private fun answer(vararg offers: RankedOffer, more: Boolean = false) = OffersResponse(offers.toList(), more)

/** An offer in the habit's voice that plays while it is fetched, and a stream in another one. */
private val live = offer("live", voice = "Habit", start = "prepare").copy(live = true, habit = true)
private val online = offer("stream", voice = "Other", addon = "beta")

@OptIn(ExperimentalCoroutinesApi::class)
class BestOfferTest {
    private val movie = WayTarget("movie", 603, inLibrary = false, title = "The Matrix")
    private val watch = way("watch", episodes = true)

    private class Page(
        val api: FakeOffersApi,
        val runs: FakeWaysApi,
        val ways: WaysController,
        val best: BestOffer,
        val defaults: WayDefaults,
    ) {
        var todays = 0
        val press = { best.press { todays++ } }
        val refs get() = runs.runRequests.map { it.ref }
    }

    private fun TestScope.page(
        vararg offered: AddonWay = arrayOf(watch),
        cache: OfferCache? = null,
        defaults: WayDefaults = MemoryWayDefaults(),
        subject: OfferSubject? = OfferSubject(movie),
        setUp: (FakeOffersApi, FakeWaysApi) -> Unit = { _, _ -> },
    ): Page {
        val now = { testScheduler.currentTime }
        val api = FakeOffersApi(now)
        val runs = FakeWaysApi().apply { this.runs = { RunResult(input = "in-1") } }
        setUp(api, runs)
        val ways = WaysController(runs, FakeSource(AddonWays(offered.toList(), emptyList())), backgroundScope, defaults = defaults)
        ways.attach(subject?.target ?: movie)
        val best = BestOffer(api, ways, backgroundScope, caps = { OfferCaps(videoCodecs = listOf("h264")) }, cache = cache ?: OfferCache(now), clock = now)
        best.attach(subject)
        runCurrent()
        return Page(api, runs, ways, best, defaults)
    }

    private fun TestScope.after(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun asksAfter800msAndAgainEvery1500msWhileThereIsMoreForAtMost20s() = runTest {
        val p = page { api, _ -> api.answers = { answer(offer("a"), more = true) } }
        after(799)
        assertEquals(0, p.api.asks.size)
        after(1)
        assertEquals(listOf(800L), p.api.asks.map { it.first })
        after(60_000)
        val times = p.api.asks.map { it.first }
        assertEquals(listOf(800L, 2300L, 3800L), times.take(3))
        assertTrue("the last ask is within 20 s of the first: $times", times.last() - times.first() <= 20_000)
        assertEquals(14, times.size)
    }

    @Test
    fun aFinalAnswerIsAskedOnce() = runTest {
        val p = page { api, _ -> api.answers = { answer(offer("a")) } }
        after(30_000)
        assertEquals(1, p.api.asks.size)
        assertEquals(OfferCaps(videoCodecs = listOf("h264")), p.api.asks.single().second.caps)
        assertNull(p.api.asks.single().second.season)
    }

    @Test
    fun asksOnlyWhileThePageIsShown() = runTest {
        val p = page { api, _ -> api.answers = { answer(offer("a"), more = true) } }
        after(2_300)
        assertEquals(2, p.api.asks.size)
        p.best.pause()
        after(60_000)
        assertEquals(2, p.api.asks.size)
        p.best.resume()
        runCurrent()
        assertEquals(3, p.api.asks.size)
        after(60_000)
        // the time spent before the pause counts
        assertTrue("${p.api.asks.size}", p.api.asks.size in 13..15)
    }

    @Test
    fun anAnswerIsKeptFiveMinutes() = runTest {
        val cache = OfferCache { testScheduler.currentTime }
        val first = page(cache = cache) { api, _ -> api.answers = { answer(offer("a")) } }
        after(1_000)
        assertEquals(1, first.api.asks.size)
        val again = page(cache = cache) { api, _ -> api.answers = { answer(offer("b")) } }
        assertEquals("a", again.best.state.value.shown?.offer?.ref)
        after(2_000)
        assertEquals(0, again.api.asks.size)
        after(OfferCache.KEEP_MS)
        val later = page(cache = cache) { api, _ -> api.answers = { answer(offer("b")) } }
        after(1_000)
        assertEquals("b", later.best.state.value.shown?.offer?.ref)
        assertEquals(1, later.api.asks.size)
    }

    @Test
    fun playStartsTheBestOfferAsTheServerRankedIt() = runTest {
        val p = page { api, _ -> api.answers = { answer(offer("best", 2160, hdr = true), offer("second")) } }
        after(1_000)
        assertEquals("best", p.best.state.value.shown?.offer?.ref)
        p.press()
        runCurrent()
        val request = p.runs.runRequests.single()
        assertEquals("best", request.ref)
        assertEquals("watch", request.way)
        assertNull(request.quick)
        assertNull(request.season)
        assertEquals("in-1", ((p.ways.outcomes.first() as WayOutcome.Play).playback as WayPlayback.Input).id)
        assertEquals(0, p.todays)
        // Play's own start is not a choice by hand.
        assertNull(p.defaults.get("movie", 603))
        assertNull(p.defaults.offer("movie", 603))
    }

    @Test
    fun offersOfWaysNotOfferedHereAreLeftOutAndRowsThatReadTheSameAreOne() = runTest {
        val twins = (1..9).map { offer("r$it", voice = "Voice $it") }.toTypedArray()
        val p = page { api, _ ->
            api.answers = { answer(offer("x", way = "gone"), offer("y", addon = "beta"), offer("a", voice = "Same"), offer("b", voice = "Same"), *twins) }
        }
        after(1_000)
        val rows = p.best.state.value.rows
        assertEquals(listOf("a", "r1", "r2", "r3", "r4", "r5"), rows.map { it.offer.ref })
        assertEquals("a", p.best.state.value.shown?.offer?.ref)
    }

    @Test
    fun aPressBeforeTheAnswerWaitsAndStartsWhatComes() = runTest {
        val p = page { api, _ ->
            api.answers = { answer(offer("a")) }
            api.answerAfterMs = 1_000
        }
        p.press()
        runCurrent()
        // asked at once, not after the page's 0.8 s
        assertEquals(listOf(0L), p.api.asks.map { it.first })
        assertTrue(p.best.state.value.waiting)
        assertTrue(p.runs.runRequests.isEmpty())
        after(1_000)
        assertFalse(p.best.state.value.waiting)
        assertEquals(listOf("a"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun aServerThatNeverAnswersEndsInTheUsualRunAfter20s() = runTest {
        val p = page { api, _ -> api.answerAfterMs = 60_000 }
        p.press()
        after(2_499)
        assertFalse(p.best.state.value.searching)
        after(1)
        assertTrue(p.best.state.value.searching)
        after(17_499)
        assertEquals(0, p.todays)
        after(1)
        assertEquals(1, p.todays)
        assertFalse(p.best.state.value.waiting)
        assertFalse(p.best.state.value.searching)
        after(60_000)
        assertEquals("the late answer starts nothing", 1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun aStreamThatComesLateIsPlayedNotTheFetchKnownSoFar() = runTest {
        val slow = offer("slow").copy(start = OfferStart.PREPARE)
        val p = page { api, _ -> api.answers = { if (api.asks.size < 5) answer(slow, more = true) else answer(offer("late"), slow) } }
        p.press()
        after(4_000)
        assertTrue(p.runs.runRequests.isEmpty())
        after(4_000)
        assertEquals(listOf("late"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun leavingThePageDropsAPressThatWaits() = runTest {
        val p = page { api, _ -> api.answerAfterMs = 10_000 }
        p.press()
        after(100)
        p.best.pause()
        after(5_000)
        assertEquals(0, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun theStreamsAreTriedOneAfterAnotherFourAtMostThenAsWithoutOffers() = runTest {
        val p = page { api, runs ->
            api.answers = { answer(offer("a"), offer("b"), offer("c"), offer("d"), offer("e")) }
            runs.runFailure = ApiException(502, "no")
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(listOf("a", "b", "c", "d"), p.refs)
        assertEquals(1, p.todays)
        assertNull(p.ways.busy.value)
    }

    @Test
    fun theNextStreamIsOfAnAddonThatHasNotFailedWhenItHasOneAsGood() = runTest {
        val p = page(watch, way("watch", addon = "beta", episodes = true)) { api, runs ->
            api.answers = {
                answer(offer("a1", 2160), offer("a2", 2160), offer("b-low", 720, addon = "beta"), offer("b1", 2160, addon = "beta"))
            }
            runs.runFailure = ApiException(502, "no")
        }
        after(1_000)
        p.press()
        runCurrent()
        // beta's 4K goes before alpha's second; then the best left, whoever failed
        assertEquals(listOf("a1", "b1", "a2", "b-low"), p.refs)
    }

    @Test
    fun theNextOfferPlaysWhenTheFirstDoesNot() = runTest {
        val p = page { api, runs ->
            api.answers = { answer(offer("a"), offer("b")) }
            runs.runs = { if (it.ref == "a") RunResult(pick = true) else RunResult(input = "in-2") }
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(listOf("a", "b"), p.refs)
        assertEquals(0, p.todays)
        assertEquals("in-2", ((p.ways.outcomes.first() as WayOutcome.Play).playback as WayPlayback.Input).id)
    }

    @Test
    fun aFetchNeverStartsInThePlaceOfWhatFailed() = runTest {
        val p = page { api, runs ->
            api.answers = { answer(offer("a"), offer("fetch", start = "prepare"), offer("c")) }
            runs.runFailure = ApiException(502, "no")
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(listOf("a", "c"), p.refs)
        assertEquals(1, p.todays)
    }

    @Test
    fun whenAllStreamsFailAndTodayWouldFetchTheFailureIsSaidInstead() = runTest {
        val first = ApiException(502, "first")
        val p = page(watch, way("watch", addon = "beta", episodes = true)) { api, runs ->
            api.answers = { answer(offer("a", addon = "beta"), offer("fetch", start = "prepare")) }
            runs.runFailure = first
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals("a fetch does not start after a stream failed", listOf("a"), p.refs)
        assertEquals("alpha's run, the first way, could only fetch", 0, p.todays)
        assertEquals(WayOutcome.Failed(first), p.ways.outcomes.first())
    }

    @Test
    fun aBegunTitleTakesAStreamWhenTodaysRunCouldOnlyFetch() = runTest {
        val p = page(watch, way("watch", addon = "beta", episodes = true)) { api, _ ->
            api.answers = { answer(offer("fetch", start = "prepare"), offer("stream", addon = "beta")) }
            api.inContinue = true
        }
        after(1_000)
        assertEquals("stream", p.best.state.value.shown?.offer?.ref)
        p.press()
        runCurrent()
        assertEquals(listOf("stream"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun aBegunTitleWithNothingThatStreamsGoesOnAsBefore() = runTest {
        val p = page { api, _ ->
            api.answers = { answer(offer("fetch", start = "prepare")) }
            api.inContinue = true
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun aWayChosenByHandThatFetchesIsStillTodaysRun() = runTest {
        val defaults = MemoryWayDefaults().apply { set("movie", 603, "alpha/watch") }
        val p = page(watch, way("watch", addon = "beta", episodes = true), defaults = defaults) { api, _ ->
            api.answers = { answer(offer("fetch", start = "prepare"), offer("stream", addon = "beta")) }
            api.inContinue = true
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun aRowPickedByHandThatFailsSaysSoAndNothingElsePlays() = runTest {
        val failure = ApiException(502, "no")
        val p = page { api, runs ->
            api.answers = { answer(offer("a"), offer("b"), offer("c")) }
            runs.runFailure = failure
        }
        after(1_000)
        var todays = 0
        p.best.pick(p.best.state.value.rows[1]) { todays++ }
        runCurrent()
        assertEquals(listOf("b"), p.refs)
        assertEquals(0, todays)
        assertEquals(WayOutcome.Failed(failure), p.ways.outcomes.first())
        assertNull(p.ways.busy.value)
    }

    @Test
    fun aRowPickedByHandTheAddonCannotPlayByItsRefDoesAsWithoutOffers() = runTest {
        val p = page { api, runs ->
            api.answers = { answer(offer("a")) }
            runs.runs = { RunResult(pick = true) }
        }
        after(1_000)
        var todays = 0
        p.best.pick(p.best.state.value.rows[0]) { todays++ }
        runCurrent()
        assertEquals(1, todays)
    }

    @Test
    fun whatPlaysSaysWhetherItWasPickedByHandAndFromWhichVoices() = runTest {
        val p = page { api, _ -> api.answers = { answer(offer("a", voice = "One"), offer("b", voice = "Two"), offer("c", voice = "")) } }
        after(1_000)
        p.press()
        runCurrent()
        val auto = (p.ways.outcomes.first() as WayOutcome.Play).playback.call!!
        assertFalse(auto.byHand)
        assertEquals(listOf("One", "Two"), auto.voices)
        p.best.pick(p.best.state.value.rows[1]) { }
        runCurrent()
        val picked = (p.ways.outcomes.first() as WayOutcome.Play).playback.call!!
        assertTrue(picked.byHand)
        assertEquals(listOf("One", "Two"), picked.voices)
    }

    @Test
    fun aRowPickedByHandIsTheTitlesChoiceFromThenOn() = runTest {
        val defaults = MemoryWayDefaults()
        val p = page(defaults = defaults) { api, _ -> api.answers = { answer(offer("a", voice = "Dub"), offer("b", 720, voice = "Original")) } }
        after(1_000)
        p.best.pick(p.best.state.value.rows[1]) { }
        runCurrent()
        assertEquals(listOf("b"), p.refs)
        assertEquals(OfferChoice("alpha", "watch", "Original", 720, ""), defaults.offer("movie", 603))
        assertEquals("alpha/watch", defaults.get("movie", 603))
        assertEquals("b", p.best.state.value.shown?.offer?.ref)

        // Later the server ranks another first, and the choice's ref is another one: it is found by what it is.
        val later = page(defaults = defaults, cache = OfferCache()) { api, _ ->
            api.answers = { answer(offer("new", 2160, voice = "Dub"), offer("b2", 720, voice = "Original")) }
        }
        after(1_000)
        assertEquals("b2", later.best.state.value.shown?.offer?.ref)
        later.press()
        runCurrent()
        assertEquals(listOf("b2"), later.refs)
    }

    @Test
    fun aChosenOfferThatIsNotThereAnyMorePlaysAsWithoutOffers() = runTest {
        val defaults = MemoryWayDefaults().apply { setOffer("movie", 603, "alpha/watch", OfferChoice("alpha", "watch", "Gone", 720, "")) }
        val p = page(defaults = defaults) { api, _ -> api.answers = { answer(offer("a")) } }
        after(1_000)
        assertNull(p.best.state.value.shown)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
    }

    @Test
    fun aWayChosenByHandWinsOverTheRanking() = runTest {
        val defaults = MemoryWayDefaults().apply { set("movie", 603, "alpha/watch") }
        val p = page(defaults = defaults) { api, _ -> api.answers = { answer(offer("a")) } }
        after(1_000)
        assertNull("no second line for it", p.best.state.value.shown)
        assertEquals("the list is there", 1, p.best.state.value.rows.size)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun aWayNoAddonHasAnyMoreIsNoChoice() = runTest {
        val defaults = MemoryWayDefaults().apply { set("movie", 603, "beta/watch") }
        val p = page(defaults = defaults) { api, _ -> api.answers = { answer(offer("a")) } }
        after(1_000)
        assertEquals("a", p.best.state.value.shown?.offer?.ref)
    }

    @Test
    fun aTitleInProgressGoesOnAsBefore() = runTest {
        val p = page { api, _ ->
            api.answers = { answer(offer("a")) }
            api.inContinue = true
        }
        after(1_000)
        assertNull(p.best.state.value.shown)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun aSeriesSeenByTheGuideGoesOnAsBeforeWithoutAskingHome() = runTest {
        val series = WayTarget("series", 1399, inLibrary = false)
        val p = page(subject = OfferSubject(series, 1, 1, seen = true)) { api, _ -> api.answers = { answer(offer("a")) } }
        after(1_000)
        assertNull(p.best.state.value.shown)
        assertEquals(0, p.api.continueAsks)
        assertEquals(1, p.api.asks.single().second.season)
        assertEquals(1, p.api.asks.single().second.episode)
    }

    @Test
    fun anOfferOfAnEpisodeRunsThatEpisode() = runTest {
        val series = WayTarget("series", 1399, inLibrary = false)
        val p = page(subject = OfferSubject(series, 1, 2)) { api, _ -> api.answers = { answer(offer("a")) } }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(1, p.runs.runRequests.single().season)
        assertEquals(2, p.runs.runRequests.single().episode)
    }

    @Test
    fun aPressWaitsForHomeToSayWhetherTheTitleIsInProgress() = runTest {
        val p = page { api, _ ->
            api.answers = { answer(offer("a")) }
            api.continueAfterMs = 1_500
            api.inContinue = true
        }
        after(900)
        p.press()
        runCurrent()
        assertTrue(p.best.state.value.waiting)
        after(700)
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun anOlderServerChangesNothing() = runTest {
        for (status in listOf(404, 405)) {
            val p = page { api, _ -> api.failure = ApiException(status, "not found") }
            after(5_000)
            assertEquals(1, p.api.asks.size)
            assertTrue(p.best.state.value.rows.isEmpty())
            assertNull(p.best.state.value.shown)
            p.press()
            runCurrent()
            assertEquals(1, p.todays)
            assertFalse(p.best.state.value.waiting)
        }
    }

    @Test
    fun noOffersAndNoMoreToComePlaysAtOnce() = runTest {
        val p = page()
        after(1_000)
        p.press()
        assertEquals(1, p.todays)
        assertFalse(p.best.state.value.waiting)
    }

    @Test
    fun aFetchDoesNotStartByItselfWhileAStreamMayStillCome() = runTest {
        val p = page { api, _ ->
            api.answers = { n -> if (n == 0) answer(offer("fetch", start = "prepare"), more = true) else answer(offer("stream"), offer("fetch", start = "prepare")) }
        }
        after(900)
        assertEquals("fetch", p.best.state.value.shown?.offer?.ref)
        p.press()
        runCurrent()
        assertTrue(p.best.state.value.waiting)
        after(1_500)
        assertEquals(listOf("stream"), p.refs)
    }

    @Test
    fun aPageWithoutOffersDoesNotAsk() = runTest {
        val p = page(subject = null)
        after(5_000)
        assertEquals(0, p.api.asks.size)
        p.press()
        assertEquals(1, p.todays)
    }

    @Test
    fun rowsThatComeLaterAreAddedBelow() {
        val rows = { list: List<String> -> list.map { OfferRow(offer(it, voice = it), watch) } }
        val open = rows(listOf("b", "c"))
        assertEquals(listOf("b", "c", "a"), open.addBelow(rows(listOf("a", "b", "c"))).map { it.offer.ref })
        assertEquals("never more than six", 6, open.addBelow(rows((1..9).map { "r$it" })).size)
    }

    @Test
    fun theHabitualVoiceNoOfferHasIsSaidWhenNothingMoreIsAsked() = runTest {
        val habit = VoiceHabit("Studio", here = false)
        val p = page { api, _ -> api.answers = { n -> answer(offer("a"), more = n == 0).copy(habit = habit) } }
        after(900)
        assertEquals("", p.best.state.value.lacking)
        after(1_500)
        assertEquals("Studio", p.best.state.value.lacking)
    }

    @Test
    fun aHabitualVoiceThatIsThereAndAnAnswerWithoutOneSayNothing() = runTest {
        for (habit in listOf(VoiceHabit("Studio", here = true), null)) {
            val p = page { api, _ -> api.answers = { answer(offer("a")).copy(habit = habit) } }
            after(1_000)
            assertEquals("", p.best.state.value.lacking)
        }
    }

    @Test
    fun aSeriesWatchedInIsAskedAboutTheFirstEpisodeNotWatched() {
        val target = WayTarget("series", 9, inLibrary = false)
        val guide = { watched: Int ->
            val episodes = (1..3).map {
                GuideEpisode(1, it, "", null, EpisodeState.NotDownloaded, card = null, watched = it <= watched, progress = 0.0)
            }
            EpisodeGuide(listOf(GuideSeason(1, "", null, episodes)), fromServer = true)
        }
        assertEquals(OfferSubject(target, 1, 3, seen = true), offerSubject(target, guide(2)))
        assertEquals("all watched", OfferSubject(target, 1, 1, seen = true, goesOn = false), offerSubject(target, guide(3)))
        assertEquals(OfferSubject(target, 1, 1, goesOn = false), offerSubject(target, guide(0)))
    }

    @Test
    fun aBegunSeriesWhoseEpisodeIsNotKnownKeepsTodaysRun() = runTest {
        val series = WayTarget("series", 1399, inLibrary = false)
        val p = page(watch, way("watch", addon = "beta", episodes = true), subject = OfferSubject(series, 1, 1, goesOn = false)) { api, _ ->
            api.answers = { answer(offer("fetch", start = "prepare"), offer("stream", addon = "beta")) }
            api.inContinue = true
        }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    /** Alpha offers nothing; beta's offers come in two answers while [first] fails to start. */
    private fun TestScope.lateStreams(late: Boolean = true) = page(watch, way("watch", addon = "beta", episodes = true)) { api, runs ->
        val first = offer("first", addon = "beta")
        api.answers = {
            when {
                api.asks.size < 3 -> answer(first, more = true)
                late -> answer(first, offer("late", addon = "beta"))
                else -> answer(first)
            }
        }
        runs.runs = { if (it.ref == "first") throw ApiException(502, "no") else RunResult(input = "in-1") }
    }

    @Test
    fun aStartWhoseStreamsFailedWaitsForTheNextToCome() = runTest {
        val p = lateStreams()
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(listOf("first"), p.refs)
        assertNotNull("the start is still under way", p.ways.busy.value)
        after(5_000)
        assertEquals(listOf("first", "late"), p.refs)
        assertEquals(0, p.todays)
        assertNull(p.ways.busy.value)
        assertEquals("in-1", ((p.ways.outcomes.first() as WayOutcome.Play).playback as WayPlayback.Input).id)
    }

    @Test
    fun whenNoneComesAWayThatOfferedNothingIsNotRunAndTheFailureIsSaid() = runTest {
        val p = lateStreams(late = false)
        after(1_000)
        p.press()
        after(5_000)
        assertEquals(listOf("first"), p.refs)
        assertEquals(0, p.todays)
        assertNull(p.ways.busy.value)
        assertEquals("no", (p.ways.outcomes.first() as WayOutcome.Failed).error.message)
    }

    @Test
    fun theWaitForTheNextStreamEndsAt20sFromTheFirstStart() = runTest {
        // The answer that would end the asking hangs.
        val p = page(watch, way("watch", addon = "beta", episodes = true)) { api, runs ->
            api.answers = { answer(offer("first", addon = "beta"), more = true) }
            runs.runFailure = ApiException(502, "no")
        }
        after(1_000)
        p.api.answerAfterMs = 60_000
        p.press()
        after(19_999)
        assertNotNull(p.ways.busy.value)
        after(1)
        assertNull(p.ways.busy.value)
        assertEquals(listOf("first"), p.refs)
    }

    @Test
    fun leavingThePageEndsTheWaitForTheNextStream() = runTest {
        val p = lateStreams()
        after(1_000)
        p.press()
        runCurrent()
        p.best.pause()
        runCurrent()
        assertNull(p.ways.busy.value)
        p.best.resume()
        after(30_000)
        assertEquals(listOf("first"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun aRowPickedByHandEndsTheWaitForTheNextStream() = runTest {
        val p = lateStreams()
        after(1_000)
        p.press()
        runCurrent()
        p.best.pick(p.best.state.value.rows.single().let { it.copy(offer = it.offer.copy(ref = "picked")) }) {}
        after(30_000)
        assertEquals(listOf("first", "picked"), p.refs)
    }

    @Test
    fun aBegunTitleTakesAStreamWhenTodaysWayOffersNothing() = runTest {
        val p = page(watch, way("watch", addon = "beta", episodes = true)) { api, _ ->
            api.answers = { answer(offer("stream", addon = "beta")) }
            api.inContinue = true
        }
        after(1_000)
        assertEquals("stream", p.best.state.value.shown?.offer?.ref)
        p.press()
        runCurrent()
        assertEquals(listOf("stream"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun aBegunTitleWaitsWhileTodaysWayMayStillOffer() = runTest {
        fun TestScope.begun(last: OffersResponse) = page(watch, way("watch", addon = "beta", episodes = true)) { api, _ ->
            api.answers = { if (api.asks.size < 2) answer(offer("stream", addon = "beta"), more = true) else last }
            api.inContinue = true
        }
        // its way offers a stream after all: today's run
        val own = begun(answer(offer("stream", addon = "beta"), offer("own")))
        after(1_000)
        own.press()
        runCurrent()
        assertEquals(0, own.todays)
        after(6_000)
        assertEquals(1, own.todays)
        assertTrue(own.runs.runRequests.isEmpty())

        // it offers nothing: the stream of the other way
        val none = begun(answer(offer("stream", addon = "beta")))
        after(1_000)
        none.press()
        after(6_000)
        assertEquals(listOf("stream"), none.refs)
        assertEquals(0, none.todays)
    }

    @Test
    fun aBegunTitleTakesTheStreamThereIsWhileMoreMayCome() = runTest {
        val p = page(watch, way("watch", addon = "beta", episodes = true)) { api, _ ->
            api.answers = { answer(offer("stream", addon = "beta"), more = true) }
            api.inContinue = true
        }
        after(1_000)
        p.press()
        after(2_499)
        assertTrue(p.runs.runRequests.isEmpty())
        after(1)
        assertEquals(listOf("stream"), p.refs)
        assertEquals(0, p.todays)
    }

    private fun TestScope.seriesPage(
        answers: (Int) -> OffersResponse,
        defaults: WayDefaults = MemoryWayDefaults(),
        gate: CompletableDeferred<Unit>? = null,
        subject: OfferSubject = OfferSubject(WayTarget("series", 1399, inLibrary = false), 1, 2, seen = true),
    ) = page(watch, way("watch", addon = "beta", episodes = true), defaults = defaults, subject = subject) { api, runs ->
        api.answers = answers
        runs.runGate = gate
    }

    @Test
    fun aLiveOfferInTheHabitsVoiceStartsForABegunTitleToo() = runTest {
        val p = seriesPage({ answer(live, online) })
        after(1_000)
        assertEquals("live", p.best.state.value.shown?.offer?.ref)
        p.press()
        runCurrent()
        assertEquals(listOf("live"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun aStreamInTheHabitsVoiceGoesBeforeTheLiveOffer() = runTest {
        // alpha's run could only fetch, so the begun title takes the stream; it is the habit's voice.
        val p = seriesPage({ answer(live, online.copy(habit = true)) })
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(listOf("stream"), p.refs)

        // With a today's run that streams, a stream in the habit's voice changes nothing: the live offer is not taken.
        val streaming = seriesPage({ answer(live, offer("own", voice = "Habit").copy(habit = true)) })
        after(1_000)
        streaming.press()
        runCurrent()
        assertEquals(1, streaming.todays)
        assertTrue(streaming.runs.runRequests.isEmpty())
    }

    @Test
    fun aChoiceByHandWinsOverTheLiveOffer() = runTest {
        val p = seriesPage({ answer(live, online) }, defaults = MemoryWayDefaults().apply { set("series", 1399, "alpha/watch") })
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
        assertTrue(p.runs.runRequests.isEmpty())
    }

    @Test
    fun aBegunSeriesWhoseEpisodeIsNotKnownDoesNotTakeTheLiveOffer() = runTest {
        val subject = OfferSubject(WayTarget("series", 1399, inLibrary = false), 1, 1, seen = true, goesOn = false)
        val p = seriesPage({ answer(live, online) }, subject = subject)
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(1, p.todays)
    }

    @Test
    fun aPressWaitsWhileTheHabitsVoiceMayStillCome() = runTest {
        val habit = VoiceHabit("Habit", here = true)
        val p = seriesPage({ n -> answer(*(if (n == 0) arrayOf(online) else arrayOf(live, online)), more = n == 0).copy(habit = habit) })
        after(900)
        p.press()
        runCurrent()
        assertTrue(p.best.state.value.waiting)
        after(1_500)
        assertEquals(listOf("live"), p.refs)
        assertEquals(0, p.todays)
    }

    @Test
    fun aPressOnALiveOfferWaitsForAStreamToOfferBesideIt() = runTest {
        val p = seriesPage({ n -> answer(*(if (n == 0) arrayOf(live) else arrayOf(live, online)), more = n == 0) })
        after(900)
        p.press()
        runCurrent()
        assertTrue(p.best.state.value.waiting)
        after(1_500)
        assertEquals(listOf("live"), p.refs)
        assertEquals("stream", (p.ways.outcomes.first() as WayOutcome.Play).playback.call?.instead?.ref)
    }

    @Test
    fun whileALiveStartWaitsAStreamIsOfferedAndPlayingItGivesTheStartUp() = runTest {
        val gate = CompletableDeferred<Unit>()
        val p = seriesPage({ answer(live, online) }, gate = gate)
        after(1_000)
        assertNull(p.best.state.value.instead)
        p.press()
        runCurrent()
        val instead = p.best.state.value.instead!!
        assertEquals("Other", instead.offer.voice)
        assertEquals(testScheduler.currentTime, instead.since)

        p.runs.runGate = null
        p.best.playInstead()
        runCurrent()
        assertEquals(listOf("live", "stream"), p.refs)
        assertNull(p.best.state.value.instead)
        val played = (p.ways.outcomes.first() as WayOutcome.Play).playback.call!!
        assertEquals("beta", played.way.addonId)
        assertTrue("a pick by hand", played.byHand)
        assertNull(played.instead)
        // what the given-up run answers is not wanted
        gate.complete(Unit)
        runCurrent()
        assertNull(p.ways.busy.value)
        assertEquals(2, p.runs.runRequests.size)
        assertEquals(0, p.todays)
    }

    @Test
    fun theOfferedStreamThatFailsSaysSoAndNothingElsePlays() = runTest {
        val failure = ApiException(502, "no")
        val p = seriesPage({ answer(live, online, offer("third")) }, gate = CompletableDeferred())
        after(1_000)
        p.press()
        runCurrent()
        p.runs.runGate = null
        p.runs.runFailure = failure
        p.best.playInstead()
        runCurrent()
        assertEquals(listOf("live", "stream"), p.refs)
        assertEquals(WayOutcome.Failed(failure), p.ways.outcomes.first())
        assertEquals(0, p.todays)
    }

    @Test
    fun aLiveStartWithNoStreamBesideItOffersNone() = runTest {
        val p = seriesPage({ answer(live) }, gate = CompletableDeferred())
        after(1_000)
        p.press()
        runCurrent()
        assertNotNull(p.ways.busy.value)
        assertNull(p.best.state.value.instead)
    }

    @Test
    fun aLiveStartThatFailsOutrightTriesTheStreams() = runTest {
        val p = seriesPage({ answer(live, online) })
        p.runs.runs = { if (it.ref == "live") RunResult(pick = true) else RunResult(input = "in-2") }
        after(1_000)
        p.press()
        runCurrent()
        assertEquals(listOf("live", "stream"), p.refs)
        assertNull((p.ways.outcomes.first() as WayOutcome.Play).playback.call?.instead)
    }

    @Test
    fun aSeriesAsksForItsFirstAiredEpisode() {
        val info = TitleInfo(tmdbId = 9, kind = "series", title = "Show", seasons = listOf(SeasonCount(1, 3)))
        val guide = EpisodeGuide.forTitle(info, null, LocalDate.of(2026, 12, 27))
        val target = WayTarget("series", 9, inLibrary = false)
        assertEquals(OfferSubject(target, 1, 1, goesOn = false), offerSubject(target, guide))
        assertEquals(OfferSubject(movie), offerSubject(movie, guide))
        assertNull(offerSubject(movie.copy(inLibrary = true), guide))
        assertNull(offerSubject(null, guide))
        assertNull(offerSubject(target, EpisodeGuide(emptyList(), fromServer = false)))
    }
}
