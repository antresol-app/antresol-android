package app.antresol.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebVttTest {
    private val vtt = """
        WEBVTT

        NOTE kept

        1
        00:00:01.000 --> 00:00:03.500
        Before the start

        00:00:09.000 --> 00:00:12.250 line:90%
        Straddles

        01:00:20.5 --> 01:00:22.000
        Late
    """.trimIndent()

    @Test
    fun shiftsDropsAndClampsCues() {
        val shifted = WebVtt.shift(vtt, -10_000)
        val expected = """
            WEBVTT

            NOTE kept

            00:00:00.000 --> 00:00:02.250 line:90%
            Straddles

            01:00:10.500 --> 01:00:12.000
            Late
        """.trimIndent()
        assertEquals(expected, shifted)
    }

    @Test
    fun zeroOffsetKeepsTextUntouched() {
        assertEquals(vtt, WebVtt.shift(vtt, 0))
    }

    @Test
    fun parsesShortAndCommaTimestamps() {
        assertEquals(65_250L, WebVtt.parseTimestamp("01:05.25"))
        assertEquals(3_723_004L, WebVtt.parseTimestamp("01:02:03,004"))
        assertNull(WebVtt.parseTimestamp("garbage"))
        assertEquals("01:02:03.004", WebVtt.formatTimestamp(3_723_004))
    }

    @Test
    fun findsACueInAStretch() {
        // the cues: 1.000-3.500, 9.000-12.250 and 1:00:20.500-1:00:22.000
        assertEquals(true, WebVtt.hasCue(vtt, 0, 1_000))
        assertEquals(false, WebVtt.hasCue(vtt, 4_000, 8_900))
        assertEquals(true, WebVtt.hasCue(vtt, 4_000, 9_000))
        assertEquals(true, WebVtt.hasCue(vtt, 12_000, 60_000))
        assertEquals(false, WebVtt.hasCue(vtt, 13_000, 3_600_000))
        assertEquals(true, WebVtt.hasCue(vtt, 3_621_000, 3_700_000))
        assertEquals(false, WebVtt.hasCue("WEBVTT\n\n", 0, 10_000_000))
    }

    /** A cue every ten seconds over each of the stretches (seconds). */
    private fun cues(vararg stretches: IntRange): String =
        "WEBVTT\n\n" + stretches.flatMap { it.step(10) }.joinToString("") { sec ->
            "${WebVtt.formatTimestamp(sec * 1_000L)} --> ${WebVtt.formatTimestamp(sec * 1_000L + 4_000)}\ncue $sec\n\n"
        }

    @Test
    fun aReloadIsMeasuredAgainstWhatThePlayerHolds() {
        // the player was given a text with cues to 790 s; the server's later answers hold more
        val held = cues(0..300, 690..790)
        val before = cues(0..400, 690..1290) // the answer before: not loaded (it had cues there already)
        val fresh = cues(0..500, 690..1290)
        // against the answer before, nothing would be new at 800 s; the player has no cue there
        assertEquals(false, WebVtt.hasCue(held, 795_000, 860_000))
        assertEquals(true, WebVtt.hasCue(before, 795_000, 860_000))
        assertEquals(true, WebVtt.reloadHelps(held, fresh, 800_000))
        // while the player's text has cues ahead of the playhead, no reload
        assertEquals(false, WebVtt.reloadHelps(held, fresh, 730_000))
        // nothing to gain from a text without cues there
        assertEquals(false, WebVtt.reloadHelps(held, cues(0..500), 800_000))
        // nothing loaded yet
        assertEquals(true, WebVtt.reloadHelps(null, fresh, 800_000))
    }

    @Test
    fun aReloadComesBeforeTheHeldTextRunsOut() {
        val held = cues(0..300, 690..790)
        val fresh = cues(0..500, 690..1290)
        // playing on from 700 s, 5 s at a time: the reload is not left until the held cues are used up
        val at = (700_000L..800_000L step 5_000L).first { WebVtt.reloadHelps(held, fresh, it) }
        assertEquals(775_000L, at) // no cue of the held text in [at + 20 s, at + 60 s] from here on
        assertEquals(true, WebVtt.hasCue(held, at, at + 10_000)) // the viewer still sees cues
        // a silent stretch the fresh text has no cue in either is no reason to reload
        assertEquals(false, WebVtt.reloadHelps(held, held, 775_000))
    }

    @Test
    fun aMovingPlayheadKeepsCuesAroundItAsTheAnswersGrow() {
        // answers of a track the server extracts: its head grows, and quick passes add stretches ahead
        val answers = listOf(
            cues(0..100, 700..1300),
            cues(0..200, 700..1300),
            cues(0..300, 700..1300),
            cues(0..400, 700..1300, 1250..1850),
            cues(0..500, 700..1300, 1250..1850),
            cues(0..600, 700..1300, 1250..1850, 1800..2400),
        )
        var held: String? = null
        var reloads = 0
        answers.forEachIndexed { i, text ->
            val at = (720_000L + i * 250_000L) // the viewer moves on 250 s per answer
            if (WebVtt.reloadHelps(held, text, at)) {
                held = text
                reloads++
            }
            if (WebVtt.hasCue(text, at - WebVtt.NEAR_BEHIND_MS, at + WebVtt.NEAR_AHEAD_MS)) {
                assertEquals("cues around ${at / 1000} s", true, WebVtt.hasCue(held.orEmpty(), at - WebVtt.NEAR_BEHIND_MS, at + WebVtt.NEAR_AHEAD_MS))
            }
        }
        assertEquals(true, reloads in 2..4) // reloaded when needed, not at every answer
    }
}
