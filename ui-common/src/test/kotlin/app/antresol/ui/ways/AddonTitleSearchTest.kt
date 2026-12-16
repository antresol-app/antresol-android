package app.antresol.ui.ways

import app.antresol.core.model.AddonSearch
import app.antresol.core.model.AppInfo
import app.antresol.core.model.RunRequest
import app.antresol.core.model.RunResult
import app.antresol.core.model.SearchCard
import app.antresol.core.model.StepRequest
import app.antresol.core.model.WayCancelRequest
import app.antresol.core.model.WaySearchResults
import app.antresol.core.model.WayStateResponse
import app.antresol.core.model.WayStep
import app.antresol.core.model.WayTitle
import app.antresol.core.ways.AddonWays
import app.antresol.core.ways.WaysApi
import app.antresol.core.ways.WaysSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AddonTitleSearchTest {
    /** Each addon answers when its gate opens, with the titles put in [found] (none: an empty answer); a gate failed with an error answers with it. */
    private class Addons : WaysApi {
        val gates = HashMap<String, CompletableDeferred<Unit>>()
        val found = HashMap<String, List<WayTitle>>()
        val asked = ArrayList<String>()
        val cards = HashMap<String, List<SearchCard>>()

        fun gate(addon: String) = gates.getOrPut(addon) { CompletableDeferred() }

        override suspend fun search(addonId: String, query: String, kind: String?): WaySearchResults {
            asked += if (kind == null) "$addonId $query" else "$addonId $query kind=$kind"
            gate(addonId).await()
            return WaySearchResults(found[addonId].orEmpty(), cards[addonId].orEmpty())
        }

        override suspend fun addons(): List<String> = error("not used")
        override suspend fun info(addonId: String): AppInfo = error("not used")
        override suspend fun step(addonId: String, request: StepRequest): WayStep = error("not used")
        override suspend fun run(addonId: String, request: RunRequest): RunResult = error("not used")
        override suspend fun state(addonId: String, kind: String, tmdbId: Long, season: Int?): WayStateResponse = error("not used")
        override suspend fun cancel(addonId: String, request: WayCancelRequest): RunResult = error("not used")
    }

    private fun title(id: Long, name: String) = WayTitle(kind = "movie", tmdbId = id, title = name)

    private val ways = AddonWays(emptyList(), listOf(AddonSearch("alpha", "Alpha"), AddonSearch("beta", "Beta")))
    private val source = object : WaysSource {
        override suspend fun get() = ways
        override fun invalidate() {}
    }

    private fun card(ref: String) = SearchCard(ref = ref, way = "fetch", label = "Download", title = "Clip $ref")

    private fun TestScope.search(api: WaysApi, source: WaysSource?, withCards: Boolean = false) =
        AddonTitleSearch(api, source, this, withCards)

    /** Both addons answer at once: alpha a title and a card, beta only a card. */
    private fun answeringWithCards() = Addons().apply {
        found["alpha"] = listOf(title(1, "One"))
        cards["alpha"] = listOf(card("a"))
        cards["beta"] = listOf(card("b"))
        gate("alpha").complete(Unit)
        gate("beta").complete(Unit)
    }

    @Test
    fun cardsAreKeptOnlyWhenAskedFor() = runTest(StandardTestDispatcher()) {
        val without = search(answeringWithCards(), source)
        without.start("https://example.com/v", debounceMs = 0)
        runCurrent()
        // A page that shows no cards (a TV) gets the titles alone, and no section for cards only.
        assertEquals(listOf("alpha"), without.sections.map { it.addonId })
        assertTrue(without.sections.single().cards.isEmpty())

        val with = search(answeringWithCards(), source, withCards = true)
        with.start("https://example.com/v", debounceMs = 0)
        runCurrent()
        assertEquals(listOf("alpha", "beta"), with.sections.map { it.addonId })
        assertEquals(listOf(listOf("a"), listOf("b")), with.sections.map { section -> section.cards.map { it.ref } })
    }

    @Test
    fun anotherQueryDropsTheCardsAtOnce() = runTest(StandardTestDispatcher()) {
        val search = search(answeringWithCards(), source, withCards = true)
        search.start("https://example.com/1", debounceMs = 0)
        runCurrent()
        assertEquals(2, search.sections.size)
        // The same text again (a retry) leaves them until the new answers.
        search.start("https://example.com/1", debounceMs = 300)
        assertEquals(2, search.sections.size)
        assertEquals(1, search.sections.first().cards.size)
        // Another text: the old text's cards go before anything is asked; titles stay as they did.
        search.start("https://example.com/2", debounceMs = 300)
        assertEquals(listOf("alpha"), search.sections.map { it.addonId })
        assertTrue(search.sections.single().cards.isEmpty())
        assertEquals(1, search.sections.single().titles.size)
        advanceTimeBy(301)
        runCurrent()
        assertEquals(2, search.sections.size)
    }

    @Test
    fun aSearchStartedBeforeTheAddonsAreKnownWaitsForThem() = runTest(StandardTestDispatcher()) {
        val known = CompletableDeferred<Unit>()
        val late = object : WaysSource {
            override suspend fun get(): AddonWays {
                known.await()
                return ways
            }

            override fun invalidate() {}
        }
        val api = answeringWithCards()
        val search = search(api, late, withCards = true)
        search.start("https://example.com/v", debounceMs = 300)
        advanceTimeBy(40_000)
        runCurrent()
        assertTrue(search.searching)
        assertTrue(api.asked.isEmpty())
        known.complete(Unit)
        runCurrent()
        assertEquals(listOf("a"), search.sections.first().cards.map { it.ref })
        assertFalse(search.searching)
    }

    @Test
    fun searchingLastsUntilEveryAddonAnsweredAndTheAnswersCameInOrder() = runTest(StandardTestDispatcher()) {
        val api = Addons().apply {
            found["alpha"] = listOf(title(1, "One"))
            found["beta"] = listOf(title(2, "Two"))
        }
        val search = search(api, source)
        search.start("on", debounceMs = 300)
        assertTrue("busy from the moment it is asked for", search.searching)
        advanceTimeBy(299)
        runCurrent()
        assertTrue(api.asked.isEmpty())

        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("alpha on", "beta on"), api.asked)
        assertTrue(search.searching)
        assertTrue(search.sections.isEmpty())

        // beta first: its section still stands after alpha's, as the addons are ordered.
        api.gate("beta").complete(Unit)
        runCurrent()
        assertEquals(listOf("beta"), search.sections.map { it.addonId })
        assertTrue("alpha is still looking", search.searching)
        api.gate("alpha").complete(Unit)
        runCurrent()
        assertEquals(listOf("alpha", "beta"), search.sections.map { it.addonId })
        assertFalse(search.searching)
    }

    @Test
    fun addonsThatFindNothingEndTheSearchWithoutASection() = runTest(StandardTestDispatcher()) {
        val api = Addons()
        val search = search(api, source)
        search.start("zzz", debounceMs = 0)
        runCurrent()
        assertTrue(search.searching)
        api.gate("alpha").complete(Unit)
        api.gate("beta").complete(Unit)
        runCurrent()
        assertTrue(search.sections.isEmpty())
        assertFalse(search.searching)
    }

    @Test
    fun aNewerSearchReplacesTheRunningOneAndKeepsTheBusyFlagUntilItIsDone() = runTest(StandardTestDispatcher()) {
        val api = Addons().apply {
            found["alpha"] = listOf(title(1, "One"))
            found["beta"] = listOf(title(2, "Two"))
        }
        val search = search(api, source)
        search.start("o", debounceMs = 0)
        runCurrent()
        search.start("on", debounceMs = 0)
        runCurrent()
        // The first search was cancelled: finishing it did not end the busy state of the second.
        assertTrue(search.searching)
        api.gate("alpha").complete(Unit)
        runCurrent()
        assertTrue("beta has not answered the newer search", search.searching)
        api.gate("beta").complete(Unit)
        runCurrent()
        assertFalse(search.searching)
        assertEquals(listOf("alpha o", "beta o", "alpha on", "beta on"), api.asked)
        assertEquals(listOf("alpha", "beta"), search.sections.map { it.addonId })
    }

    @Test
    fun clearingStopsTheSearchAndForgetsWhatWasFound() = runTest(StandardTestDispatcher()) {
        val api = Addons().apply { found["alpha"] = listOf(title(1, "One")) }
        val search = search(api, source)
        search.start("on", debounceMs = 0)
        runCurrent()
        api.gate("alpha").complete(Unit)
        runCurrent()
        assertEquals(1, search.sections.size)
        search.start("one", debounceMs = 0)
        runCurrent()
        search.clear()
        runCurrent()
        assertFalse(search.searching)
        assertTrue(search.sections.isEmpty())
    }

    @Test
    fun withoutAddonsNothingIsSearchedAndNothingIsBusy() = runTest(StandardTestDispatcher()) {
        val api = Addons()
        val search = search(api, null)
        search.start("on", debounceMs = 0)
        runCurrent()
        assertFalse(search.searching)
        assertTrue(api.asked.isEmpty())
    }

    @Test
    fun aSourceThatCannotAnswerLeavesTheSearchEmptyAndIdle() = runTest(StandardTestDispatcher()) {
        val broken = object : WaysSource {
            override suspend fun get(): AddonWays = throw IOException("offline")
            override fun invalidate() {}
        }
        val search = search(Addons(), broken)
        search.start("on", debounceMs = 0)
        runCurrent()
        assertFalse(search.searching)
        assertTrue(search.sections.isEmpty())
    }

    @Test
    fun theKindGoesToEveryAddon() = runTest(StandardTestDispatcher()) {
        val api = answeringWithCards()
        val search = search(api, source, withCards = true)
        search.start("crime", "book,audiobook", debounceMs = 0)
        runCurrent()
        assertEquals(listOf("alpha crime kind=book,audiobook", "beta crime kind=book,audiobook"), api.asked.sorted())
    }

    @Test
    fun anotherKindForTheSameTextDropsTheCardsAtOnceAndAsksAgain() = runTest(StandardTestDispatcher()) {
        val api = answeringWithCards()
        val search = search(api, source, withCards = true)
        search.start("crime", null, debounceMs = 0)
        runCurrent()
        assertEquals(listOf(listOf("a"), listOf("b")), search.sections.map { section -> section.cards.map { it.ref } })

        search.start("crime", "music", debounceMs = 300)
        // Before the new answer: the cards were an offer for the other kind, the titles stay.
        assertEquals(listOf("alpha"), search.sections.map { it.addonId })
        assertTrue(search.sections.single().cards.isEmpty())
        advanceTimeBy(301)
        runCurrent()
        assertTrue(api.asked.contains("alpha crime kind=music"))
        assertTrue(api.asked.contains("beta crime kind=music"))
    }

    @Test
    fun theSameTextAndKindKeepTheCardsUntilTheNewAnswer() = runTest(StandardTestDispatcher()) {
        val search = search(answeringWithCards(), source, withCards = true)
        search.start("crime", "music", debounceMs = 0)
        runCurrent()
        search.start("crime", "music", debounceMs = 300)
        assertEquals(listOf(listOf("a"), listOf("b")), search.sections.map { section -> section.cards.map { it.ref } })
    }
}
