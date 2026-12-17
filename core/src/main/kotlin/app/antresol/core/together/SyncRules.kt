package app.antresol.core.together

import kotlin.math.abs
import kotlin.math.max

// The rules every client follows to keep one title in step: where the shared position is now, and how a client that is
// off it catches up. The numbers are the same on the web, on iPhone and here.

/** Drift under this (seconds) is left alone. */
const val SYNC_IGNORE_DRIFT_SEC = 0.15

/** Drift over this (seconds) is a seek; from [SYNC_IGNORE_DRIFT_SEC] up to it the speed is nudged. */
const val SYNC_SEEK_DRIFT_SEC = 2.0

/** A speed nudge ends when the drift is under this (seconds). */
const val SYNC_RELEASE_DRIFT_SEC = 0.05

/** The speed of a client that is ahead of the shared position. */
const val SYNC_RATE_SLOW = 0.95

/** The speed of a client that is behind it. */
const val SYNC_RATE_FAST = 1.05

/** Somebody buffering for longer than this (seconds) pauses everyone, with «Ждём <имя>…». */
const val SYNC_BUFFER_WAIT_SEC = 1.0

/** «Начать без него» shows after this (milliseconds) of waiting. */
const val SYNC_START_WITHOUT_MS = 20_000L

/** What a client does to follow the shared position. */
sealed interface Correction {
    /** Nothing to do (and a speed nudge in force ends: see [correction]). */
    data object None : Correction

    /** Play at [rate] (0.95 or 1.05) until the position matches. */
    data class Rate(val rate: Double) : Correction

    /** Jump to [to], seconds in the title. */
    data class Seek(val to: Double) : Correction
}

/**
 * Where the title should be now, in seconds: the state's [TogetherState.position], moved on by the time since
 * [TogetherState.atMs] at [TogetherState.rate] when it plays. [nowServerMs] is the server's clock (this device's plus
 * the offset of [estimateOffset]); a clock that is a little behind the state's moment adds nothing, and a title never
 * starts before its start.
 */
fun expectedPosition(s: TogetherState, nowServerMs: Long): Double {
    if (!s.playing) return max(0.0, s.position)
    val elapsedSec = max(0L, nowServerMs - s.atMs) / 1000.0
    return max(0.0, s.position + elapsedSec * s.rate)
}

/**
 * What to do when this client is at [local] seconds and should be at [expected]: nothing when the drift is under
 * 150 ms; a speed of 0.95 (ahead) or 1.05 (behind) from 150 ms to 2 s; a seek to [expected] over 2 s.
 *
 * Stateless, so a nudge that was begun ends only when the caller says it is in force with [rateActive]: it then goes
 * on while the drift is 50 ms or more (not only 150 ms) and [Correction.None] means the speed goes back to 1.0.
 */
fun correction(local: Double, expected: Double, rateActive: Boolean = false): Correction {
    val drift = local - expected
    val size = abs(drift)
    if (size > SYNC_SEEK_DRIFT_SEC) return Correction.Seek(expected)
    val floor = if (rateActive) SYNC_RELEASE_DRIFT_SEC else SYNC_IGNORE_DRIFT_SEC
    if (size < floor) return Correction.None
    return Correction.Rate(if (drift > 0) SYNC_RATE_SLOW else SYNC_RATE_FAST)
}

/**
 * The offset of the server's clock from this device's, in milliseconds (add it to this device's time to get the
 * server's): the median over [samples] of `serverMs - (sentMs + recvMs) / 2`, so a slow round trip or two do not
 * move it. 0 without samples.
 */
fun estimateOffset(samples: List<ClockSample>): Double {
    if (samples.isEmpty()) return 0.0
    val offsets = samples.map { it.serverMs - (it.sentMs + it.recvMs) / 2.0 }.sorted()
    val mid = offsets.size / 2
    return if (offsets.size % 2 == 1) offsets[mid] else (offsets[mid - 1] + offsets[mid]) / 2.0
}
