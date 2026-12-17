package app.antresol.core.together

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The film's volume while somebody speaks: −12 dB for another member, −6 dB for this device's own voice. */
class DuckerTest {
    private val applied = mutableListOf<Double>()
    private val ducker = Ducker { applied += it }

    private val full = 1.0
    private val ducked = 0.251

    private fun gainAt(nowMs: Long): Double {
        ducker.tick(nowMs)
        return ducker.gain
    }

    @Test
    fun theFilmStartsAtFullGainAndNothingIsApplied() {
        ducker.tick(0)
        ducker.tick(5_000)
        assertEquals(full, ducker.gain, 0.0)
        assertTrue(applied.isEmpty())
    }

    @Test
    fun anotherMembersSpeechDucksTheFilmTo251InOneHundredFiftyMs() {
        ducker.remoteLevel(0.5, 0)
        assertEquals(0.6255, gainAt(75), 1e-3)
        assertEquals(ducked, gainAt(150), 1e-9)
        assertEquals(ducked, applied.last(), 1e-9)
    }

    @Test
    fun theGainStaysDuckedWhileTheSpeechGoesOn() {
        for (t in 0..1_000L step 50) ducker.remoteLevel(0.3, t)
        assertEquals(ducked, gainAt(1_000), 1e-9)
        assertEquals(ducked, gainAt(1_150), 1e-9)
    }

    @Test
    fun aLevelUnderTheThresholdIsNotSpeech() {
        ducker.remoteLevel(0.039, 0)
        assertEquals(full, gainAt(500), 0.0)
        assertTrue(applied.isEmpty())
    }

    @Test
    fun aLevelAtTheThresholdIsSpeech() {
        ducker.remoteLevel(0.04, 0)
        assertEquals(ducked, gainAt(150), 1e-9)
    }

    @Test
    fun theFilmComesBackOverSixHundredMsAfterEightHundredMsOfSilence() {
        // The last loud reading at 500; speech is held to 700; 800 ms of silence to 1500; full again at 2100.
        for (t in 0..500L step 50) ducker.remoteLevel(0.5, t)
        assertEquals(ducked, gainAt(1_499), 1e-9)
        assertEquals(ducked + (1 - ducked) * 0.5, gainAt(1_800), 1e-9)
        assertEquals(full, gainAt(2_100), 1e-9)
        assertEquals(full, gainAt(5_000), 0.0)
        assertEquals(full, applied.last(), 0.0)
    }

    @Test
    fun aGapShorterThanTheSilenceDoesNotLetTheFilmBack() {
        ducker.remoteLevel(0.5, 0)
        assertEquals(ducked, gainAt(900), 1e-9)
        ducker.remoteLevel(0.5, 900)
        assertEquals(ducked, gainAt(1_700), 1e-9)
        // Only the fall was ever applied, never a rise.
        assertEquals(1, applied.size)
    }

    @Test
    fun theAttackIsALineFromWhereTheGainIs() {
        ducker.remoteLevel(0.5, 0)
        assertEquals(1 - 0.749 * 100 / 150, gainAt(100), 1e-9)
    }

    @Test
    fun aSparseTickSeesTheWholeStoryBetween() {
        // Speech 0..200, silence to 1000, then up over 600 ms: 300 ms into the way up at 1300.
        ducker.remoteLevel(0.5, 0)
        assertEquals(ducked + 0.749 * 0.5, gainAt(1_300), 1e-9)
        assertEquals(full, gainAt(1_600), 1e-9)
    }

    @Test
    fun speechThatReturnsDuringTheReleaseDucksFromWhereTheGainIs() {
        ducker.remoteLevel(0.5, 0)
        assertEquals(0.6255, gainAt(1_300), 1e-9)
        ducker.remoteLevel(0.5, 1_300)
        // 40 ms of the 150 ms swing, then the 0.3745 left takes 75 ms in all.
        assertEquals(0.6255 - 0.749 * 40 / 150, gainAt(1_340), 1e-9)
        assertEquals(ducked, gainAt(1_375), 1e-9)
    }

    @Test
    fun ownVoiceHalvesTheFilm() {
        ducker.selfLevel(0.2, 0)
        assertEquals(0.5, gainAt(100), 1e-3)
        assertEquals(0.5, gainAt(150), 1e-9)
        assertEquals(0.5, gainAt(199), 1e-9)
    }

