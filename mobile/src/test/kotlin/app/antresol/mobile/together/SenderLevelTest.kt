package app.antresol.mobile.together

import livekit.org.webrtc.RTCStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** This device's own level comes from what the library sends (after echo cancelling and noise suppression), read from its statistics. */
class SenderLevelTest {
    private fun stat(type: String, vararg members: Pair<String, Any>) = RTCStats(0, type, "id-$type", mapOf(*members))

    // The audio media source's `audioLevel` is the level.
    @Test
    fun theAudioMediaSourcesLevelIsTheLevel() {
        val stats = listOf(
            stat("outbound-rtp", "kind" to "audio", "audioLevel" to 0.9),
            stat("codec"),
            stat("media-source", "kind" to "audio", "audioLevel" to 0.12),
        )
        assertEquals(0.12f, audioLevelOf(stats)!!, 1e-6f)
    }

    // A source of another kind, one without a level, or none at all gives nothing (the film's leak is not read from anywhere else).
    @Test
    fun withoutALevelThereIsNone() {
        assertNull(audioLevelOf(null))
        assertNull(audioLevelOf(emptyList()))
        assertNull(audioLevelOf(listOf(stat("media-source", "kind" to "video", "audioLevel" to 0.5))))
        assertNull(audioLevelOf(listOf(stat("media-source", "kind" to "audio"))))
    }

    // The level stays in 0..1, and a number of any kind is read.
    @Test
    fun theLevelIsKeptInRange() {
        assertEquals(1f, audioLevelOf(listOf(stat("media-source", "audioLevel" to 3)))!!, 0f)
        assertEquals(0f, audioLevelOf(listOf(stat("media-source", "kind" to "audio", "audioLevel" to -0.2)))!!, 0f)
    }
}
