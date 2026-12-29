package app.antresol.core.ways

import app.antresol.core.api.ApiException
import app.antresol.core.model.AddonWay
import app.antresol.core.model.OfferChoice
import app.antresol.core.model.RankedOffer
import app.antresol.core.model.RunRequest
import app.antresol.core.model.RunResult
import app.antresol.core.model.StepRequest
import app.antresol.core.model.StepRow
import app.antresol.core.model.WayCancelRequest
import app.antresol.core.model.WayRun
import app.antresol.core.model.WayState
import app.antresol.core.model.WayStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A way run for a title, or for one of its episodes ([season] and [episode] together). */
data class WayCall(
    val way: AddonWay,
    val target: WayTarget,
    val season: Int? = null,
    val episode: Int? = null,
    /** Where the video starts, seconds: set when the choice is made from a player that is already playing it. */
    val startSec: Double? = null,
    /** The viewer picked what plays: its voice is their choice, as the progress reports say. */
    val byHand: Boolean = false,
    /** The names of the voices there were to choose from, when known. */
    val voices: List<String> = emptyList(),
    /** A slow start: the stream offered beside it while it has no picture. */
    val instead: WayInstead? = null,
) {
    internal fun request(ref: String? = null, quick: Boolean? = null, maxHeight: Int? = null) = RunRequest(
        way = way.id,
        kind = target.kind,
        tmdbId = target.tmdbId.takeIf { target.ref == null },
        season = season,
        episode = episode,
        ref = ref ?: target.ref.takeIf { quick != true },
        startSec = startSec,
        maxHeight = maxHeight,
        quick = quick,
    )

    /** What the quick run in progress is: this way for this subject. */
    internal val run: WayRun get() = WayRun(way.key, target.kind, target.tmdbId, season, episode)

    internal val display: PlaybackDisplay
        get() = PlaybackDisplay(
            title = target.title,
            kind = target.kind,
            poster = target.poster,
            backdrop = target.backdrop,
            season = season,
            episode = episode,
        )
}

/**
 * The stream offered beside a slow start in the series' habitual voice: [call] with [ref] runs it, [offer] says what it
 * is. [since] is when the slow start began: [MAIN_AFTER_MS] later the button for it is the main one. Nothing switches by
 * itself.
 */
data class WayInstead(val call: WayCall, val ref: String, val offer: RankedOffer, val since: Long) {
    companion object {
        const val MAIN_AFTER_MS = 25_000L
    }
}

/** What came of running a way. */
sealed interface WayOutcome {
    /** Play it: open a player with [playback]. */
    data class Play(val playback: WayPlayback) : WayOutcome

    /** The addon did what was asked (a copy was started): show [text]. */
    data class Done(val text: String) : WayOutcome

    /** It failed; an [ApiException]'s message is the server's own (translated) words. */
    data class Failed(val error: Throwable) : WayOutcome
}

/**
 * The choice sheet: the steps shown so far ([steps], the last one is the one on screen), whether the
 * next one is being asked for ([loading]) or the final run is going ([running]), and the last failure.
 */
data class WayPicker(
    val call: WayCall,
    val steps: List<WayStep> = emptyList(),
    val loading: Boolean = true,
    val running: Boolean = false,
    val error: Throwable? = null,
) {
    val step: WayStep? get() = steps.lastOrNull()

    /** There is an earlier step to return to. */
    val canGoBack: Boolean get() = steps.size > 1
}

/** The ways a title offers, as the buttons of its page. */
data class WayOffer(val watch: List<AddonWay> = emptyList(), val keep: List<AddonWay> = emptyList()) {
    val isEmpty: Boolean get() = watch.isEmpty() && keep.isEmpty()
}

/**
 * Everything a title's page does with the addons' ways, for one title ([attach]): which ways it
 * offers ([offer], by the kind and scope each way declares), the state of the ways that keep a copy
 * on the server ([states], asked every [pollMs] while one is active and the page is visible), a way run ([start]) with its
 * choice sheet ([picker]) and what came of it ([outcomes]). The screens only draw these.
 *
 * Calls are made on [scope]; leaving the page cancels it.
 */
