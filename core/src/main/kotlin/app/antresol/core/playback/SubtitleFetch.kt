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
    /** 503s waited out before the first answer (about the server's own wait for the extraction, each). */
    const val FIRST_ATTEMPTS = 6
    private const val MIN_WAIT_SEC = 1L
    private const val MAX_WAIT_SEC = 30L

    /** The first answer: a 503 is asked again after its `Retry-After`; past [FIRST_ATTEMPTS] it is the error. */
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
            }
        }
    }

    /**
     * Asks again after [from] (a partial answer) until the track is whole: [onPart] sees each partial
     * answer, the whole text is returned. A failed ask is asked again: what was shown stays.
     */
    suspend fun whole(
        from: SubtitlePart,
        ask: suspend () -> SubtitlePart,
        onPart: suspend (String) -> Unit = {},
        pause: suspend (Long) -> Unit = { delay(it * 1_000) },
    ): String {
        var last = from
        while (last.partial) {
            pause((last.retryAfterSec ?: DEFAULT_WAIT_SEC).coerceIn(MIN_WAIT_SEC, MAX_WAIT_SEC))
            try {
                last = ask()
                if (last.partial) onPart(last.text)
            } catch (e: IOException) {
                last = SubtitlePart(last.text, partial = true, retryAfterSec = (e as? ApiException)?.retryAfterSec ?: last.retryAfterSec)
            }
        }
        return last.text
    }

    private const val DEFAULT_WAIT_SEC = 5L
}
