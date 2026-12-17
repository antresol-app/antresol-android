package app.antresol.ui.together

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherPerson
import app.antresol.core.together.TogetherSessionView
import kotlinx.coroutines.CancellationException

/**
 * The sheet that asks others to watch the title with this profile (a row of avatars): who may be asked (those whose
 * profile may watch it are ticked by a tap; the others are grey, and a tap on one says why), and «Позвать (N)».
 * Used on the main thread.
 */
class TogetherInviteModel(
    private val api: TogetherApi,
    /** The title they are asked to. */
    val itemId: Long,
    /** Where the film is now, in seconds: «с 1:12:40». */
    val positionSec: Double,
    /** Asks [people] to [itemId] and takes this profile into it: the new session. */
    private val start: suspend (List<Long>) -> TogetherSessionView,
) {
    /** The profiles that may be asked, those who may not with their reason; empty until [load]. */
    var people: List<TogetherPerson> by mutableStateOf(emptyList())
        private set

    var loading: Boolean by mutableStateOf(true)
        private set

    /** The list could not be read. */
    var failed: Throwable? by mutableStateOf(null)
        private set

    var selected: Set<Long> by mutableStateOf(emptySet())
        private set

    /** What a tap on a grey face (or on a fourth one) says; the screen shows it for a few seconds. */
    var reason: Reason? by mutableStateOf(null)
        private set

    /** Why a face did not take a tick. */
    sealed interface Reason {
        /** [name] may not watch the title; [why] is the server's reason, null when it gave none. */
        data class Cannot(val name: String, val why: String?) : Reason

        /** A session holds four, this profile included. */
        data object Full : Reason
    }

    /** What the start said when the server refused it. */
    var refusal: Throwable? by mutableStateOf(null)
        private set

    var calling: Boolean by mutableStateOf(false)
        private set

    /** «Позвать (N)». */
    val count: Int get() = selected.size

    suspend fun load() {
        loading = true
        failed = null
        try {
            people = api.people(itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = e
        } finally {
            loading = false
        }
    }

    /** A tap on [person]: ticks it, or unticks it; a grey one says why it is grey. */
    fun toggle(person: TogetherPerson) {
        if (calling) return
        refusal = null
        when {
            !person.ok -> reason = Reason.Cannot(person.name, person.reason?.takeIf { it.isNotBlank() })
            person.id in selected -> {
                selected -= person.id
                reason = null
            }
            selected.size >= MAX_ASKED -> reason = Reason.Full
            else -> {
                selected += person.id
                reason = null
            }
        }
    }

    /** The reason is shown long enough. */
    fun clearReason() {
        reason = null
    }

    /** «Позвать»: starts the session. Null when the server refused (its words are in [refusal]). */
    suspend fun call(): TogetherSessionView? {
        if (calling || selected.isEmpty()) return null
        calling = true
        refusal = null
        try {
            return start(people.filter { it.id in selected }.map { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            refusal = e
            return null
        } finally {
            calling = false
        }
    }

    companion object {
        /** A session holds four, this profile included. */
        const val MAX_ASKED = 3
    }
}
