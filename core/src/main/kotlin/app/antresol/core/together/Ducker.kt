package app.antresol.core.together

import kotlin.math.max
import kotlin.math.min

/** The incoming voice's level (RMS, 0..1) from which somebody counts as speaking. */
const val DUCK_LEVEL_THRESHOLD = 0.04

/** Speech is kept for this long (milliseconds) after the last loud reading, so the gaps between words do not end it. */
const val DUCK_HOLD_MS = 200L

/**
 * How long another member's voice has to stay at [DUCK_LEVEL_THRESHOLD] or more, without a gap, before it ducks the film
 * (milliseconds): a short leak of the film through somebody's microphone is not speech. The phone gives it to [Ducker].
 */
const val DUCK_REMOTE_SUSTAIN_MS = 200L

/** The film goes from full to [duckGain] in this time (milliseconds); the ramp is as steep for a shallower dip. */
const val DUCK_ATTACK_MS = 150L

/** The film comes back this long (milliseconds) after speech ended… */
const val DUCK_SILENCE_MS = 800L

/** …and goes from [duckGain] to full in this time (milliseconds). */
const val DUCK_RELEASE_MS = 600L

/**
 * Turns the film down while somebody speaks. Feed it the level of the incoming voice ([remoteLevel], one reading per
 * track or the loudest of them) and of this device's microphone ([selfLevel]) with the time of the reading, and call
 * [tick] now and then (a frame, a timer) so a ramp runs on while nobody speaks; [apply] gets the new gain (1.0 = the
 * film as the viewer set it, so multiply it into the player's own volume) whenever it changes.
 *
 * - A reading at [DUCK_LEVEL_THRESHOLD] or more is speech, kept for [DUCK_HOLD_MS] after it. With a [remoteSustainMs] above 0
 *   another member's voice starts to count only after it has been at the threshold, without a gap, for that long (a voice that is
 *   already counted goes on with every reading at the threshold); this device's own voice never waits.
 * - Another member's speech: gain goes to [duckGain] of the [balance] in [DUCK_ATTACK_MS]; this device's own: to [selfDuckGain];
 *   both: the lower one. The balance can be moved at any time with [setBalance]; the ramp runs on to the new target.
 * - After [DUCK_SILENCE_MS] without speech (counted from the end of the hold) the gain goes back to 1.0 in
 *   [DUCK_RELEASE_MS]; before that it stays where it is.
 * - A ramp is as steep as the full one, so a short step takes proportionally less; time is in milliseconds on any
 *   monotonic clock, and a reading or tick from the past is read as now.
 *
 * Not thread-safe: call it from one thread (the one the player's volume is set on).
 */
class Ducker(
    private val remoteSustainMs: Long = 0,
    balance: Double = BALANCE_DEFAULT,
    private val apply: (gain: Double) -> Unit,
) {
    /** The viewer's balance of the film and the voices (0..1) the dips are taken from. */
    var balance: Double = clampBalance(balance)
        private set

    /** Moves the balance at [nowMs]: what ran till now ran by the old one, the ramp heads for the new target from here. */
    fun setBalance(balance: Double, nowMs: Long) {
        advance(nowMs)
        this.balance = clampBalance(balance)
        publish()
    }

    /** The gain now, as of the last call. */
    var gain: Double = 1.0
        private set

    private var applied = 1.0
    private var cursor: Long? = null
    private var remoteLoudAt: Long? = null
    private var remoteAboveSince: Long? = null
    private var selfLoudAt: Long? = null

    fun remoteLevel(level: Double, nowMs: Long) {
        val now = advance(nowMs)
        if (level >= DUCK_LEVEL_THRESHOLD) {
            val since = remoteAboveSince ?: now.also { remoteAboveSince = it }
            // a voice that counts goes on with every loud reading; a new one has to last
            if (speaking(remoteLoudAt, now) || now - since >= remoteSustainMs) remoteLoudAt = now
        } else {
            remoteAboveSince = null
        }
        publish()
    }

    fun selfLevel(level: Double, nowMs: Long) {
        val now = advance(nowMs)
        if (level >= DUCK_LEVEL_THRESHOLD) selfLoudAt = now
        publish()
    }

    fun tick(nowMs: Long) {
        advance(nowMs)
        publish()
    }

    private fun publish() {
        if (gain != applied) {
            applied = gain
            apply(gain)
        }
    }

    /** Runs the gain on to [nowMs] (the state is the same between two calls, so it runs by pieces); returns the time it reached. */
    private fun advance(nowMs: Long): Long {
        val from = cursor
        if (from == null) {
            cursor = nowMs
            return nowMs
        }
        if (nowMs <= from) return from
        var t: Long = from
        while (t < nowMs) {
            val next = min(nowMs, nextChangeAfter(t))
            gain = approach(gain, targetAt(t), next - t)
            t = next
        }
        cursor = nowMs
        return nowMs
    }

    private fun speaking(loudAt: Long?, t: Long) = loudAt != null && t < loudAt + DUCK_HOLD_MS

    /** When nobody has spoken any more: the end of the later hold. Null when nobody ever spoke. */
    private fun silentSince(): Long? {
        val last = listOfNotNull(remoteLoudAt, selfLoudAt).maxOrNull() ?: return null
        return last + DUCK_HOLD_MS
    }

    /** Where the gain heads at [t]; the gain itself while it waits out the silence. */
    private fun targetAt(t: Long): Double = when {
        speaking(remoteLoudAt, t) -> duckGain(balance)
        speaking(selfLoudAt, t) -> selfDuckGain(balance)
        else -> {
            val since = silentSince()
            if (since == null || t >= since + DUCK_SILENCE_MS) 1.0 else gain
        }
    }

    /** The next moment after [t] at which [targetAt] may change. */
    private fun nextChangeAfter(t: Long): Long {
        val candidates = listOfNotNull(
            remoteLoudAt?.plus(DUCK_HOLD_MS),
            selfLoudAt?.plus(DUCK_HOLD_MS),
            silentSince()?.plus(DUCK_SILENCE_MS),
        )
        return candidates.filter { it > t }.minOrNull() ?: Long.MAX_VALUE
    }

    private fun approach(from: Double, to: Double, dtMs: Long): Double {
        val swing = 1.0 - duckGain(balance)
        return if (to < from) {
            max(to, from - swing / DUCK_ATTACK_MS * dtMs)
        } else {
            min(to, from + swing / DUCK_RELEASE_MS * dtMs)
        }
    }
}
