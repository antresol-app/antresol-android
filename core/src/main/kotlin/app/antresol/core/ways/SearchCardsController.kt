package app.antresol.core.ways

import app.antresol.core.api.ApiException
import app.antresol.core.model.AddonCard
import app.antresol.core.model.AddonWay
import app.antresol.core.model.CardCall
import app.antresol.core.model.CardKey
import app.antresol.core.model.StepRow
import app.antresol.core.model.WayRole
import app.antresol.core.model.WayState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything a search page does with the addons' cards: what each card's way is doing ([states]), the choice sheet
 * behind a card's button ([picker]) and what came of a run or a cancel ([outcomes]). The page says which cards it
 * shows ([show]) and whether it is visible ([resume], [pause]); only then is the state asked: at once, and again
 * every [pollMs] while a card is active, and for [SETTLE_ROUNDS] more rounds after a run or a cancel (also a run
 * the viewer did not wait for, and a step that had nothing to choose).
 *
 * Called from one thread; calls are made on [scope].
 */
class SearchCardsController(
    private val api: CardsApi,
    private val scope: CoroutineScope,
    private val pollMs: Long = WaysController.POLL_MS,
) {
    private val statesFlow = MutableStateFlow<Map<CardKey, WayState>>(emptyMap())
    private val pickerFlow = MutableStateFlow<WayPicker?>(null)
    private val results = Channel<WayOutcome>(Channel.UNLIMITED)

    private var shown: Map<CardKey, AddonCard> = emptyMap()
    private var visible = false

    /** Rounds still to ask after a run or a cancel, active or not: an addon may take a moment to say it started. */
    private var settle = 0
    private var pollJob: Job? = null
    private var pickerJob: Job? = null

    /** The card of the open sheet. */
    private var picked: AddonCard? = null

    /** The cards whose «Cancel» is on its way. */
    private val cancelling = HashSet<CardKey>()

    /** The newest state of each shown card's way; a card not in the map is idle. */
    val states: StateFlow<Map<CardKey, WayState>> = statesFlow.asStateFlow()

    /** The open choice sheet, or null. */
    val picker: StateFlow<WayPicker?> = pickerFlow.asStateFlow()

    /** What to say after a run or a cancel ([WayOutcome.Done] or [WayOutcome.Failed]); collected once by the page. */
    val outcomes: Flow<WayOutcome> = results.receiveAsFlow()

    /** The cards on the page now: a new one starts with its own state, an unchanged one keeps what is known of it. */
    fun show(cards: List<AddonCard>) {
        val next = cards.associateBy { it.key }
        if (next == shown) return
        val before = shown
        shown = next
        statesFlow.update { known ->
            next.values.mapNotNull { card ->
                val state = if (before[card.key] == card) known[card.key] else card.card.state
                state?.let { card.key to it }
            }.toMap()
        }
        picked?.let { if (it.key !in next) dismiss() }
        if (next.isEmpty()) settle = 0
        poll()
    }

    /** The page is visible. */
    fun resume() {
        if (visible) return
        visible = true
        poll()
    }

    /** The page is not visible: nothing is asked until [resume]. */
    fun pause() {
        visible = false
        pollJob?.cancel()
    }

    /** The card's button: opens its choice from the first step. */
    fun start(card: AddonCard) {
        pickerJob?.cancel()
        picked = card
        pickerFlow.value = WayPicker(card.call())
        pickerJob = scope.launch { loadStep(card, card.card.ref) }
    }

    /** A row of the open sheet: a final one runs the card's way, the others open the next step. */
    fun choose(row: StepRow) {
        val picker = pickerFlow.value ?: return
        val card = picked ?: return
        if (picker.loading || picker.running) return
        pickerJob?.cancel()
        if (row.isFinal) {
            pickerFlow.update { it?.copy(running = true, error = null) }
            pickerJob = scope.launch { run(card, row.ref) }
        } else {
            pickerFlow.update { it?.copy(loading = true, error = null) }
            pickerJob = scope.launch { loadStep(card, row.ref) }
        }
    }

    /** Back to the step before; stops what is being asked first; with nothing before, closes the sheet. */
    fun back() {
        val picker = pickerFlow.value ?: return
        if (picker.loading || picker.running) {
            pickerJob?.cancel()
            if (picker.steps.isEmpty()) dismiss() else pickerFlow.update { it?.copy(loading = false, running = false, error = null) }
            if (picker.running) lookAgain()
            return
        }
        if (picker.canGoBack) pickerFlow.update { it?.copy(steps = it.steps.dropLast(1), error = null) } else dismiss()
    }

    /** Closes the sheet (and stops what it waits for). */
    fun dismiss() {
        val running = pickerFlow.value?.running == true
        pickerJob?.cancel()
        close()
        // A final run that nobody waits for any more may have reached the server all the same.
        if (running) lookAgain()
    }

    /** «Cancel» of a card whose way is active: stops it, says what the server says and looks again. */
    fun cancel(card: AddonCard) {
        // A tap while the first is still on its way is the same tap twice.
        if (!cancelling.add(card.key)) return
        scope.launch {
            try {
                api.cancel(card.addonId, CardCall(card.card.way, card.card.ref)).done?.let { results.trySend(WayOutcome.Done(it)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results.trySend(WayOutcome.Failed(e))
            } finally {
                cancelling -= card.key
            }
            lookAgain()
        }
    }

    private suspend fun loadStep(card: AddonCard, ref: String) {
        try {
            val step = api.step(card.addonId, CardCall(card.card.way, ref))
            pickerFlow.update { it?.copy(steps = it.steps + step, loading = false, error = null) }
            // Nothing to choose («already in the queue», say): the card may no longer be what it shows.
            if (step.rows.isEmpty()) lookAgain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        }
    }

    private suspend fun run(card: AddonCard, ref: String) {
        try {
            // A card's run has one good answer: what was done, in words.
            val done = api.run(card.addonId, CardCall(card.card.way, ref)).done
                ?: throw ApiException(200, "Unexpected server response")
            close()
            results.trySend(WayOutcome.Done(done))
            lookAgain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** A step or a run failed: a way the server no longer knows (404) closes the sheet, anything else stays in it. */
    private fun failed(e: Exception) {
        if ((e as? ApiException)?.isNotFound == true) {
            dismiss()
            results.trySend(WayOutcome.Failed(e))
        } else {
            pickerFlow.update { it?.copy(loading = false, running = false, error = e) }
        }
    }

    private fun close() {
        picked = null
        pickerFlow.value = null
    }

    private fun lookAgain() {
        settle = SETTLE_ROUNDS
        poll()
    }

    /** Asks every shown card now, then every [pollMs] while one is active or [settle] rounds are left. */
    private fun poll() {
        pollJob?.cancel()
        if (!visible || shown.isEmpty()) return
        val cards = shown.values.toList()
        pollJob = scope.launch {
            while (true) {
                coroutineScope { cards.forEach { launch { ask(it) } } }
                if (settle == 0 && cards.none { statesFlow.value[it.key]?.active == true }) return@launch
                delay(pollMs)
                if (settle > 0) settle--
            }
        }
    }

    private suspend fun ask(card: AddonCard) {
        val answer = try {
            api.state(card.addonId, card.card.ref)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // What is shown stays; the next round asks again.
            return
        }
        statesFlow.update { it + (card.key to (answer.ways[card.card.way] ?: WayState())) }
    }

    /** What the sheet knows the card as (its way and words); the target is only the sheet's and is never sent. */
    private fun AddonCard.call() = WayCall(
        AddonWay(id = card.way, label = card.label, role = WayRole.KEEP, addonId = addonId),
        WayTarget("card", 0, inLibrary = false, title = card.title),
    )

    companion object {
        /** How many more rounds of questions follow a run or a cancel, even when nothing is active. */
        const val SETTLE_ROUNDS = 3
    }
}
