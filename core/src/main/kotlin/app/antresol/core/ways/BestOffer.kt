package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.library.EpisodeGuide
import app.antresol.core.model.Kind
import app.antresol.core.model.AddonWay
import app.antresol.core.model.OfferCaps
import app.antresol.core.model.OfferChoice
import app.antresol.core.model.OffersRequest
import app.antresol.core.model.OffersResponse
import app.antresol.core.model.RankedOffer
import app.antresol.core.model.ShelfId
import app.antresol.core.model.VoiceHabit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The server calls behind a title's offers; [AntresolClient.offersApi] is the real one. */
interface OffersApi {
    /** Who asks (the server and the profile's session): what one was told is not shown to another. */
    val owner: String

    suspend fun offers(kind: String, tmdbId: Long, request: OffersRequest): OffersResponse

    /** Whether Home's «Продолжить» has a place of this profile in the title. */
    suspend fun inContinue(kind: String, tmdbId: Long): Boolean
}

fun AntresolClient.offersApi(): OffersApi = object : OffersApi {
    private val client = this@offersApi

    override val owner: String get() = "${client.baseUrl}\u0000${client.token}"

    override suspend fun offers(kind: String, tmdbId: Long, request: OffersRequest) = client.titleOffers(kind, tmdbId, request)

    override suspend fun inContinue(kind: String, tmdbId: Long): Boolean =
        client.home(online = true).shelves.firstOrNull { it.id == ShelfId.CONTINUE }?.cards
            // a Family's card of a member is their place, not this profile's
            ?.any { it.kind == kind && it.tmdbId == tmdbId && it.viewer == null } == true
}

/** The answers of the offers call, kept for [KEEP_MS] by who asked and what. */
class OfferCache(private val clock: () -> Long = System::currentTimeMillis) {
    private data class Kept(val answer: OffersResponse, val at: Long)

    private val map = LinkedHashMap<String, Kept>()

    @Synchronized
    fun get(key: String): OffersResponse? = map[key]?.takeIf { clock() - it.at < KEEP_MS }?.answer

    @Synchronized
    fun put(key: String, answer: OffersResponse) {
        map.remove(key)
        map[key] = Kept(answer, clock())
        while (map.size > MAX_KEPT) map.remove(map.keys.first())
    }

    companion object {
        const val KEEP_MS = 5 * 60_000L
        private const val MAX_KEPT = 50

        /** The app's: a title's page opened again within five minutes asks nothing. */
        val shared = OfferCache()
    }
}

/** A title outside the library whose offers are wanted: a movie, or a series and the episode «Play» starts. */
data class OfferSubject(
    val target: WayTarget,
    val season: Int? = null,
    val episode: Int? = null,
    /** The profile has watched in this title already: «Play» goes on as before. */
    val seen: Boolean = false,
    /** The offers are of what «Play» goes on with, so one of them can take its place in a title begun. */
    val goesOn: Boolean = true,
)

/**
 * What a page of [target] asks offers for: nothing for a library title, the movie, or a series' first aired episode. A
 * series already watched in is asked about the first one not watched, as on the web: it goes on as before, but the list
 * and the word about its voice are of that episode.
 */
fun offerSubject(target: WayTarget?, guide: EpisodeGuide): OfferSubject? {
    if (target == null || target.inLibrary) return null
    if (target.kind != Kind.SERIES) return OfferSubject(target)
    val first = guide.firstAired() ?: return null
    val next = if (guide.seen) guide.firstUnwatched() else null
    val episode = next ?: first
    return OfferSubject(target, episode.season, episode.number, seen = guide.seen, goesOn = next != null)
}

/** An offer the page can start: [way] is the addon's way it runs by. */
data class OfferRow(val offer: RankedOffer, val way: AddonWay) {
    /** What two rows are told apart by: what a person reads of them. Two offers that read the same are one row. */
    val face: String
        get() = listOf(
            offer.resolution.toString(), offer.dynamic, offer.sound, if (offer.prepares) "" else offer.addonId + "/" + offer.label,
        ).joinToString("\n")
}