class WaysController(
    private val api: WaysApi,
    private val source: WaysSource,
    private val scope: CoroutineScope,
    /** The tallest picture the device shows (a way may pick a quality by it); null: no limit. */
    private val maxHeight: suspend () -> Int? = { null },
    private val pollMs: Long = POLL_MS,
    /** What each title plays with «Play» (kept by the app); by default it is forgotten with the page. */
    private val defaults: WayDefaults = MemoryWayDefaults(),
) {
    private val everything = MutableStateFlow(AddonWays.NONE)
    private val offerFlow = MutableStateFlow(WayOffer())
    private val statesFlow = MutableStateFlow<Map<String, WayState>>(emptyMap())
    private val busyFlow = MutableStateFlow<WayRun?>(null)
    private val defaultFlow = MutableStateFlow<String?>(null)
    private val offerChoiceFlow = MutableStateFlow<OfferChoice?>(null)
    private val pickerFlow = MutableStateFlow<WayPicker?>(null)
    private val startingFlow = MutableStateFlow<WayCall?>(null)
    private val results = Channel<WayOutcome>(Channel.UNLIMITED)

    @Volatile private var target: WayTarget? = null

    /** Between [resume] and [pause]; a page that says neither counts as visible. */
    @Volatile private var visible = true
    private var loadJob: Job? = null
    private var pollJob: Job? = null
    private var quickJob: Job? = null
    private var refsJob: Job? = null
    private var pickerJob: Job? = null

    /** The ways of the title ([attach]ed), by role. */
    val offer: StateFlow<WayOffer> = offerFlow.asStateFlow()

    /** The state of the ways that keep a copy, by [AddonWay.key]; a way not in the map is idle. */
    val states: StateFlow<Map<String, WayState>> = statesFlow.asStateFlow()

    /** The quick run that is waiting for the addon (which way, for which title or episode), else null. */
    val busy: StateFlow<WayRun?> = busyFlow.asStateFlow()

    /** The call of [startRefs] that waits for the addon, else null. */
    val starting: StateFlow<WayCall?> = startingFlow.asStateFlow()

    /** The [AddonWay.key] remembered for the attached title as the one «Play» runs, or null: the first way. */
    val defaultKey: StateFlow<String?> = defaultFlow.asStateFlow()

    /** The offer picked by hand for the attached title, or null. */
    val offerChoice: StateFlow<OfferChoice?> = offerChoiceFlow.asStateFlow()

    /** The open choice sheet, or null. */
    val picker: StateFlow<WayPicker?> = pickerFlow.asStateFlow()

    /** What to do after a run: collect it once for the page's lifetime. */
    val outcomes: Flow<WayOutcome> = results.receiveAsFlow()

    /** Starts for [target] (again for another one): asks the session's ways and the state of its keep ways. */
    fun attach(target: WayTarget) {
        this.target = target
        defaultFlow.value = defaults.get(target.kind, target.tmdbId)
        offerChoiceFlow.value = defaults.offer(target.kind, target.tmdbId)
        loadJob?.cancel()
        loadJob = scope.launch {
            val all = source.get()
            statesFlow.value = emptyMap()
            show(all, target)
            // An addon that starts or stops while the page is open.
            source.changes.collect { show(it, target) }
        }
    }

    private fun show(all: AddonWays, target: WayTarget) {
        everything.value = all
        offerFlow.value = WayOffer(all.watchWays(target), all.keepWays(target))
        refreshStates()
    }

    /** The ways for one episode of the attached title ([inLibrary]: the episode is in the library). */
    fun forEpisode(inLibrary: Boolean): List<AddonWay> {
        val t = target ?: return emptyList()
        return everything.value.forTarget(t, episode = true, episodeInLibrary = inLibrary)
    }

    /** The page is visible (again): the state of the keep ways is asked now. */
    fun resume() {
        visible = true
        refreshStates()
    }

    /** The page is not visible (the player is over it, the app is in the background): no state is asked until [resume]. */
    fun pause() {
        visible = false
        pollJob?.cancel()
    }

    /** Asks the state of the keep ways now, and again every [pollMs] while one is active; not while the page is not [visible]. */
    private fun refreshStates() {
        val t = target ?: return
        pollJob?.cancel()
        if (!visible || t.tmdbId <= 0) return
        pollJob = scope.launch {
            while (true) {
                val keeps = offerFlow.value.keep
                if (keeps.isEmpty()) return@launch
                var anyActive = false
                for (addonId in keeps.map { it.addonId }.distinct()) {
                    val fresh = try {
                        api.state(addonId, t.kind, t.tmdbId, null).ways
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Keep what was shown; an addon that keeps failing is asked again next round.
                        statesFlow.value.filterKeys { it.startsWith("$addonId/") }.let { old -> anyActive = anyActive || old.values.any { it.active } }
                        continue
                    }
                    statesFlow.update { old ->
                        old.filterKeys { !it.startsWith("$addonId/") } + keeps.filter { it.addonId == addonId }.associate { way ->
                            way.key to (fresh[way.id] ?: WayState())
                        }
                    }
                    anyActive = anyActive || fresh.values.any { it.active }
                }
                if (!anyActive) return@launch
                delay(pollMs)
            }
        }
    }

    /**
     * Runs [call]: at once (`quick`; the addon uses what it remembers or finds best, and opens the
     * choice when it cannot) or, with [choose], through the choice sheet from its first step. A way
     * that keeps a copy on the server always goes through the sheet, as on the web: what is kept (the
     * quality, the release) is chosen first. [onPick]: what a screen without the choice sheet does when the quick run
     * answers that the addon needs a choice (it opens the title's page, which has it) instead of opening the sheet.
     * [onFailed]: what a screen does when the quick run fails (the server or the addon answered an error, or nothing
     * usable), after [outcomes] got the [WayOutcome.Failed]; an online card of Home opens the title's page.
     */
    fun start(
        call: WayCall,
        choose: Boolean = false,
        makeDefault: Boolean = false,
        onPick: (() -> Unit)? = null,
        onFailed: ((Throwable) -> Unit)? = null,
    ) {
        if (makeDefault && !call.way.isKeep) rememberDefault(call)
        if (choose || call.way.isKeep) {
            openPicker(call)
            return
        }
        // A tap while a quick run is still going is the same tap twice.
        if (busyFlow.value != null) return
        busyFlow.value = call.run
        quickJob = scope.launch {
            val failure: Exception? = try {
                val request = call.request(quick = true, maxHeight = maxHeight())
                deliver(call, request, api.run(call.way.addonId, request), fromPicker = false, onPick = onPick)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
                e
            } finally {
                busyFlow.value = null
            }
            // After the run let go of `busy` (and outside the try: a screen's own failure is not a second failed run).
            if (failure != null) onFailed?.invoke(failure)
        }
    }

    /** Remembers [call]'s way as the one «Play» runs for its title (and its episodes) from now on. */
    private fun rememberDefault(call: WayCall) {
        // A catalogue title with no TMDB id has no page to remember a way for.
        if (call.target.tmdbId <= 0) return
        defaults.set(call.target.kind, call.target.tmdbId, call.way.key)
        if (call.target.kind == target?.kind && call.target.tmdbId == target?.tmdbId) {
            defaultFlow.value = call.way.key
            offerChoiceFlow.value = null
        }
    }

    /** An offer the viewer picked by hand: [choice] is the title's from now on, and [way] the title's way. */
    fun rememberOffer(way: AddonWay, choice: OfferChoice) {
        val t = target ?: return
        defaults.setOffer(t.kind, t.tmdbId, way.key, choice)
        defaultFlow.value = way.key
        offerChoiceFlow.value = choice
    }

    /**
     * Starts [first] (a call and the ref of an offer). One the addon fails, or answers with nothing to play, gives way to
     * what [next] says, which may wait for it: the start stays busy meanwhile. When there is no next one, [otherwise] runs
     * (today's way), and says what it has to say; unless that would only start a long fetch ([fetches]): then the first
     * failure is said. [sayFailure]: the viewer asked for this very offer, so a failure the server or the addon answered
     * is said ([WayOutcome.Failed]) and nothing else starts in its place.
     */
    fun startRefs(
        first: Pair<WayCall, String>,
        next: suspend () -> Pair<WayCall, String>? = { null },
        sayFailure: Boolean = false,
        fetches: () -> Boolean = { false },
        otherwise: () -> Unit,
    ) {
        if (busyFlow.value != null) return
        // The title's own button is the one that is busy, whatever episode the offer is of.
        fun WayCall.titleRun() = run.copy(season = null, episode = null)
        busyFlow.value = first.first.titleRun()
        val job = scope.launch {
            var failure: Exception? = null
            var started = false
            try {
                var attempt: Pair<WayCall, String>? = first
                while (attempt != null) {
                    val (call, ref) = attempt
                    busyFlow.value = call.titleRun()
                    startingFlow.value = call
                    started = try {
                        startRef(call, ref)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ensureActive()
                        if (failure == null) failure = e
                        if (isGone(e)) {
                            source.invalidate()
                            target?.let(::attach)
                        }
                        false
                    }
                    // What failed is not under way while the next one is looked for.
                    if (!started) startingFlow.value = null
                    attempt = if (started) null else next()
                }
            } finally {
                // A start given up ([cancelStart]) has let go already: another one may be under way.
                if (isActive) {
                    busyFlow.value = null
                    startingFlow.value = null
                }
            }
            val said = failure.takeIf { sayFailure }
            when {
                started -> Unit
                said != null -> results.trySend(WayOutcome.Failed(said))
                !sayFailure && fetches() -> results.trySend(WayOutcome.Failed(failure ?: unexpected()))
                else -> otherwise()
            }
        }
        quickJob = job
        refsJob = job
    }

    /** Gives up the start of [startRefs]: what the addon would answer is not wanted, nor the next attempt. */
    fun cancelStart() {
        if (refsJob?.isActive != true) return
        refsJob?.cancel()
        startingFlow.value = null
        busyFlow.value = null
    }

    /** Runs the offer [ref]; false when the answer asks for nothing the app can do. */
    private suspend fun startRef(call: WayCall, ref: String): Boolean {
        val request = call.request(ref = ref, maxHeight = maxHeight())
        val outcome = outcomeOf(call, request, api.run(call.way.addonId, request)) ?: return false
        results.trySend(outcome)
        if (outcome is WayOutcome.Done) refreshStates()
        return true
    }

    /** What a run's answer asks for; null when it asks for nothing the app can do (a choice, or an unknown answer). */
    private fun outcomeOf(call: WayCall, request: RunRequest, result: RunResult): WayOutcome? = when {
        result.input != null -> WayOutcome.Play(WayPlayback.Input(result.input, call.display, call))
        result.play != null -> WayOutcome.Play(WayPlayback.Direct(call.way.addonId, request, result.play, call.display, call))
        result.done != null -> WayOutcome.Done(result.done)
        else -> null
    }

    /** A row of the open sheet: the last step's rows run the way, the others open the next step. */
    fun choose(row: StepRow) {
        val picker = pickerFlow.value ?: return
        if (picker.loading || picker.running) return
        pickerJob?.cancel()
        if (row.isFinal) {
            pickerFlow.update { it?.copy(running = true, error = null) }
            pickerJob = scope.launch { runFinal(picker.call, row.ref) }
        } else {
            pickerFlow.update { it?.copy(loading = true, error = null) }
            pickerJob = scope.launch { loadStep(picker.call, row.ref) }
        }
    }

    /** Back to the step before; stops what is being asked first; with nothing before, closes the sheet. */
    fun back() {
        val picker = pickerFlow.value ?: return
        if (picker.loading || picker.running) {
            pickerJob?.cancel()
            if (picker.steps.isEmpty()) dismiss() else pickerFlow.update { it?.copy(loading = false, running = false, error = null) }
            return
        }
        if (picker.canGoBack) pickerFlow.update { it?.copy(steps = it.steps.dropLast(1), error = null) } else dismiss()
    }

    /** Closes the sheet (and stops what it waits for). */
    fun dismiss() {
        pickerJob?.cancel()
        pickerFlow.value = null
    }

    /** «Cancel» of a keep way that is active: stops it and shows what the server says. */
    fun cancel(way: AddonWay) {
        val t = target ?: return
        scope.launch {
            try {
                val result = api.cancel(way.addonId, WayCancelRequest(way.id, t.kind, t.tmdbId))
                result.done?.let { results.trySend(WayOutcome.Done(it)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
            refreshStates()
        }
    }

    private fun openPicker(call: WayCall) {
        pickerJob?.cancel()
        pickerFlow.value = WayPicker(call)
        pickerJob = scope.launch { loadStep(call, ref = null) }
    }

    private suspend fun loadStep(call: WayCall, ref: String?) {
        try {
            val step = api.step(
                call.way.addonId,
                StepRequest(
                    call.way.id, call.target.kind, call.target.tmdbId.takeIf { call.target.ref == null }, call.season, call.episode,
                    ref ?: call.target.ref,
                ),
            )
            pickerFlow.update { it?.copy(steps = it.steps + step, loading = false, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isGone(e)) {
                dismiss()
                failed(e)
            } else {
                pickerFlow.update { it?.copy(loading = false, error = e) }
            }
        }
    }

    private suspend fun runFinal(open: WayCall, ref: String) {
        val call = open.copy(byHand = true, voices = emptyList(), instead = null)
        try {
            val request = call.request(ref = ref, maxHeight = maxHeight())
            val result = api.run(call.way.addonId, request)
            // A row picked at the end of the steps is a choice by hand: the title plays by it from now on.
            if (!call.way.isKeep) rememberDefault(call)
            deliver(call, request, result, fromPicker = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isGone(e)) {
                dismiss()
                failed(e)
            } else {
                pickerFlow.update { it?.copy(running = false, error = e) }
            }
        }
    }

    /** Hands on what the run answered; returns the failure it reported to [outcomes] (the quick run's caller may act on it), else null. */
    private fun deliver(call: WayCall, request: RunRequest, result: RunResult, fromPicker: Boolean, onPick: (() -> Unit)? = null): Exception? {
        val outcome = outcomeOf(call, request, result)
        if (outcome == null && result.pick && !fromPicker) {
            if (onPick != null) onPick() else openPicker(call)
            return null
        }
        if (outcome == null) {
            val unexpected = unexpected()
            if (fromPicker) {
                pickerFlow.update { it?.copy(running = false, error = unexpected) }
                return null
            }
            failed(unexpected)
            return unexpected
        }
        if (fromPicker) pickerFlow.value = null
        results.trySend(outcome)
        if (outcome is WayOutcome.Done) refreshStates()
        return null
    }

    private fun unexpected() = ApiException(200, "Unexpected server response")

    /** A way the server no longer knows (404): the ways are asked for again, so it disappears. */
    private fun isGone(e: Exception): Boolean = (e as? ApiException)?.isNotFound == true

    private fun failed(e: Exception) {
        if (isGone(e)) {
            source.invalidate()
            target?.let(::attach)
        }
        results.trySend(WayOutcome.Failed(e))
    }

    companion object {
        /** How often the state of a running keep way is asked. */
        const val POLL_MS = 5_000L
    }
}
