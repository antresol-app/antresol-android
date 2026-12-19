package app.antresol.core.together

import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Test

/** The balance's three anchor points are the owner's numbers, the same on every platform. */
class TogetherBalanceTest {
    private fun db(gain: Double) = 20 * log10(gain)

    @Test
    fun theVoiceGoesFromMinusTwoToPlusTenDecibels() {
        assertEquals(-2.0, db(voiceGain(0.0)), 1e-9)
        assertEquals(4.0, db(voiceGain(0.5)), 1e-9)
        assertEquals(10.0, db(voiceGain(1.0)), 1e-9)
        assertEquals(0.794, voiceGain(0.0), 1e-3)
        assertEquals(1.585, voiceGain(0.5), 1e-3)
        assertEquals(3.162, voiceGain(1.0), 1e-3)
    }

    @Test
    fun theFilmDipsFromMinusSixToMinusThirtyFourWhileAnotherSpeaks() {
        assertEquals(-6.0, db(duckGain(0.0)), 1e-9)
        assertEquals(-20.0, db(duckGain(0.5)), 1e-9)
        assertEquals(-34.0, db(duckGain(1.0)), 1e-9)
        assertEquals(0.501, duckGain(0.0), 1e-3)
        assertEquals(0.1, duckGain(0.5), 1e-9)
        assertEquals(0.0200, duckGain(1.0), 1e-4)
    }

    @Test
    fun theOwnVoiceDipsHalfAsFarInDecibels() {
        assertEquals(-3.0, db(selfDuckGain(0.0)), 1e-9)
        assertEquals(-10.0, db(selfDuckGain(0.5)), 1e-9)
        assertEquals(-17.0, db(selfDuckGain(1.0)), 1e-9)
        assertEquals(0.316, selfDuckGain(0.5), 1e-3)
    }

    @Test
    fun aBalanceOutsideTheSliderIsKept() {
        assertEquals(voiceGain(0.0), voiceGain(-3.0), 0.0)
        assertEquals(voiceGain(1.0), voiceGain(7.0), 0.0)
        assertEquals(BALANCE_DEFAULT, clampBalance(Double.NaN), 0.0)
        assertEquals("together.balance", BALANCE_KEY)
        assertEquals(0.5, BALANCE_DEFAULT, 0.0)
    }
}
