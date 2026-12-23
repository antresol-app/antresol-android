package app.antresol.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * The changes a page shows at once and sends to the server (its buttons), and the reads of the page beside them. A read that
 * began before a change, or while one was on its way, may bring the value from before it and would undo it on the screen:
 * [read] asks again then.
 */
class PageWrites {
    private val sending = MutableStateFlow(0)
    private var made = 0

    /** A change is on its way to the server. */
    val inFlight: Boolean get() = sending.value > 0

    /** A change shows on the page and is being sent; [end] once the server answered. */
    fun begin() {
        made++
        sending.value++
    }

    fun end() {
        sending.value--
    }

    /** The page by [fetch], as the server has it after every change made meanwhile; a failure is returned as it is. */
    suspend fun <T> read(fetch: suspend () -> LoadState<T>): LoadState<T> {
        while (true) {
            sending.first { it == 0 }
            val before = made
            val fresh = fetch()
            if (made == before || fresh !is LoadState.Ready) return fresh
        }
    }
}
