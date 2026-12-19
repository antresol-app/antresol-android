package app.antresol.core.together

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The film's volume while somebody speaks: −20 dB for another member and −10 dB for this device's own voice at the middle balance. */
class DuckerTest {
    private val applied = mutableListOf<Double>()
    private val ducker = Ducker { applied += it }

    private val full = 1.0
    private val ducked = 0.1
    private val selfDucked = 0.31622776601683794
    private val swing = 1 - ducked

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
    fun anotherMembersSpeechDucksTheFilmToATenthInOneHundredFiftyMs() {
        ducker.remoteLevel(0.5, 0)
        assertEquals(1 - swing / 2, gainAt(75), 1e-9)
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
        assertEquals(ducked + swing * 0.5, gainAt(1_800), 1e-9)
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
        assertEquals(1 - swing * 100 / 150, gainAt(100), 1e-9)
    }

    @Test
    fun aSparseTickSeesTheWholeStoryBetween() {
        // Speech 0..200, silence to 1000, then up over 600 ms: 300 ms into the way up at 1300.
        ducker.remoteLevel(0.5, 0)
        assertEquals(ducked + swing * 0.5, gainAt(1_300), 1e-9)
        assertEquals(full, gainAt(1_600), 1e-9)
    }

    @Test
    fun speechThatReturnsDuringTheReleaseDucksFromWhereTheGainIs() {
        ducker.remoteLevel(0.5, 0)
        val mid = ducked + swing / 2
        assertEquals(mid, gainAt(1_300), 1e-9)
        ducker.remoteLevel(0.5, 1_300)
        // 40 ms of the 150 ms swing, then what is left takes 75 ms in all.
        assertEquals(mid - swing * 40 / 150, gainAt(1_340), 1e-9)
        assertEquals(ducked, gainAt(1_375), 1e-9)
    }

    @Test
    fun ownVoiceDipsTheFilmByHalfTheDecibels() {
        ducker.selfLevel(0.2, 0)
        // the ramp is as steep as the full one (a tenth in 150 ms), so the shallower dip is reached sooner than in 150 ms
        assertEquals(1 - swing * 100 / 150, gainAt(100), 1e-9)
        assertEquals(selfDucked, gainAt(150), 1e-9)
        assertEquals(selfDucked, gainAt(199), 1e-9)
    }

    @Test
    fun ownVoiceComesBackLikeTheOthers() {
        ducker.selfLevel(0.2, 0)
        assertEquals(selfDucked, gainAt(1_000), 1e-9)
        assertEquals(1.0, gainAt(1_800), 1e-9)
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
        assertEquals(selfDucked, gainAt(2_000), 1e-9)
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
        assertEquals(selfDucked, sustained.gain, 1e-9)
    }

    @Test
    fun theSustainIsTwoHundredMs() {
        assertEquals(200L, DUCK_REMOTE_SUSTAIN_MS)
    }

    // The balance sets the dip: −6 dB at 0, −34 dB at 1; the voice's own is half of it in dB.
    @Test
    fun theBalanceSetsHowFarTheFilmGoes() {
        val low = Ducker(balance = 0.0) { applied += it }
        low.remoteLevel(0.5, 0)
        low.tick(150)
        assertEquals(duckGain(0.0), low.gain, 1e-9)
        assertEquals(0.501, low.gain, 1e-3)

        val high = Ducker(balance = 1.0) { applied += it }
        high.remoteLevel(0.5, 0)
        high.tick(150)
        assertEquals(duckGain(1.0), high.gain, 1e-9)
        assertEquals(0.02, high.gain, 1e-3)

        val own = Ducker(balance = 1.0) { applied += it }
        own.selfLevel(0.5, 0)
        own.tick(150)
        assertEquals(selfDuckGain(1.0), own.gain, 1e-9)
    }

    // Moving the slider while somebody speaks takes effect at once: the ramp heads for the new target.
    @Test
    fun theBalanceMovesLiveWhileSomebodySpeaks() {
        for (t in 0..1_000L step 50) ducker.remoteLevel(0.5, t)
        assertEquals(ducked, gainAt(1_000), 1e-9)
        ducker.setBalance(1.0, 1_000)
        for (t in 1_050..1_500L step 50) ducker.remoteLevel(0.5, t)
        assertEquals(0.02, gainAt(1_500), 1e-3)
        assertEquals(0.02, applied.last(), 1e-3)
        ducker.setBalance(0.0, 1_500)
        for (t in 1_550..2_500L step 50) ducker.remoteLevel(0.5, t)
        assertEquals(duckGain(0.0), gainAt(2_500), 1e-9)
    }
}