    @Test
    fun ownVoiceComesBackLikeTheOthers() {
        ducker.selfLevel(0.2, 0)
        assertEquals(0.5, gainAt(1_000), 1e-9)
        assertEquals(1.0, gainAt(1_600), 1e-9)
    }

    @Test
    fun whenBothSpeakTheLowerGainWins() {
        ducker.selfLevel(0.2, 0)
        ducker.remoteLevel(0.2, 0)
        assertEquals(ducked, gainAt(150), 1e-9)
    }

    @Test
    fun whenOthersStopWhileOwnVoiceGoesOnTheGainRisesToOwnLevel() {
        ducker.remoteLevel(0.5, 0)
        for (t in 0..2_000L step 50) ducker.selfLevel(0.2, t)
        assertEquals(0.5, gainAt(2_000), 1e-9)
    }

    @Test
    fun aReadingFromThePastIsReadAsNow() {
        ducker.tick(1_000)
        ducker.remoteLevel(0.5, 500)
        assertEquals(ducked, gainAt(1_150), 1e-9)
    }

    @Test
    fun applyIsCalledOnlyWhenTheGainChanged() {
        ducker.remoteLevel(0.5, 0)
        ducker.tick(150)
        val count = applied.size
        ducker.tick(150)
        ducker.tick(160)
        assertEquals(count, applied.size)
    }

    @Test
    fun theThresholdsAreThePlansNumbers() {
        assertEquals(0.04, DUCK_LEVEL_THRESHOLD, 0.0)
        assertEquals(200L, DUCK_HOLD_MS)
        assertEquals(0.251, DUCK_GAIN, 0.0)
        assertEquals(0.5, DUCK_SELF_GAIN, 0.0)
        assertEquals(150L, DUCK_ATTACK_MS)
        assertEquals(800L, DUCK_SILENCE_MS)
        assertEquals(600L, DUCK_RELEASE_MS)
    }

    // A voice has to last 200 ms at the threshold before it ducks: a short leak of the film through a microphone is not speech.
    @Test
    fun aShortLeakDoesNotDuckButASustainedVoiceDoes() {
        val sustained = Ducker(DUCK_REMOTE_SUSTAIN_MS) { applied += it }
        // 150 ms loud (readings every 50 ms), then quiet: nothing was ever applied
        for (t in 0..150L step 50) sustained.remoteLevel(0.2, t)
        sustained.remoteLevel(0.0, 200)
        sustained.tick(2_000)
        assertEquals(full, sustained.gain, 0.0)
        assertTrue(applied.isEmpty())

        // loud for 200 ms without a gap: it counts from the reading that completes the 200 ms, and the ramp starts there
        for (t in 3_000..3_200L step 50) sustained.remoteLevel(0.2, t)
        sustained.tick(3_350)
        assertEquals(ducked, sustained.gain, 1e-9)
    }

    @Test
    fun aGapRestartsTheSustainOfAVoiceThatDidNotCountYet() {
        val sustained = Ducker(DUCK_REMOTE_SUSTAIN_MS) { applied += it }
        sustained.remoteLevel(0.2, 0)
        sustained.remoteLevel(0.2, 100)
        sustained.remoteLevel(0.0, 150)
        sustained.remoteLevel(0.2, 200)
        sustained.remoteLevel(0.2, 300)
        sustained.tick(1_000)
        assertEquals(full, sustained.gain, 0.0)
    }

    @Test
    fun aVoiceThatCountsIsHeldThroughAShortGap() {
        val sustained = Ducker(DUCK_REMOTE_SUSTAIN_MS) { applied += it }
        for (t in 0..200L step 50) sustained.remoteLevel(0.2, t)
        // a breath between words, shorter than the hold: the next loud reading goes on at once
        sustained.remoteLevel(0.0, 250)
        sustained.remoteLevel(0.2, 300)
        sustained.remoteLevel(0.0, 350)
        sustained.tick(1_000)
        assertEquals(ducked, sustained.gain, 1e-9)
    }

    @Test
    fun ownVoiceNeverWaitsForTheSustain() {
        val sustained = Ducker(DUCK_REMOTE_SUSTAIN_MS) { applied += it }
        sustained.selfLevel(0.2, 0)
        sustained.tick(150)
        assertEquals(0.5, sustained.gain, 0.0)
    }

    @Test
    fun theSustainIsTwoHundredMs() {
        assertEquals(200L, DUCK_REMOTE_SUSTAIN_MS)
    }
}
