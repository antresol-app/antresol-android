package app.antresol.core.together

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the shared position is, how a client follows it, and the server's clock: the numbers every platform shares. */
class SyncRulesTest {
    private fun state(position: Double = 100.0, playing: Boolean = true, rate: Double = 1.0, atMs: Long = 50_000) =
        TogetherState(itemId = 7, position = position, rate = rate, playing = playing, atMs = atMs, by = 2, seq = 3)

    // expectedPosition

    @Test
    fun expectedPositionOfAPausedStateDoesNotMove() {
        assertEquals(100.0, expectedPosition(state(playing = false), 80_000), 1e-9)
    }

    @Test
    fun expectedPositionOfAPlayingStateAdvancesWithTheServersClock() {
        assertEquals(100.0, expectedPosition(state(), 50_000), 1e-9)
        assertEquals(102.5, expectedPosition(state(), 52_500), 1e-9)
    }

    @Test
    fun expectedPositionAdvancesAtTheStatesRate() {
        assertEquals(105.0, expectedPosition(state(rate = 1.5), 53_333 + 1), 1e-2)
        assertEquals(110.0, expectedPosition(state(rate = 2.0), 55_000), 1e-9)
    }

    @Test
    fun aClockBehindTheStatesMomentAddsNothing() {
        assertEquals(100.0, expectedPosition(state(), 49_000), 1e-9)
    }

    @Test
    fun theTitleNeverStartsBeforeItsStart() {
        assertEquals(0.0, expectedPosition(state(position = -3.0, playing = false), 0), 1e-9)
    }

    // correction

    @Test
    fun correctionAtOneHundredMsDoesNothing() {
        assertEquals(Correction.None, correction(10.1, 10.0))
        assertEquals(Correction.None, correction(10.0, 10.1))
    }

    @Test
    fun correctionAtHalfASecondNudgesTheSpeed() {
        assertEquals(Correction.Rate(1.05), correction(10.0, 10.5))
        assertEquals(Correction.Rate(0.95), correction(10.5, 10.0))
    }

    @Test
    fun correctionJustUnderTwoSecondsStillNudgesTheSpeed() {
        assertEquals(Correction.Rate(1.05), correction(10.0, 11.9))
        assertEquals(Correction.Rate(0.95), correction(11.9, 10.0))
    }

    @Test
    fun correctionOverTwoSecondsSeeksToTheExpectedPosition() {
        assertEquals(Correction.Seek(12.5), correction(10.0, 12.5))
        assertEquals(Correction.Seek(10.0), correction(12.5, 10.0))
    }

    @Test
    fun theThresholdsThemselvesBelongToTheNudge() {
        assertEquals(Correction.Rate(1.05), correction(10.0, 10.15))
        assertEquals(Correction.Rate(1.05), correction(10.0, 12.0))
        assertEquals(Correction.Seek(12.0001), correction(10.0, 12.0001))
    }

    @Test
    fun aNudgeInForceGoesOnUntilTheDriftIsUnderFiftyMs() {
        assertEquals(Correction.None, correction(10.1, 10.0))
        assertEquals(Correction.Rate(0.95), correction(10.1, 10.0, rateActive = true))
        assertEquals(Correction.Rate(1.05), correction(10.0, 10.06, rateActive = true))
        assertEquals(Correction.None, correction(10.0, 10.04, rateActive = true))
        assertEquals(Correction.Seek(13.0), correction(10.0, 13.0, rateActive = true))
    }

    @Test
    fun theRatesAndLimitsAreThePlansNumbers() {
        assertEquals(0.95, SYNC_RATE_SLOW, 0.0)
        assertEquals(1.05, SYNC_RATE_FAST, 0.0)
        assertEquals(0.15, SYNC_IGNORE_DRIFT_SEC, 0.0)
        assertEquals(2.0, SYNC_SEEK_DRIFT_SEC, 0.0)
        assertEquals(0.05, SYNC_RELEASE_DRIFT_SEC, 0.0)
        assertEquals(1.0, SYNC_BUFFER_WAIT_SEC, 0.0)
        assertEquals(20_000L, SYNC_START_WITHOUT_MS)
    }

    // estimateOffset

    /** A round trip of [rtt] ms that left at [sent] and was answered at the server time that makes the offset [offset]. */
    private fun sample(sent: Long, rtt: Long, offset: Long) =
        ClockSample(sentMs = sent, serverMs = sent + rtt / 2 + offset, recvMs = sent + rtt)

    @Test
    fun estimateOffsetOfOneSampleIsItsOffset() {
        assertEquals(1_500.0, estimateOffset(listOf(sample(10_000, 40, 1_500))), 1e-9)
    }

    @Test
    fun estimateOffsetIgnoresAnOutlier() {
        val samples = listOf(
            sample(1_000, 40, 1_500),
            sample(2_000, 44, 1_502),
            sample(3_000, 900, 1_900), // a slow answer that landed asymmetric
            sample(4_000, 38, 1_498),
            sample(5_000, 42, 1_501),
        )
        assertEquals(1_501.0, estimateOffset(samples), 1e-9)
    }

    @Test
    fun estimateOffsetOfAnEvenCountIsTheMeanOfTheMiddleTwo() {
        val samples = listOf(sample(1_000, 40, 100), sample(2_000, 40, 110), sample(3_000, 40, 500), sample(4_000, 40, 90))
        assertEquals(105.0, estimateOffset(samples), 1e-9)
    }

    @Test
    fun estimateOffsetWithoutSamplesIsZero() {
        assertEquals(0.0, estimateOffset(emptyList()), 0.0)
    }

    @Test
    fun theOffsetIsServerMinusTheMidpointOfTheRoundTrip() {
        // Sent at 1000, answered at 1100 by a server clock reading 5090: the midpoint 1050 is 4040 behind it.
        assertEquals(4_040.0, estimateOffset(listOf(ClockSample(sentMs = 1_000, serverMs = 5_090, recvMs = 1_100))), 1e-9)
    }
}
