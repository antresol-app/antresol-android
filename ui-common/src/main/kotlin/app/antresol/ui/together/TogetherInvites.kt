package app.antresol.ui.together

import app.antresol.core.events.ServerEvent
import app.antresol.core.events.TogetherInvitedEventData
import app.antresol.core.events.TogetherSessionEventData
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherProfile
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** An invitation to watch together, as the banner shows it: «<from> зовёт смотреть «<title>»». */
data class TogetherInvitation(val sessionId: Long, val itemId: Long, val title: String, val from: TogetherProfile)

/**
 * The invitations to watch together, for the banner: asks the server for the sessions this profile is asked to (when the
 * event stream connects, and when a session changes or ends), takes `together.invited` as it comes, holds the one the
 * banner shows and answers it. Used on the main thread; one for the app, whichever screen is on top.
 *
 * - «Позже» (and an invitation accepted or out of date) is not shown again; «Позже» only hides it: the invitation stands on
 *   the server (so the others still see this profile as asked), it is not declined.
 * - It joins nothing: «Смотреть» gives the invitation to the player, which joins the session (a join is repeatable). A link to
 *   a session ([offerLink]) is no more than an invitation: it shows the banner, and joining takes a tap.
 * - The events of the session the player is in (`together.changed`, `together.ended`) go on to [sessionEvents].
 *
 * A `401` needs nothing here: the client reports it to the session, which ends it if `/api/me` agrees.
 */
class TogetherInvites(private val scope: CoroutineScope) {
    private val currentFlow = MutableStateFlow<TogetherInvitation?>(null)

    /** The invitation on screen, if any. */
    val current: StateFlow<TogetherInvitation?> = currentFlow.asStateFlow()

    /** The events of the session the player is in (`together.changed`, `together.ended`); null while none. */
    var sessionEvents: ((ServerEvent) -> Unit)? = null

    private var api: TogetherApi? = null
    private val apiFlow = MutableStateFlow<TogetherApi?>(null)
    private var apiKey: Any? = null
    private var meId = 0L
    private val answered = HashSet<Long>()
    private var asking = false
    private var again = false

    /** Grows on every profile change: an answer that comes back after it is dropped. */
    private var generation = 0

    /** The signed-in profile's calls, under [key] (its token); null when nobody is. Another key forgets the last profile's invitations. */
    fun setApi(api: TogetherApi?, key: Any?, meId: Long = 0) {
        if (key == apiKey && meId == this.meId && (api == null) == (this.api == null)) return
        generation++
        currentFlow.value = null
        answered.clear()
        this.api = api
        this.apiKey = key
        this.meId = meId
        apiFlow.value = api
    }

    /**
     * A link to session [sessionId] (`antresol://together/<id>`, which any app can send): the banner asks to watch it, with
     * whoever asked and the title, and nothing is joined until the viewer taps «Смотреть». Waits for the profile's calls
     * (the caller bounds the wait); a session that cannot be read (not this profile's, over) shows nothing.
     */
    suspend fun offerLink(sessionId: Long) {
        val api = apiFlow.filterNotNull().first()
        val asked = generation
        val view = try {
            api.session(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (asked != generation || view.item.id <= 0) return
        answered -= sessionId
        currentFlow.value = view.toInvitation()
    }

    /**
     * Asks the server for the sessions this profile is asked to. One request at a time: a check asked for while one runs
     * makes that one ask once more after it.
     */
    suspend fun check() {
        if (api == null) return
        if (asking) {
            again = true
            return
        }
        asking = true
        try {
            do {
                again = false
                fetch()
            } while (again && api != null)
        } finally {
            asking = false
        }
    }

    private suspend fun fetch() {
        val api = api ?: return
        val asked = generation
        val sessions = try {
            api.mine()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // offline, an older server, a failing one, or 401 (the session's own business): the next check asks again
        }
        if (asked != generation) return
        val standing = sessions.filter { it.id !in answered && it.isAsking(meId) }
        val shown = currentFlow.value
        currentFlow.value = when {
            standing.isEmpty() -> null
            // the one on screen stays while it stands; otherwise the newest
            shown != null && standing.any { it.id == shown.sessionId } -> shown
            else -> standing.maxBy { it.id }.toInvitation()
        }
    }

    /** `together.invited` shows the banner at once; a session that changed or ended asks what still stands; the player's own events go on. */
    fun onEvent(event: ServerEvent) {
        when (event.type) {
            ServerEvent.TOGETHER_INVITED -> {
                val data = event.decoded<TogetherInvitedEventData>() ?: return
                if (data.sessionId in answered || data.item.id <= 0) return
                currentFlow.value = TogetherInvitation(data.sessionId, data.item.id, data.item.title, data.from)
            }
            ServerEvent.TOGETHER_CHANGED, ServerEvent.TOGETHER_ENDED -> {
                val data = event.decoded<TogetherSessionEventData>()
                if (data != null && event.type == ServerEvent.TOGETHER_ENDED && currentFlow.value?.sessionId == data.sessionId) {
                    currentFlow.value = null
                }
                sessionEvents?.invoke(event)
                scope.launch { check() }
            }
        }
    }

    /** «Смотреть»: the banner closes and the invitation is given to the player (null when it was gone). */
    fun accept(): TogetherInvitation? {
        val shown = currentFlow.value ?: return null
        answered += shown.sessionId
        currentFlow.value = null
        return shown
    }

    /** «Позже»: the banner closes and the invitation is not shown again; the server is not told (it is no refusal). */
    fun later() {
        val shown = currentFlow.value ?: return
        answered += shown.sessionId
        currentFlow.value = null
    }

    private fun TogetherSessionView.isAsking(me: Long): Boolean =
        members.any { it.id == me && it.status == TogetherStatus.INVITED }

    private fun TogetherSessionView.toInvitation() =
        TogetherInvitation(id, item.id, item.title, from ?: host)
}
