package app.antresol.mobile.together

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import app.antresol.core.together.AudioDeviceDiag

/** The audio mode (`AudioManager.MODE_*`) as a word of the voice report. */
@SuppressLint("InlinedApi")
internal fun audioModeName(mode: Int): String = when (mode) {
    AudioManager.MODE_NORMAL -> "normal"
    AudioManager.MODE_RINGTONE -> "ringtone"
    AudioManager.MODE_IN_CALL -> "in_call"
    AudioManager.MODE_IN_COMMUNICATION -> "in_communication"
    AudioManager.MODE_CALL_SCREENING -> "call_screening"
    else -> "mode_$mode"
}

/** An audio device's type (`AudioDeviceInfo.TYPE_*`) as a word of the voice report. */
@SuppressLint("InlinedApi")
internal fun audioDeviceName(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "builtin_mic"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "builtin_speaker"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "builtin_earpiece"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired_headset"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired_headphones"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "usb_headset"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth_sco"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bluetooth_a2dp"
    AudioDeviceInfo.TYPE_BLE_HEADSET -> "ble_headset"
    AudioDeviceInfo.TYPE_HEARING_AID -> "hearing_aid"
    else -> "type_$type"
}

/**
 * The input the voice most likely comes in by, given the output it goes out by: a headset's own microphone when it has one
 * among [inputs], else the phone's (an A2DP headset has no microphone: the phone's, far from the mouth, is what is heard).
 * Android names no input for a stream the library opens, so this is the route's, not a measurement. Null when there is none to name.
 */
@SuppressLint("InlinedApi")
internal fun likelyInputType(output: Int?, inputs: Set<Int>): Int? {
    val own = when (output) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        AudioDeviceInfo.TYPE_BLE_HEADSET -> AudioDeviceInfo.TYPE_BLE_HEADSET
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioDeviceInfo.TYPE_WIRED_HEADSET
        AudioDeviceInfo.TYPE_USB_HEADSET -> AudioDeviceInfo.TYPE_USB_HEADSET
        else -> null
    }
    return when {
        own != null && own in inputs -> own
        AudioDeviceInfo.TYPE_BUILTIN_MIC in inputs -> AudioDeviceInfo.TYPE_BUILTIN_MIC
        else -> null
    }
}

/** The voice processing's word: the platform's echo canceller and noise suppressor both there ("hw"), one ("hw_part"), or neither (the library's own, "sw"). */
internal fun voiceProcessingName(echoCanceller: Boolean, noiseSuppressor: Boolean): String = when {
    echoCanceller && noiseSuppressor -> "hw"
    echoCanceller || noiseSuppressor -> "hw_part"
    else -> "sw"
}

/**
 * What the phone's audio system says for the voice report. Android does not tell what the library's streams opened as, so the
 * input is the route's likely one ([likelyInputType]), `vp` is what the platform has (the room asks for it, see
 * `LiveKitRoomClient`), `echoIn` is that the platform's echo canceller is there to be asked, and the latencies Android keeps to
 * itself are left out.
 */
internal class AndroidAudioDiag(context: Context) {
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun read(): AudioDeviceDiag {
        val mode = audio.mode
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).map { it.type }.toSet()
        val output = communicationOutput(mode) ?: outputs.firstOrNull { it in HEADSETS } ?: outputs.firstOrNull { it == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toDoubleOrNull()
        val frames = audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toDoubleOrNull()
        val echo = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)
        val noise = runCatching { NoiseSuppressor.isAvailable() }.getOrDefault(false)
        return AudioDeviceDiag(
            input = likelyInputType(output, inputs)?.let(::audioDeviceName),
            out = output?.let(::audioDeviceName),
            mode = audioModeName(mode),
            vp = voiceProcessingName(echo, noise),
            echoIn = echo,
            rate = rate,
            ioMs = if (rate != null && rate > 0 && frames != null) frames / rate * 1000 else null,
        )
    }

    /** In a call mode the communication device is where the voices go (Android 12+). */
    private fun communicationOutput(mode: Int): Int? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && mode == AudioManager.MODE_IN_COMMUNICATION) audio.communicationDevice?.type else null

    private companion object {
        @SuppressLint("InlinedApi")
        val HEADSETS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
