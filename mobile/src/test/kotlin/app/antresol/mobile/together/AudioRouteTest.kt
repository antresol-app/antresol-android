package app.antresol.mobile.together

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's audio mode and route during a watch-together session: [AudioRoute] against a fake audio system. */
class AudioRouteTest {
    private class FakeAudio(var headset: Boolean = false, override var mode: Int = AudioManager.MODE_NORMAL) : AudioSystem {
        var speaker = false
        var speakerAvailable = true
        var watchers = 0
        private var onChange: (() -> Unit)? = null

        override fun headsetAttached() = headset

        override fun routeToSpeaker(): Boolean {
            speaker = speakerAvailable
            return speakerAvailable
        }

        override fun clearSpeaker() {
            speaker = false
        }

        override fun watchDevices(onChange: () -> Unit): () -> Unit {
            watchers++
            this.onChange = onChange
            return {
                watchers--
                this.onChange = null
            }
        }

        /** A headset is plugged in or out. */
        fun plug(attached: Boolean) {
            headset = attached
            onChange?.invoke()
        }
    }

    // No headset: the session runs in communication mode with the speaker as the communication device (the voices are not
    // sent to the earpiece, and the echo canceller has the whole output as its reference); leaving gives everything back.
    @Test
    fun withoutAHeadsetItIsCommunicationModeOnTheSpeakerAndLeavingRestoresIt() {
        val audio = FakeAudio()
        val route = AudioRoute(audio)
        route.engage()
        assertFalse(route.headset)
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)
        assertTrue(audio.speaker)

        route.release()
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
        assertFalse(audio.speaker)
        assertEquals("the device watch is stopped", 0, audio.watchers)
    }

    // A headset: nothing is changed (no echo path; a Bluetooth headset keeps its media profile).
    @Test
    fun withAHeadsetTheModeIsLeftAlone() {
        val audio = FakeAudio(headset = true)
        val route = AudioRoute(audio)
        route.engage()
        assertTrue(route.headset)
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
        assertFalse(audio.speaker)
        route.release()
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
    }

    // The headset comes and goes while the room is up: the route follows, and the mode before is the one given back.
    @Test
    fun theRouteFollowsTheHeadset() {
        val audio = FakeAudio(headset = true, mode = AudioManager.MODE_RINGTONE)
        val route = AudioRoute(audio)
        route.engage()
        audio.plug(false)
        assertFalse(route.headset)
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)
        assertTrue(audio.speaker)

        audio.plug(true)
        assertTrue(route.headset)
        assertEquals("the mode before", AudioManager.MODE_RINGTONE, audio.mode)
        assertFalse(audio.speaker)

        audio.plug(false)
        route.release()
        assertEquals(AudioManager.MODE_RINGTONE, audio.mode)
        assertFalse(audio.speaker)
    }

    // Released once, it stays released: a later change of the outputs does not put the phone in a call again.
    @Test
    fun aReleasedRouteIsNotEngagedAgain() {
        val audio = FakeAudio()
        val route = AudioRoute(audio)
        route.engage()
        route.release()
        route.release()
        audio.plug(false)
        audio.plug(true)
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
        assertFalse(audio.speaker)
    }

    // The communication mode is set once, whatever the number of device changes; the speaker is asked for again each time.
    @Test
    fun theModeBeforeIsKeptThroughRepeatedChanges() {
        val audio = FakeAudio(mode = AudioManager.MODE_NORMAL)
        val route = AudioRoute(audio)
        route.engage()
        audio.plug(false)
        audio.plug(false)
        route.release()
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
    }
}