/** What the page shows of the offers. */
data class BestOfferState(
    /** The rows of the list, best first; at most [BestOffer.MAX_ROWS]. */
    val rows: List<OfferRow> = emptyList(),
    /** What «Play» starts; null when it does what it does without offers. */
    val shown: OfferRow? = null,
    /** «Play» was pressed and waits for the offers. */
    val waiting: Boolean = false,
    /** That wait has gone on for a while: a stream may still come, so nothing slower is started yet. */
    val searching: Boolean = false,
    /** The series' habitual voice when no offer is in it and nothing more is asked; "" otherwise. */
    val lacking: String = "",
    /** The stream offered beside a slow start in the habit's voice while it is under way; null: none. */
    val instead: WayInstead? = null,
)

/** The sound of an offer as one key: its name, else what else is said of it. */
internal val RankedOffer.sound: String
    get() = voice.ifBlank { studio }.ifBlank { listOf(voiceLang, dub, if (original) "original" else "").filter { it.isNotBlank() }.joinToString(" ") }

internal val RankedOffer.dynamic: String get() = if (dv) "dv" else if (hdr) "hdr" else ""

fun RankedOffer.asChoice(): OfferChoice = OfferChoice(addonId, way, sound, resolution, dynamic)

/** The row of [rows] that is the chosen one: the same picture first, else the same sound of that addon. */
fun List<OfferRow>.find(choice: OfferChoice): OfferRow? {
    val same = filter { it.offer.addonId == choice.addonId && it.offer.way == choice.way && it.offer.sound == choice.sound }
    return same.firstOrNull { it.offer.resolution == choice.resolution && it.offer.dynamic == choice.dynamic } ?: same.firstOrNull()
}

/**
 * An open list that newer offers come to: the rows of this one keep their places (with what is now said of them), the new
 * ones of [newer] go below; at most [BestOffer.MAX_ROWS].
 */
fun List<OfferRow>.addBelow(newer: List<OfferRow>): List<OfferRow> {
    val now = newer.associateBy { it.face }
    val known = mapTo(HashSet()) { it.face }
    return (map { now[it.face] ?: it } + newer.filter { it.face !in known }).take(BestOffer.MAX_ROWS)
}

/** What a press of «Play» does. */
internal sealed interface PlayPlan {
    data class Start(val row: OfferRow) : PlayPlan

    /** What the page does without offers. */
    data object Today : PlayPlan

    /** Something is still asked; [row] is what would start now. */
    data class Wait(val row: OfferRow? = null) : PlayPlan
}

/**
 * Whether today's run of the way [key] could only start a long fetch, or find nothing: all it offers has to be fetched
 * first, or it offers nothing and no more is coming ([asking] false).
 */
internal fun todayFetches(rows: List<OfferRow>, key: String?, asking: Boolean = false): Boolean {
    if (key == null) return false
    val own = rows.filter { it.way.key == key }
    return if (own.isEmpty()) !asking else own.all { it.offer.prepares }
}

/** The stream to try after [tried] failed: the best one left, of an addon that has not failed when it has one as good. */
internal fun nextStream(rows: List<OfferRow>, tried: List<OfferRow>): OfferRow? {
    val left = rows.filter { row -> !row.offer.prepares && tried.none { it.offer.addonId == row.offer.addonId && it.offer.ref == row.offer.ref } }
    val best = left.firstOrNull() ?: return null
    return left.firstOrNull { row -> row.offer.resolution >= best.offer.resolution && tried.none { it.offer.addonId == row.offer.addonId } } ?: best
}

/** The offer «Play» starts although it has to be fetched: it plays at once in the habit's voice, which no stream has. */
internal fun liveHabit(rows: List<OfferRow>): OfferRow? = rows.firstOrNull()
    ?.takeIf { first -> first.offer.live && first.offer.habit && rows.none { it.offer.habit && !it.offer.prepares } }

