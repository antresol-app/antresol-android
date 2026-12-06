package app.antresol.core.events

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** How long the event stream waits before it connects again. */
object Reconnect {
    /** The first wait when the stream said nothing (`retry:`). */
    val INITIAL_DELAY: Duration = 1.seconds

    /** No wait is longer than this, whatever the count. */
    val MAX_DELAY: Duration = 60.seconds

    /**
     * The wait before attempt [attempt] (0 is the first one after a connection): the stream's own `retry:`
     * ([retryMs]) or one second, doubled for every failed attempt, at most a minute.
     * 1, 2, 4, 8, 16, 32, 60, 60 … without a `retry:`.
     */
    fun delay(attempt: Int, retryMs: Int?): Duration {
        var delay = if (retryMs != null && retryMs > 0) retryMs.milliseconds else INITIAL_DELAY
        var step = 0
        while (step < attempt && delay < MAX_DELAY) {
            delay *= 2
            step++
        }
        return minOf(delay, MAX_DELAY)
    }
}
