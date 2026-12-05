package app.antresol.core.playback

import app.antresol.core.api.ApiException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * A subtitle track's text as the server has it now (`AntresolClient.subtitlePart`): while it still
 * extracts the track from the video, the cues read so far, [partial], to be asked for again after
 * [retryAfterSec].
 */
class SubtitlePart(val text: String, val partial: Boolean, val retryAfterSec: Long? = null)

/**
 * Asking for the subtitles of a file the server has not extracted yet. The first extraction of an
 * embedded track reads the whole video (minutes): meanwhile the server answers 503 while it has no
 * cue, then the cues so far, marked partial. Taking such an answer for the track leaves the lines
 * where the extraction was, for as long as the player holds on to it.
 */
object SubtitleFetch {
    /** Asks that come to nothing (a 503 to wait out, a timeout) before the first answer is given up. */
    const val FIRST_ATTEMPTS = 6

    /** Failed asks in a row after which a track already shown is let go. */
    const val MAX_FAILURES = 6
    private const val MIN_WAIT_SEC = 1L
    private const val MAX_WAIT_SEC = 30L
    private const val DEFAULT_WAIT_SEC = 5L

    /**
     * Whether asking again may bring the answer: no answer came, or the server had trouble, timed out or
     * limited the rate. Not for a missing or forbidden track, or a sign-in that is gone.
     */
    fun retryable(e: IOException): Boolean =
        e !is ApiException || e.status >= 500 || e.status == 408 || e.status == 429

    /** The pause after the n-th failed ask in a row (n from 1): 3, 6, 12, 24, 30 s. */
    fun backoffSec(failures: Int): Long = (3L shl (failures - 1).coerceIn(0, 4)).coerceAtMost(MAX_WAIT_SEC)

    /**
     * The first answer: a 503 is asked again after its `Retry-After`, a timeout or a lost connection
     * after a growing pause; past [FIRST_ATTEMPTS] of them it is the error. Any other error is.
     */
    suspend fun first(
        ask: suspend () -> SubtitlePart,
        pause: suspend (Long) -> Unit = { delay(it * 1_000) },
    ): SubtitlePart {
        var attempt = 0
        while (true) {
            try {
                return ask()
            } catch (e: ApiException) {
                val wait = e.retryAfterSec ?: throw e
                if (++attempt >= FIRST_ATTEMPTS) throw e
                pause(wait.coerceIn(MIN_WAIT_SEC, MAX_WAIT_SEC))
            } catch (e: IOException) {
                if (++attempt >= FIRST_ATTEMPTS) throw e
                pause(backoffSec(attempt))
            }
        }
    }

    /**
     * Asks again after [from] (a partial answer) until the track is whole: [onPart] sees each partial
     * answer, the whole text is returned. What was shown stays when an ask fails: it is asked again
     * after a growing pause (or the server's `Retry-After`), and the error is thrown after
     * [MAX_FAILURES] failed asks in a row, or at once for a track that is missing or forbidden. A 503
     * with a `Retry-After` (the server still at work) is not a failure.
     */
    suspend fun whole(
        from: SubtitlePart,
        ask: suspend () -> SubtitlePart,
        onPart: suspend (String) -> Unit = {},
        pause: suspend (Long) -> Unit = { delay(it * 1_000) },
    ): String {
        var last = from
        var failures = 0
        var wait = (last.retryAfterSec ?: DEFAULT_WAIT_SEC).coerceIn(MIN_WAIT_SEC, MAX_WAIT_SEC)
        while (last.partial) {
            pause(wait)
            try {
                last = ask()
                failures = 0
                wait = (last.retryAfterSec ?: DEFAULT_WAIT_SEC).coerceIn(MIN_WAIT_SEC, MAX_WAIT_SEC)
                if (last.partial) onPart(last.text)
            } catch (e: IOException) {
                val busy = e is ApiException && e.status == 503 && e.retryAfterSec != null
                if (!busy && (!retryable(e) || ++failures >= MAX_FAILURES)) throw e
                wait = (e as? ApiException)?.retryAfterSec?.coerceIn(MIN_WAIT_SEC, MAX_WAIT_SEC) ?: backoffSec(failures)
            }
        }
        return last.text
    }
}