/**
 * What «Play» does. A choice by hand wins: the offer picked for the title ([chosen]), else a way picked for it ([chosenWay]:
 * today's run of that way). A title already watched in ([started], null while that is asked) goes on as before, unless the
 * habit's voice plays while it is fetched ([liveHabit]; [habitHere]: the server says an offer may be in it), or that run
 * could only start a long fetch or find nothing ([todayFetches]) while something streams; and only when the offers are of
 * what it goes on with ([goesOn]). While its way has offered nothing yet ([todayUnknown]) and may, it waits. Else the
 * best offer. [asking]: an answer may still come or grow.
 */
internal fun playPlan(
    rows: List<OfferRow>,
    asking: Boolean,
    chosen: OfferChoice?,
    chosenWay: Boolean,
    started: Boolean?,
    todayFetches: Boolean = false,
    goesOn: Boolean = true,
    habitHere: Boolean = false,
    todayUnknown: Boolean = false,
): PlayPlan {
    if (chosen != null) {
        rows.find(chosen)?.let { return PlayPlan.Start(it) }
        return if (asking) PlayPlan.Wait() else PlayPlan.Today
    }
    if (chosenWay) return PlayPlan.Today
    if (started == true) {
        if (!goesOn) return PlayPlan.Today
        val stream = rows.firstOrNull { !it.offer.prepares }
        // While no stream is known, one may still come: the waiting screen's way out.
        liveHabit(rows)?.let { return if (stream == null && asking) PlayPlan.Wait(it) else PlayPlan.Start(it) }
        // The habit's voice may still come.
        if (habitHere && asking && rows.none { it.offer.habit }) return PlayPlan.Wait()
        if (todayFetches && stream != null) return PlayPlan.Start(stream)
        // Today's way may still offer a stream, or nothing at all; what streams already is not lost.
        return if (todayUnknown && asking) PlayPlan.Wait(stream) else PlayPlan.Today
    }
    val best = rows.firstOrNull()
    // Nothing to rank and nothing more to come: nothing to wait for either.
    if (best == null) return if (asking) PlayPlan.Wait() else PlayPlan.Today
    if (started == null) return PlayPlan.Wait()
    // A long fetch does not start by itself while a stream may still come.
    if (best.offer.prepares && asking) return PlayPlan.Wait(best)
    return PlayPlan.Start(best)
}

/**
 * The offers of one title's page ([attach]): asked [ASK_AFTER_MS] after the page is there and again every [ASK_EVERY_MS]
 * while the server says more may come, for at most [ASK_FOR_MS] and only while the page is shown ([resume], [pause]).
 * [state] is what the page draws; [press] is its «Play», [pick] a row of the list. Without offers (an older server, an
 * older addon, a failure) everything is as without this.
 */
