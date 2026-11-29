package app.antresol.core.ways

import app.antresol.core.api.ApiException
import app.antresol.core.model.AddonCard
import app.antresol.core.model.CardCall
import app.antresol.core.model.CardKey
import app.antresol.core.model.RunResult
import app.antresol.core.model.SearchCard
import app.antresol.core.model.StepRow
import app.antresol.core.model.WayState
import app.antresol.core.model.WayStateResponse
import app.antresol.core.model.WayStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** A scripted [CardsApi]: every call recorded. */
private class FakeCardsApi : CardsApi {
    var steps: (CardCall) -> WayStep = { call ->
        WayStep(title = "Quality", rows = listOf(StepRow(ref = "${call.ref}:1080", label = "1080p", isFinal = true)))
    }
    var runs: (CardCall) -> RunResult = { RunResult(done = "Download started") }

    /** The state answered for a card's ref. */
    val states = HashMap<String, Map<String, WayState>>()
    var stepFailure: Exception? = null
    var runFailure: Exception? = null
    var stateFailure: Exception? = null
    var cancelFailure: Exception? = null

    /** When set, a state question of this ref waits for it. */
    val stateGates = HashMap<String, CompletableDeferred<Unit>>()

    /** When set, a run or a cancel waits for it. */
    var runGate: CompletableDeferred<Unit>? = null
    var cancelGate: CompletableDeferred<Unit>? = null

    val stepCalls = CopyOnWriteArrayList<CardCall>()
    val runCalls = CopyOnWriteArrayList<CardCall>()
    val cancelCalls = CopyOnWriteArrayList<CardCall>()

    /** `addonId ref` of every state question. */
    val asked = CopyOnWriteArrayList<String>()

    override suspend fun step(addonId: String, call: CardCall): WayStep {
        stepCalls += call
        stepFailure?.let { throw it }
        return steps(call)
    }

    override suspend fun run(addonId: String, call: CardCall): RunResult {
        runCalls += call
        runGate?.await()
        runFailure?.let { throw it }
        return runs(call)
    }

    override suspend fun state(addonId: String, ref: String): WayStateResponse {
        asked += "$addonId $ref"
        val answer = states[ref].orEmpty()
        stateGates[ref]?.await()
        stateFailure?.let { throw it }
        return WayStateResponse(answer)
    }

