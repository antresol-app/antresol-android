package app.antresol.ui.sendto

import app.antresol.core.api.ApiException
import app.antresol.core.events.SendtoEventData
import app.antresol.core.events.ServerEvent
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.Offer
import app.antresol.core.model.RunRequest
import app.antresol.core.sendto.SendToApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Why the TV asks for its offer. */
enum class OfferCheckReason {
    /** The app started. */
    LAUNCH,

    /** The app came back on screen. */
    RESUME,

    /** The TV started the app by itself ([app.antresol.tv.autostart.AutostartLauncher]). */
    AUTOSTART,

    /** `sendto.offered`, or the event stream (re)connected: an offer sent while it was down was missed. */
    EVENT,

    /** A profile was picked on «Кто смотрит?». */
    PROFILE_CHOSEN,
}

/** The time the coordinator lives by: the real clock, or a test's. */
interface OfferClock {
    fun nowMs(): Long

    suspend fun sleep(ms: Long)

    object System : OfferClock {
        override fun nowMs(): Long = java.lang.System.currentTimeMillis()

        override suspend fun sleep(ms: Long) = delay(ms)
    }
}

/** What «Смотреть» starts: the app's players. */
interface OfferPlayer {
    /** A library title from [startAtMs] (the server already wrote that place to the TV's history). */
    suspend fun playItem(id: Long, startAtMs: Long, offer: Offer)

    /** An addon's stream: `POST x/app/run` of [addon] with [request] (its way, play-ref and start come from the offer). */
    suspend fun runOnline(addon: String, request: RunRequest, offer: Offer)
}

/**
 * The TV's «Продолжить на TV» offers: asks the server for the pending one (at launch, on return, after autostart, after
 * a profile was picked, on `sendto.offered` and after every connection of the event stream), holds the one the banner
 * shows, and answers it. Used on the main thread.
 *
 * - One request at a time: a check asked for while one runs makes that one ask once more after it.
 * - An offer is shown once: asked again (by the launch and by the event of the same send), the same id is not shown a
 *   second time once it was answered, hidden or expired.
 * - Nothing is shown or asked while «Кто смотрит?» is open ([picking]).
 * - It hides at `expiresAt` by its own timer: the server sends no `sendto.cleared` for an expired offer.
 * - It never plays anything by itself: only [watch] does. Back while it waits ([abandonWatch]) gives the wait up.
 *
 * A `401` needs nothing here: the client reports it to the session, which ends it if `/api/me` agrees.
 */