class BestOffer(
    private val api: OffersApi,
    private val ways: WaysController,
    private val scope: CoroutineScope,
    /** What the device plays, as it is now (slow on first use). */
    private val caps: suspend () -> OfferCaps,
    private val cache: OfferCache = OfferCache.shared,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** What came from the server for [subject]. */
    private data class Asked(
        val offers: List<RankedOffer> = emptyList(),
        val habit: VoiceHabit? = null,
        val asking: Boolean = false,
        /** Home has a place in the title; null while that is asked. */
        val inContinue: Boolean? = null,
    )

    private val asked = MutableStateFlow(Asked())
    private val waitingFlow = MutableStateFlow(false)
    private val searchingFlow = MutableStateFlow(false)
    private val stateFlow = MutableStateFlow(BestOfferState())
    private val subjectFlow = MutableStateFlow<OfferSubject?>(null)

    private var visible = true
    private var askJob: Job? = null
    private var continueJob: Job? = null
    private var pressJob: Job? = null

    /** A start whose streams failed waits for one more to come ([lookFor]). */
    private var looking = false

    /** Time spent asking while the page was shown, before the current stretch ([since], 0 while not asking). */
    private var spent = 0L
    private var since = 0L
    private var openedAt = 0L
    private var over = false

    val state: StateFlow<BestOfferState> = stateFlow.asStateFlow()

    init {
        scope.launch {
            val own = combine(ways.offerChoice, ways.defaultKey, ways.starting, ::Triple)
            val waits = combine(waitingFlow, searchingFlow, ::Pair)
            combine(subjectFlow, asked, ways.offer, own, waits) { subject, a, offered, choice, (waiting, searching) ->
                val rows = rows(a.offers, offered.watch)
                val shown = when (val plan = plan(subject, a, rows, choice.first, choice.second)) {
                    is PlayPlan.Start -> plan.row
                    is PlayPlan.Wait -> plan.row
                    PlayPlan.Today -> null
                }
                val lacking = a.habit?.takeIf { !it.here && !a.asking && shown?.offer?.habit != true }?.voice.orEmpty()
                BestOfferState(list(rows), shown, waiting, waiting && searching, lacking, choice.third?.instead)
            }.collect { stateFlow.value = it }
        }
    }

    /** The page shows [subject] (null: nothing here has offers, a library title, say). */
    fun attach(subject: OfferSubject?) {
        if (subject == subjectFlow.value) return
        stopAsking()
        stopLooking()
        pressJob?.cancel()
        waitingFlow.value = false
        searchingFlow.value = false
        continueJob?.cancel()
        subjectFlow.value = subject
        asked.value = Asked(asking = subject != null)
        spent = 0
        over = false
        openedAt = clock()
        if (subject == null) return
        askContinue(subject)
        ask()
    }

    fun resume() {
        if (visible) return
        visible = true
        val subject = subjectFlow.value ?: return
        // Back from the player the title is watched in: asked again.
        askContinue(subject)
        ask()
    }

    fun pause() {
        visible = false
        stopAsking()
        stopLooking()
        pressJob?.cancel()
        waitingFlow.value = false
    }

    private fun stopAsking() {
        askJob?.cancel()
        if (since != 0L) spent += clock() - since
        since = 0
    }

    /** Gives up a start that waits for one more stream; an addon's answer under way is not touched. */
    private fun stopLooking() {
        if (looking) ways.cancelStart()
        looking = false
    }

    private fun askContinue(subject: OfferSubject) {
        continueJob?.cancel()
        if (subject.seen) return
        continueJob = scope.launch {
            val found = try {
                api.inContinue(subject.target.kind, subject.target.tmdbId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not known: an earlier answer stands, else the title counts as not started.
                asked.value.inContinue ?: false
            }
            asked.update { it.copy(inContinue = found) }
        }
    }

    /** Asks now and while there is more to come; [atOnce]: without the wait after the page opened. */
    private fun ask(atOnce: Boolean = false) {
        val subject = subjectFlow.value ?: return
        if (!visible) return
        askJob?.cancel()
        askJob = scope.launch {
            val request = OffersRequest(caps(), subject.season, subject.episode)
            val key = listOf(api.owner, subject.target.kind, subject.target.tmdbId, request).joinToString("\u0000")
            val kept = cache.get(key)
            if (kept != null) {
                asked.update { it.copy(offers = kept.offers, habit = kept.habit, asking = kept.more && !over) }
                if (!kept.more) return@launch
            } else if (over) {
                // A page shown again after its answer went stale asks anew.
                over = false
                spent = 0
                asked.update { it.copy(asking = true) }
            }
            if (over) return@launch
            if (!atOnce) delay((ASK_AFTER_MS - (clock() - openedAt)).coerceAtLeast(0))
            since = clock()
            while (true) {
                val answer = try {
                    api.offers(subject.target.kind, subject.target.tmdbId, request)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // An older server (404, 405), or one that cannot answer: what is here stays.
                    over = true
                    asked.update { it.copy(asking = false) }
                    return@launch
                }
                cache.put(key, answer)
                over = !answer.more || spent + (clock() - since) + ASK_EVERY_MS > ASK_FOR_MS
                asked.update { it.copy(offers = answer.offers, habit = answer.habit, asking = !over) }
                if (over) return@launch
                delay(ASK_EVERY_MS)
            }
        }
    }

    /** The offers some way here runs, each face once, in the server's order. */
    private fun rows(offers: List<RankedOffer>, watch: List<AddonWay>): List<OfferRow> = offers
        .mapNotNull { offer -> watch.firstOrNull { it.addonId == offer.addonId && it.id == offer.way }?.let { OfferRow(offer, it) } }

    private fun list(rows: List<OfferRow>): List<OfferRow> = rows.distinctBy { it.face }.take(MAX_ROWS)

    private fun plan(subject: OfferSubject?, a: Asked, rows: List<OfferRow>, chosen: OfferChoice?, wayKey: String?): PlayPlan {
        if (subject == null) return PlayPlan.Today
        // a way picked once that no addon offers any more is no choice
        val chosenWay = wayKey != null && ways.offer.value.watch.any { it.key == wayKey }
        val started: Boolean? = if (subject.seen) true else a.inContinue
        val today = todayKey()
        return playPlan(
            rows, a.asking, chosen, chosenWay, started, todayFetches(rows, today, a.asking), subject.goesOn, a.habit?.here == true,
            todayUnknown = today != null && rows.none { it.way.key == today },
        )
    }

    /** The way today's run takes: the one the page's «Play» names. */
    private fun todayKey(): String? = ways.offer.value.watch.defaultWay(ways.defaultKey.value)?.key

    private fun rowsNow(): List<OfferRow> = rows(asked.value.offers, ways.offer.value.watch)

    private fun planNow(): PlayPlan {
        val a = asked.value
        return plan(subjectFlow.value, a, rowsNow(), ways.offerChoice.value, ways.defaultKey.value)
    }

    /** What a press would do now is a long fetch, or a way that may find nothing, while a stream may still come. */
    private fun holdOn(): Boolean {
        val plan = planNow() as? PlayPlan.Wait ?: return false
        val row = plan.row
        return asked.value.asking && (row == null || row.offer.prepares && row != liveHabit(rowsNow()))
    }

    /**
     * «Play»: starts the offer the page shows, else [today]. Pressed before the answer, it waits for it at most
     * [PLAY_WAITS_MS] (up to [ASK_FOR_MS] while it is better to [holdOn]), then does what it would do with what is there.
     */
    fun press(today: () -> Unit) {
        if (waitingFlow.value || ways.busy.value != null) return
        val plan = planNow()
        if (plan !is PlayPlan.Wait) {
            act(plan, today)
            return
        }
        waitingFlow.value = true
        // Not asked yet: now.
        if (since == 0L) ask(atOnce = true)
        pressJob = scope.launch {
            withTimeoutOrNull(PLAY_WAITS_MS) {
                combine(asked, ways.offer) { _, _ -> planNow() }.first { it !is PlayPlan.Wait }
            }
            if (holdOn()) {
                searchingFlow.value = true
                withTimeoutOrNull(ASK_FOR_MS - PLAY_WAITS_MS) {
                    combine(asked, ways.offer) { _, _ -> holdOn() }.first { !it }
                }
                searchingFlow.value = false
            }
            waitingFlow.value = false
            act(planNow(), today)
        }
    }

    /**
     * A row of the list: it plays, and is the viewer's choice for the title from now on. Failing, it says so: nothing
     * else plays in its place ([today] only when the addon answered nothing to play).
     */
    fun pick(row: OfferRow, today: () -> Unit) {
        stopLooking()
        if (ways.busy.value != null) return
        pressJob?.cancel()
        waitingFlow.value = false
        searchingFlow.value = false
        ways.rememberOffer(row.way, row.offer.asChoice())
        start(row, byHand = true, today)
    }

    private fun act(plan: PlayPlan, today: () -> Unit) {
        val row = when (plan) {
            is PlayPlan.Start -> plan.row
            // With nothing to start: today's run, unless that would only fetch while something streams.
            is PlayPlan.Wait -> plan.row ?: rowsNow().firstOrNull { !it.offer.prepares }?.takeIf { todayFetches(rowsNow(), todayKey()) }
            PlayPlan.Today -> null
        }
        if (row == null) today() else start(row, byHand = false, today)
    }

    /**
     * [row]. When the app chose it ([byHand] false), the streams after it that fail to start give way to each other, at most
     * [MAX_STARTS] in all, then [today]: a long fetch never starts in the place of what failed, so a today's run that could
     * only fetch, or whose way offered nothing, is not done and the failure is said. With no stream left to try, one that
     * may still come is waited for, until [ASK_FOR_MS] after the first start.
     */
    private fun start(row: OfferRow, byHand: Boolean, today: () -> Unit) {
        val subject = subjectFlow.value ?: return today()
        val tried = mutableListOf<OfferRow>()
        var current = row
        val until = clock() + ASK_FOR_MS
        fun call(it: OfferRow, picked: Boolean) =
            WayCall(it.way, subject.target, subject.season, subject.episode, byHand = picked, voices = voicesOf(it))
        fun attempt(it: OfferRow) = call(it, byHand).copy(instead = instead(it) { other -> call(other, true) }) to it.offer.ref
        ways.startRefs(
            attempt(row),
            next = {
                tried += current
                val found = if (byHand || tried.size >= MAX_STARTS || subjectFlow.value != subject) {
                    null
                } else {
                    nextStream(rowsNow(), tried) ?: lookFor(tried, until)
                }
                found?.let {
                    current = it
                    attempt(it)
                }
            },
            sayFailure = byHand,
            fetches = { !byHand && !row.offer.prepares && todayFetches(rowsNow(), todayKey()) },
            otherwise = today,
        )
    }

    /** A stream to try after [tried] that comes while the server says more may, at the latest at [until]; null: none did. */
    private suspend fun lookFor(tried: List<OfferRow>, until: Long): OfferRow? {
        if (!visible || !asked.value.asking) return null
        looking = true
        return try {
            withTimeoutOrNull(until - clock()) {
                combine(asked, ways.offer) { a, _ -> nextStream(rowsNow(), tried) to a.asking }
                    .first { (found, asking) -> found != null || !asking }
                    .first
            }
        } finally {
            looking = false
        }
    }

    /** A slow start in the habit's voice: the best stream is offered beside it. */
    private fun instead(row: OfferRow, call: (OfferRow) -> WayCall): WayInstead? {
        if (!(row.offer.prepares && row.offer.live && row.offer.habit)) return null
        val other = rowsNow().firstOrNull { !it.offer.prepares } ?: return null
        return WayInstead(call(other), other.offer.ref, other.offer, clock())
    }

    /**
     * «Play online»: the start that waits is given up for the stream beside it. That one is a pick by hand: it says its
     * failure, and nothing else starts in its place.
     */
    fun playInstead() {
        val other = ways.starting.value?.instead ?: return
        ways.cancelStart()
        ways.startRefs(other.call to other.ref, fetches = { true }, otherwise = {})
    }

    /** The voices [row]'s addon offers. */
    private fun voicesOf(row: OfferRow): List<String> = rowsNow().filter { it.offer.addonId == row.offer.addonId }
        .map { it.offer.voice }.filter { it.isNotBlank() }.distinct()

    companion object {
        const val ASK_AFTER_MS = 800L
        const val ASK_EVERY_MS = 1_500L
        const val ASK_FOR_MS = 20_000L
        const val PLAY_WAITS_MS = 2_500L
        const val MAX_ROWS = 6

        /** How many streams one press tries. */
        const val MAX_STARTS = 4
    }
}
