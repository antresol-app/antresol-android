package app.antresol.core.reading

import app.antresol.core.api.attempt
import app.antresol.core.model.ProgressUpdate
import app.antresol.core.playback.PendingWrites
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Saves the place in a text book: [delayMs] after the reader moves (on the reader's [scope]), and at once when the app
 * goes to the background or the book closes. Every write runs on [appScope], so it outlives the screen, one at a time and
 * always with the newest place, and is tracked in [pendingWrites] for the page behind the reader. [write] should send as
 * the profile that opened the book.
 */
class LocatorProgressSaver(
    private val scope: CoroutineScope,
    private val appScope: CoroutineScope,
    private val pendingWrites: PendingWrites,
    private val delayMs: Long,
    private val write: suspend (ProgressUpdate) -> Unit,
) {
    @Volatile
    private var latest: ReadingPosition? = null

    @Volatile
    private var sent: ReadingPosition? = null

    /** Counts [forget]: a write that was under way then does not count for what follows. */
    private var generation = 0
    private var timer: Job? = null
    private val lock = Mutex()
    private var failures = 0
    private val failed = MutableStateFlow(false)

    /** Two writes in a row did not reach the server. */
    val failing: StateFlow<Boolean> = failed.asStateFlow()

    /** A move the server does not have yet. */
    val unsent: Boolean get() = latest.let { it != null && it != sent }

    fun moved(position: ReadingPosition) {
        latest = position
        timer?.cancel()
        timer = scope.launch {
            delay(delayMs)
            send()
        }
    }

    /** The app goes to the background or the book closes: what is not saved yet is saved now. */
    fun flush() {
        timer?.cancel()
        send()
    }

    /** Another device has read on: none of the moves so far is to be sent any more. */
    fun forget() {
        timer?.cancel()
        latest = null
        sent = null
        generation++
    }

    /** A failed write is retried with the next move or flush. */
    private fun send() {
        if (!unsent) return
        pendingWrites.track(
            appScope.launch {
                lock.withLock {
                    val position = latest
                    if (position == null || position == sent) return@withLock
                    val from = generation
                    val ok = attempt { write(ProgressUpdate(locator = position.locator, fraction = position.fraction)) } != null
                    if (ok && from == generation) sent = position
                    failures = if (ok) 0 else failures + 1
                    failed.value = failures >= FAILURES_BEFORE_NOTE
                }
            },
        )
    }

    private companion object {
        const val FAILURES_BEFORE_NOTE = 2
    }
}