class OfferCoordinator(
    private val scope: CoroutineScope,
    private val clock: OfferClock = OfferClock.System,
) {
    private val currentFlow = MutableStateFlow<Offer?>(null)
    private val answeringFlow = MutableStateFlow(false)

    /** The offer on screen, if any. */
    val current: StateFlow<Offer?> = currentFlow.asStateFlow()

    /** «Смотреть» is waiting for the server. */
    val answering: StateFlow<Boolean> = answeringFlow.asStateFlow()

    /** «Смотреть» failed: the server's refusal (403, 409, a gone offer) closes the banner; its text is the server's. */
    var onFailure: (Throwable) -> Unit = {}

    /** «Кто смотрит?» is open: no banner and no checks; the pick asks again ([OfferCheckReason.PROFILE_CHOSEN]). */
    var picking: Boolean = false
        set(value) {
            val was = field
            field = value
            if (value && !was) {
                generation++
                hideUnanswered()
            }
        }

    private var api: SendToApi? = null
    private var apiKey: Any? = null
    private val seen = HashSet<Long>()
    private var running: Deferred<Unit>? = null
    private var again = false
    private var expiry: Job? = null

    /** The server's answer to the «Смотреть» that waits, and whether the viewer gave that wait up (Back). */
    private var accepting: Deferred<Result<AcceptedOffer>>? = null
    private var abandoned = false

    /** Grows on every profile change and picker: an answer that comes back after it is dropped. */
    private var generation = 0

    /**
     * The signed-in profile's calls, under [key] (its token); null when nobody is signed in. Another key hides the
     * last profile's offer (whoever is signed in next may still be shown it); the same key again changes nothing.
     */
    fun setApi(api: SendToApi?, key: Any?) {
        if (key == apiKey && (api == null) == (this.api == null)) return
        generation++
        hideUnanswered()
        this.api = api
        apiKey = key
    }

    /**
     * Asks the server for the TV's offer, unless a profile is being picked. Returns when the answer is in (and, when a
     * check was already running, when that one and its repeat are done).
     */
    suspend fun check(@Suppress("UNUSED_PARAMETER") reason: OfferCheckReason) {
        if (api == null || picking) return
        running?.let { job ->
            again = true
            job.await()
            return
        }
        // Started once it is recorded: an answer that came at once must not leave a finished job behind as running.
        val job = scope.async(start = CoroutineStart.LAZY) { runChecks() }
        running = job
        job.await()
    }

    private suspend fun runChecks() {
        try {
            do {
                again = false
                fetch()
            } while (again && api != null && !picking)
        } finally {
            running = null
        }
    }

    private suspend fun fetch() {
        val api = api ?: return
        val asked = generation
        val offer = try {
            api.pending()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // offline, a failing server, or 401 (the session's own business): the next check asks again
        }
        if (asked != generation || picking) return
        apply(offer)
    }

    private fun apply(offer: Offer?) {
        val expiresAt = offer?.expiresAtMs
        if (offer == null || !offer.isPlayable || expiresAt == null || expiresAt <= clock.nowMs()) {
            // None any more (answered on another TV session, replaced, expired).
            if (currentFlow.value != null) hide()
            return
        }
        if (currentFlow.value?.id == offer.id) {
            currentFlow.value = offer
            return
        }
        if (offer.id in seen) {
            if (currentFlow.value != null) hide()
            return
        }
        seen += offer.id
        show(offer, expiresAt)
    }

    private fun show(offer: Offer, expiresAt: Long) {
        currentFlow.value = offer
        expiry?.cancel()
        val wait = expiresAt - clock.nowMs()
        expiry = scope.launch {
            if (wait > 0) clock.sleep(wait)
            if (currentFlow.value?.id == offer.id) hide()
        }
    }

    private fun hide() {
        expiry?.cancel()
        expiry = null
        currentFlow.value = null
    }

    /** Hidden without an answer (another profile, the picker): it may be shown again. */
    private fun hideUnanswered() {
        currentFlow.value?.let { seen -= it.id }
        hide()
    }

    /**
     * An event of the stream: `sendto.offered` asks for the offer; `sendto.cleared` of the offer on screen (answered
     * elsewhere, or replaced by a newer one) hides it.
     */
    fun onEvent(event: ServerEvent) {
        when (event.type) {
            ServerEvent.SENDTO_OFFERED -> scope.launch { check(OfferCheckReason.EVENT) }
            ServerEvent.SENDTO_CLEARED -> {
                val data = event.decoded<SendtoEventData>() ?: return
                seen += data.id
                if (currentFlow.value?.id == data.id) hide()
            }
        }
    }

    /**
     * «Смотреть»: the server takes the place over for the TV's profile, then [player] plays it from there. A refusal of
     * the server (403, 409, a gone offer) closes the banner and goes to [onFailure] with the server's text; a server fault
     * (5xx) or a failure to reach the server goes there too but keeps the banner, so it can be pressed again.
     */
    suspend fun watch(player: OfferPlayer): AcceptedOffer? {
        val offer = currentFlow.value ?: return null
        val api = api ?: return null
        if (answeringFlow.value) return null
        answeringFlow.value = true
        abandoned = false
        // The call runs in a job of its own, so [abandonWatch] can end the wait without ending the caller's.
        val call = scope.async {
            try {
                Result.success(api.accept(offer.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        accepting = call
        val result = try {
            call.await()
        } catch (e: CancellationException) {
            // Gave up by the viewer: nothing plays. Anything else is the caller's own cancellation.
            call.cancel()
            if (abandoned && currentCoroutineContext().isActive) return null
            throw e
        } finally {
            accepting = null
            answeringFlow.value = false
        }
        // Gave up just as the answer arrived: the server took the place over, but nothing plays.
        if (abandoned) return null
        val accepted = result.getOrElse { e ->
            // A refusal (4xx) is final: the banner closes. A server fault (502 from the addon, 503 from the title service)
            // and a failure to reach the server leave the offer as it is: the banner stays, to be pressed again.
            if (e is ApiException && e.status in 400..499 && currentFlow.value?.id == offer.id) hide()
            onFailure(e)
            return null
        }
        if (currentFlow.value?.id == offer.id) hide()
        val startAtMs = accepted.positionMs.coerceAtLeast(0)
        val item = accepted.item
        val online = accepted.online
        when {
            item != null -> player.playItem(item.id, startAtMs, offer)
            online != null -> player.runOnline(online.addon, online.runRequest(startAtMs / 1000.0), offer)
        }
        return accepted
    }

    /** «Не сейчас»: the banner closes and the server drops the offer. Nothing while «Смотреть» waits for its answer. */
    suspend fun notNow() {
        // While «Смотреть» waits for its answer, a second press (focus moved meanwhile) never declines.
        if (answeringFlow.value) return
        decline()
    }

    /**
     * Back while «Смотреть» waits for the server: the wait is given up and the banner closes as «Не сейчас». Nothing
     * plays afterwards, even if the server's answer was already on its way. With no wait it is [notNow].
     */
    suspend fun abandonWatch() {
        val call = accepting
        if (call != null || answeringFlow.value) {
            abandoned = true
            call?.cancel()
        }
        decline()
    }

    private suspend fun decline() {
        val offer = currentFlow.value ?: return
        hide()
        try {
            api?.decline(offer.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // It expires on the server by itself.
        }
    }
}
