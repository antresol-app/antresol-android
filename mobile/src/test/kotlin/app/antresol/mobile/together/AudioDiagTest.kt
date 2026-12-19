package app.antresol.mobile.together

import android.media.AudioDeviceInfo
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of the phone's side of a voice report: the server takes letters, digits, `.`, `_` and `-`, up to 40. */
class AudioDiagTest {
    private val word = Regex("^[A-Za-z0-9._-]{1,40}$")

    @Test
    fun theModesAndTheDevicesHaveTheirOwnWords() {
        assertEquals("in_communication", audioModeName(AudioManager.MODE_IN_COMMUNICATION))
        assertEquals("normal", audioModeName(AudioManager.MODE_NORMAL))
        assertEquals("in_call", audioModeName(AudioManager.MODE_IN_CALL))
        assertEquals("builtin_speaker", audioDeviceName(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals("builtin_mic", audioDeviceName(AudioDeviceInfo.TYPE_BUILTIN_MIC))
        assertEquals("bluetooth_a2dp", audioDeviceName(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals("bluetooth_sco", audioDeviceName(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertEquals("wired_headset", audioDeviceName(AudioDeviceInfo.TYPE_WIRED_HEADSET))
    }

    // A type or a mode this code does not know is still a word the server takes.
    @Test
    fun anUnknownTypeIsStillAWord() {
        assertEquals("type_999", audioDeviceName(999))
        assertEquals("mode_42", audioModeName(42))
        for (w in listOf(audioDeviceName(999), audioModeName(42), audioDeviceName(AudioDeviceInfo.TYPE_BLE_HEADSET), audioModeName(AudioManager.MODE_CALL_SCREENING))) {
            assertTrue(w, word.matches(w))
        }
    }

    // A headset's own microphone is the input when it has one; an A2DP headset has none, so the phone's is what is heard.
    @Test
    fun theInputFollowsTheOutputsMicrophone() {
        val inputs = setOf(AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_WIRED_HEADSET)
        assertEquals(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, likelyInputType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, inputs))
        assertEquals(AudioDeviceInfo.TYPE_BUILTIN_MIC, likelyInputType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, inputs))
        assertEquals(AudioDeviceInfo.TYPE_WIRED_HEADSET, likelyInputType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, inputs))
        assertEquals(AudioDeviceInfo.TYPE_BUILTIN_MIC, likelyInputType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, inputs))
        assertEquals(AudioDeviceInfo.TYPE_BUILTIN_MIC, likelyInputType(null, inputs))
        assertEquals(AudioDeviceInfo.TYPE_BUILTIN_MIC, likelyInputType(AudioDeviceInfo.TYPE_USB_HEADSET, setOf(AudioDeviceInfo.TYPE_BUILTIN_MIC)))
        assertNull(likelyInputType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, emptySet()))
    }

    @Test
    fun theVoiceProcessingNamesWhatThePlatformHas() {
        assertEquals("hw", voiceProcessingName(echoCanceller = true, noiseSuppressor = true))
        assertEquals("hw_part", voiceProcessingName(echoCanceller = true, noiseSuppressor = false))
        assertEquals("hw_part", voiceProcessingName(echoCanceller = false, noiseSuppressor = true))
        assertEquals("sw", voiceProcessingName(echoCanceller = false, noiseSuppressor = false))
    }
}