    override suspend fun cancel(addonId: String, call: CardCall): RunResult {
        cancelCalls += call
        cancelGate?.await()
        cancelFailure?.let { throw it }
        return RunResult(done = "Cancelled")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SearchCardsControllerTest {
    private val working = WayState(active = true, fraction = 0.4, text = "Downloading 40%", cancel = true)
    private val ready = WayState(libraryItemId = 43)

    private fun card(ref: String, state: WayState? = null) =
        AddonCard("alpha", SearchCard(ref = ref, way = "fetch", label = "Download", title = "Clip $ref", state = state))

    private val idle = card("c-idle")
    private val busy = card("c-busy", working)
    private val api = FakeCardsApi().apply { states["c-busy"] = mapOf("fetch" to working) }

    private fun TestScope.controller() = SearchCardsController(api, backgroundScope, pollMs = 5_000)

    /** The outcomes so far, collected as the page would. */
    private fun TestScope.outcomes(controller: SearchCardsController): List<WayOutcome> {
        val seen = ArrayList<WayOutcome>()
        backgroundScope.launch { controller.outcomes.collect { seen += it } }
        return seen
    }

    private fun TestScope.shown(vararg cards: AddonCard): SearchCardsController = controller().also {
        it.resume()
        it.show(cards.toList())
        runCurrent()
    }

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun startAsksTheFirstStepWithTheCardsRefAndAFinalRowRuns() = runTest {
        val c = shown(idle)
        val outcomes = outcomes(c)
        c.start(idle)
        runCurrent()
        assertEquals(listOf(CardCall("fetch", "c-idle")), api.stepCalls.toList())
        val picker = c.picker.value!!
        assertEquals("Quality", picker.step?.title)
        assertEquals("fetch", picker.call.way.id)
        assertEquals("alpha", picker.call.way.addonId)
        assertEquals("Download", picker.call.way.label)
        assertTrue(picker.call.way.isKeep)

        c.choose(picker.step!!.rows.single())
        runCurrent()
        assertEquals(listOf(CardCall("fetch", "c-idle:1080")), api.runCalls.toList())
        assertNull(c.picker.value)
        assertEquals(listOf<WayOutcome>(WayOutcome.Done("Download started")), outcomes)
    }

    @Test
    fun aRefusedRunStaysInTheSheet() = runTest {
        api.runFailure = ApiException(409, "Not enough free space")
        val c = shown(idle)
        val outcomes = outcomes(c)
        c.start(idle)
        runCurrent()
        c.choose(c.picker.value!!.step!!.rows.single())
        runCurrent()
        val picker = c.picker.value!!
        assertEquals("Not enough free space", picker.error?.message)
        assertEquals(false, picker.running)
        assertTrue(outcomes.isEmpty())
        // The row can be tried again.
        api.runFailure = null
        c.choose(picker.step!!.rows.single())
        runCurrent()
        assertNull(c.picker.value)
        assertEquals(1, outcomes.size)
    }

    @Test
    fun aFailedStepStaysInTheSheet() = runTest {
        api.stepFailure = IOException("offline")
        val c = shown(idle)
        c.start(idle)
        runCurrent()
        assertEquals("offline", c.picker.value!!.error?.message)
        assertEquals(false, c.picker.value!!.loading)
    }

    @Test
    fun a404ClosesTheSheetAndSaysWhy() = runTest {
        val c = shown(idle)
        val outcomes = outcomes(c)
        api.stepFailure = ApiException(404, "gone")
        c.start(idle)
        runCurrent()
        assertNull(c.picker.value)
        assertEquals("gone", (outcomes.single() as WayOutcome.Failed).error.message)

        api.stepFailure = null
        api.runFailure = ApiException(404, "gone too")
        c.start(idle)
        runCurrent()
        c.choose(c.picker.value!!.step!!.rows.single())
        runCurrent()
        assertNull(c.picker.value)
        assertEquals("gone too", (outcomes.last() as WayOutcome.Failed).error.message)
    }

    @Test
    fun anAnswerThatIsNotDoneIsAFailure() = runTest {
        api.runs = { RunResult(input = "x") }
        val c = shown(idle)
        val outcomes = outcomes(c)
        c.start(idle)
        runCurrent()
        c.choose(c.picker.value!!.step!!.rows.single())
        runCurrent()
        val error = c.picker.value!!.error as ApiException
        assertEquals(200, error.status)
        assertTrue(outcomes.isEmpty())
    }

    @Test
    fun backReturnsToTheStepBefore() = runTest {
        api.steps = { call ->
            if (call.ref == "c-idle") {
                WayStep("First", listOf(StepRow(ref = "r1", label = "On")))
            } else {
                WayStep("Second", listOf(StepRow(ref = "r2", label = "Last", isFinal = true)))
            }
        }
        val c = shown(idle)
        c.start(idle)
        runCurrent()
        c.choose(c.picker.value!!.step!!.rows.single())
        runCurrent()
        assertEquals(CardCall("fetch", "r1"), api.stepCalls.last())
        assertEquals("Second", c.picker.value!!.step?.title)
        c.back()
        runCurrent()
        assertEquals("First", c.picker.value!!.step?.title)
        assertEquals(2, api.stepCalls.size)
        c.back()
        assertNull(c.picker.value)
        assertTrue(api.runCalls.isEmpty())
    }

    @Test
    fun pollsEveryFiveSecondsWhileActiveAndEndsWithTheReadyItem() = runTest {
        val c = shown(busy)
        assertEquals(listOf("alpha c-busy"), api.asked.toList())
        pass(4_999)
        assertEquals(1, api.asked.size)
        pass(1)
        assertEquals(2, api.asked.size)
        api.states["c-busy"] = mapOf("fetch" to ready)
        pass(5_000)
        assertEquals(3, api.asked.size)
        assertEquals(ready, c.states.value[busy.key])
        assertEquals(CardLook.Open(43), cardLook(busy.card, c.states.value[busy.key]))
        pass(60_000)
        assertEquals(3, api.asked.size)
    }

    @Test
    fun anIdleCardIsAskedOnceAndAWayTheAnswerDoesNotListIsIdle() = runTest {
        val failed = card("c-error", WayState(text = "This clip is not available"))
        val c = shown(failed)
        pass(60_000)
        assertEquals(listOf("alpha c-error"), api.asked.toList())
        assertEquals(WayState(), c.states.value[failed.key])
    }

    @Test
    fun oneActiveCardKeepsEveryCardAsked() = runTest {
        shown(idle, busy)
        pass(5_000)
        assertEquals(2, api.asked.count { it == "alpha c-idle" })
        assertEquals(2, api.asked.count { it == "alpha c-busy" })
    }

    @Test
    fun keepsAskingAfterARunThatDoesNotShowYet() = runTest {
        val c = shown(idle)
        api.asked.clear()
        c.start(idle)
        runCurrent()
        assertTrue("a step asks no state", api.asked.isEmpty())
        c.choose(c.picker.value!!.step!!.rows.single())
        runCurrent()
        assertEquals(1, api.asked.size)
        pass(60_000)
        assertEquals(1 + SearchCardsController.SETTLE_ROUNDS, api.asked.size)
    }

    /** A final run that is on its way when the viewer leaves the sheet may have reached the server already. */
    private fun TestScope.leftWhileRunning(leave: (SearchCardsController) -> Unit): SearchCardsController {
        api.runGate = CompletableDeferred()
        val c = shown(idle)
        c.start(idle)
        runCurrent()
        c.choose(c.picker.value!!.step!!.rows.single())
        runCurrent()
        api.asked.clear()
        api.states["c-idle"] = mapOf("fetch" to working)
        leave(c)
        runCurrent()
        return c
    }

    @Test
    fun closingTheSheetDuringTheFinalRunLooksAgain() = runTest {
        val c = leftWhileRunning { it.dismiss() }
        assertNull(c.picker.value)
        assertEquals(1, api.asked.size)
        assertEquals(working, c.states.value[idle.key])
    }

    @Test
    fun backingOutOfTheFinalRunLooksAgain() = runTest {
        val c = leftWhileRunning { it.back() }
        val picker = c.picker.value!!
        assertEquals(false, picker.running)
        assertEquals(1, api.asked.size)
        assertEquals(working, c.states.value[idle.key])
    }

    @Test
    fun leavingTheSheetDuringTheFinalRunKeepsAskingForAWhile() = runTest {
        val c = leftWhileRunning { }
        api.states.clear()
        c.dismiss()
        pass(60_000)
        assertEquals(1 + SearchCardsController.SETTLE_ROUNDS, api.asked.size)
    }

    @Test
    fun aStepWithNothingToChooseLooksAgain() = runTest {
        // «Already in the queue»: the addon answers a step without rows.
        api.steps = { WayStep(title = "Quality", empty = "Already in the queue") }
        val c = shown(idle)
        api.asked.clear()
        api.states["c-idle"] = mapOf("fetch" to working)
        c.start(idle)
        runCurrent()
        assertEquals("Already in the queue", c.picker.value!!.step?.empty)
        assertEquals(1, api.asked.size)
        assertEquals(working, c.states.value[idle.key])
    }

    @Test
    fun leavingTheSheetWithNothingSentAsksNothing() = runTest {
        val c = shown(idle)
        api.asked.clear()
        c.start(idle)
        runCurrent()
        c.back()
        c.start(idle)
        c.dismiss()
        pass(60_000)
        assertTrue(api.asked.isEmpty())
    }

    @Test
    fun aSecondCancelWhileOneIsOnItsWayIsTheSameTap() = runTest {
        val gate = CompletableDeferred<Unit>()
        api.cancelGate = gate
        val other = card("c-other", working)
        api.states["c-other"] = mapOf("fetch" to working)
        val c = shown(busy, other)
        val outcomes = outcomes(c)
        c.cancel(busy)
        c.cancel(busy)
        runCurrent()
        c.cancel(busy)
        // Another card's «Cancel» is its own.
        c.cancel(other)
        runCurrent()
        assertEquals(listOf(CardCall("fetch", "c-busy"), CardCall("fetch", "c-other")), api.cancelCalls.toList())
        gate.complete(Unit)
        runCurrent()
        assertEquals(2, outcomes.size)
        // Answered: the card can be cancelled again (a run that came back, say).
        c.cancel(busy)
        runCurrent()
        assertEquals(3, api.cancelCalls.size)
    }

    @Test
    fun aFailedCancelCanBeTriedAgain() = runTest {
        val c = shown(busy)
        api.cancelFailure = IOException("offline")
        c.cancel(busy)
        runCurrent()
        c.cancel(busy)
        runCurrent()
        assertEquals(2, api.cancelCalls.size)
    }

    @Test
    fun aFailedQuestionKeepsTheLastState() = runTest {
        api.stateFailure = IOException("offline")
        val c = shown(busy)
        assertEquals(working, c.states.value[busy.key])
        pass(5_000)
        assertEquals(2, api.asked.size)
        assertEquals(working, c.states.value[busy.key])
        api.stateFailure = null
        api.states["c-busy"] = mapOf("fetch" to ready)
        pass(5_000)
        assertEquals(ready, c.states.value[busy.key])
    }

    @Test
    fun nothingIsAskedWhilePausedAndOneRoundOnResumeShowsTheEnd() = runTest {
        val c = controller()
        c.show(listOf(busy))
        pass(60_000)
        assertTrue("not shown yet", api.asked.isEmpty())
        assertEquals(working, c.states.value[busy.key])
        c.resume()
        runCurrent()
        assertEquals(1, api.asked.size)
        c.pause()
        pass(60_000)
        assertEquals(1, api.asked.size)
        api.states["c-busy"] = mapOf("fetch" to ready)
        c.resume()
        runCurrent()
        assertEquals(2, api.asked.size)
        assertEquals(ready, c.states.value[busy.key])
        pass(60_000)
        assertEquals(2, api.asked.size)
    }

    @Test
    fun aRunWhoseAnswerComesWhilePausedIsLookedAtOnReturn() = runTest {
        val c = shown(idle)
        c.start(idle)
        runCurrent()
        c.pause()
        api.asked.clear()
        c.choose(c.picker.value!!.step!!.rows.single())
        pass(60_000)
        assertEquals(1, api.runCalls.size)
        assertTrue(api.asked.isEmpty())
        c.resume()
        pass(60_000)
        assertEquals(1 + SearchCardsController.SETTLE_ROUNDS, api.asked.size)
    }

    @Test
    fun newCardsForgetTheOldOnesAndStopAskingThem() = runTest {
        val gate = CompletableDeferred<Unit>()
        api.stateGates["c-busy"] = gate
        val c = shown(busy)
        c.show(listOf(idle))
        runCurrent()
        // The old card's answer arrives late: it is nobody's.
        gate.complete(Unit)
        pass(60_000)
        assertEquals(listOf("alpha c-busy", "alpha c-idle"), api.asked.toList())
        assertEquals(setOf(idle.key), c.states.value.keys)

        c.show(emptyList())
        pass(60_000)
        assertEquals(2, api.asked.size)
        assertTrue(c.states.value.isEmpty())
    }

    @Test
    fun theSameRefOfTwoAddonsIsTwoCards() = runTest {
        val other = AddonCard("beta", idle.card.copy(state = working))
        val c = shown(idle, other)
        assertEquals(setOf("alpha c-idle", "beta c-idle"), api.asked.toSet())
        assertEquals(setOf(CardKey("alpha", "c-idle"), CardKey("beta", "c-idle")), c.states.value.keys)
    }

    @Test
    fun theSheetOfACardThatIsGoneCloses() = runTest {
        val c = shown(idle)
        c.start(idle)
        runCurrent()
        assertNotNull(c.picker.value)
        c.show(listOf(busy))
        assertNull(c.picker.value)
    }

    @Test
    fun showingTheSameCardsAgainKeepsTheNewerState() = runTest {
        api.states["c-busy"] = mapOf("fetch" to ready)
        val c = shown(busy)
        assertEquals(ready, c.states.value[busy.key])
        c.show(listOf(busy))
        runCurrent()
        assertEquals(ready, c.states.value[busy.key])
        assertEquals(1, api.asked.size)
        // Another card beside it: it takes the card's own state, the old one keeps the newer.
        val second = card("c-two", working)
        api.states["c-two"] = mapOf("fetch" to working)
        c.show(listOf(busy, second))
        assertEquals(ready, c.states.value[busy.key])
        assertEquals(working, c.states.value[second.key])
    }

    @Test
    fun aCardThatCameBackChangedTakesItsOwnState() = runTest {
        val c = controller()
        c.show(listOf(busy))
        val changed = card("c-busy", WayState(text = "This clip is not available"))
        c.show(listOf(changed))
        assertEquals(changed.card.state, c.states.value[changed.key])
    }

    @Test
    fun cancelAsksTheAddonAndLooksAgain() = runTest {
        val c = shown(busy)
        val outcomes = outcomes(c)
        api.states["c-busy"] = emptyMap()
        api.asked.clear()
        c.cancel(busy)
        runCurrent()
        assertEquals(listOf(CardCall("fetch", "c-busy")), api.cancelCalls.toList())
        assertEquals(listOf<WayOutcome>(WayOutcome.Done("Cancelled")), outcomes)
        assertEquals(1, api.asked.size)
        assertEquals(WayState(), c.states.value[busy.key])
        pass(60_000)
        assertEquals(1 + SearchCardsController.SETTLE_ROUNDS, api.asked.size)
    }

    @Test
    fun aFailedCancelSaysWhyAndStillLooks() = runTest {
        val c = shown(busy)
        val outcomes = outcomes(c)
        api.cancelFailure = ApiException(409, "Too late")
        api.asked.clear()
        c.cancel(busy)
        runCurrent()
        assertEquals("Too late", (outcomes.single() as WayOutcome.Failed).error.message)
        assertEquals(1, api.asked.size)
    }

    @Test
    fun dismissStopsWhatTheSheetWaitsFor() = runTest {
        val c = shown(idle)
        c.start(idle)
        c.dismiss()
        runCurrent()
        assertNull(c.picker.value)
        assertNull(kotlinx.coroutines.withTimeoutOrNull(1_000) { c.outcomes.first() })
    }
}
