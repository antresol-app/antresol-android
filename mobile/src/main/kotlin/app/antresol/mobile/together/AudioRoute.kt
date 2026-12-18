package app.antresol.mobile.together

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/** The phone's audio system as [AudioRoute] needs it; [AndroidAudioSystem] is the real one, the tests have their own. */
internal interface AudioSystem {
    /** The audio mode (`AudioManager.MODE_*`). */
    var mode: Int

    /** A headset (wired, USB, Bluetooth, a hearing aid) is an output now: the voices and the film go to the ears, not to the speaker. */
    fun headsetAttached(): Boolean

    /** Sends the communication audio out of the phone's own speaker (not the earpiece); false when the phone has none to choose. */
    fun routeToSpeaker(): Boolean

    /** Gives the communication route back to the system. */
    fun clearSpeaker()

    /** Calls [onChange] on the main thread whenever an output is added or removed; the result stops it. */
    fun watchDevices(onChange: () -> Unit): () -> Unit
}

/**
 * Where the voices and the microphone of a watch-together session sit in the phone's audio, for as long as the voices are let
 * through: the room's whole life, except while the app is away (another app, the lock screen), when [forVoices] gives the mode
 * and the route back so that the phone is not "in a call" for the apps in front, and takes them again on the way back.
 *
 * - Without a headset the film comes out of the speaker and gets into the microphone. The session then runs in
 *   `MODE_IN_COMMUNICATION` with the communication device set to the built-in speaker, so the platform's echo canceller (the
 *   microphone's `VOICE_COMMUNICATION` source) works against the whole output, the film too, and the voices (voice-communication
 *   audio) are not sent to the earpiece. The film's player stays `USAGE_MEDIA` and takes no part in this: the earpiece is no
 *   device of the media strategy, and nothing here asks for audio focus, so nothing ducks it.
 * - With a headset (the voices are media audio then, see `LiveKitRoomClient`) there is no echo path: the mode is left as it was
 *   (a Bluetooth headset is not pushed to its call profile, which would cut the film's sound quality).
 * - The headset can come and go while the room is up: the route follows it. [release] gives the mode and the route back as they were.
 *
 * Used on the main thread.
 */
internal class AudioRoute(private val system: AudioSystem) {
    /** A headset was an output at the last look (the join's, then every change). */
    var headset: Boolean = false
        private set

    private var engaged = false
    private var inCommunication = false
    private var modeBefore = AudioManager.MODE_NORMAL
    private var unwatch: (() -> Unit)? = null

    /** Looks at the outputs, sets the route to suit them and keeps watching them. */
    fun engage() {
        if (engaged) return
        engaged = true
        apply()
        unwatch = system.watchDevices(::apply)
    }

    /**
     * The voices are let through ([on]: the mode and the route are taken) or held while the app is away (not on: they are given
     * back as they were, the speaker no longer forced). Taken again, the outputs are looked at anew.
     */
    fun forVoices(on: Boolean) {
        if (on) engage() else release()
    }

    /** The mode and the route as they were before [engage] (also when called twice or without it). */
    fun release() {
        if (!engaged) return
        engaged = false
        unwatch?.invoke()
        unwatch = null
        leaveCommunication()
    }

    private fun apply() {
        if (!engaged) return
        headset = system.headsetAttached()
        if (headset) leaveCommunication() else enterCommunication()
    }

    private fun enterCommunication() {
        if (!inCommunication) {
            modeBefore = system.mode
            inCommunication = true
        }
        if (system.mode != AudioManager.MODE_IN_COMMUNICATION) system.mode = AudioManager.MODE_IN_COMMUNICATION
        // the speaker is chosen again each time: a device that came and went may have taken the choice with it
        system.routeToSpeaker()
    }

    private fun leaveCommunication() {
        if (!inCommunication) return
        inCommunication = false
        system.clearSpeaker()
        system.mode = modeBefore
    }
}

/** [AudioSystem] on the system's [AudioManager]. */
internal class AndroidAudioSystem(context: Context) : AudioSystem {
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var speakerphoneBefore: Boolean? = null

    override var mode: Int
        get() = audio.mode
        set(value) {
            audio.mode = value
        }

    @SuppressLint("InlinedApi")
    override fun headsetAttached(): Boolean =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADSET_TYPES }

    @Suppress("DEPRECATION")
    override fun routeToSpeaker(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val speaker = audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?: return false
            return audio.setCommunicationDevice(speaker)
        }
        if (speakerphoneBefore == null) speakerphoneBefore = audio.isSpeakerphoneOn
        audio.isSpeakerphoneOn = true
        return true
    }

    @Suppress("DEPRECATION")
    override fun clearSpeaker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.clearCommunicationDevice()
        } else {
            speakerphoneBefore?.let { audio.isSpeakerphoneOn = it }
            speakerphoneBefore = null
        }
    }

    override fun watchDevices(onChange: () -> Unit): () -> Unit {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = onChange()

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = onChange()
        }
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        return { audio.unregisterAudioDeviceCallback(callback) }
    }

    private companion object {
        /** What counts as a headset: outputs that go to the ears, with no speaker to leak into the microphone. */
        @SuppressLint("InlinedApi")
        val HEADSET_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
