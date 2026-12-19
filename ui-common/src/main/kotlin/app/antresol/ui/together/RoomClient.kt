package app.antresol.ui.together

import app.antresol.core.together.TogetherMessage
import app.antresol.core.together.VoiceDiag

/**
 * The voice room of a watch-together session as the session sees it: one connection that carries the data channel's
 * messages ([TogetherMessage]), turns this device's microphone on and off, plays the others' voices and reads their
 * level for the film's ducking. The phone app's own [RoomClient] is made of the voice library (`LiveKitRoomClient`, in
 * the phone module); this file knows nothing of it, so the session logic runs, and is tested, without it and the
 * TV app carries none of it.
 */
interface RoomClient {
    /**
     * Joins the room at [url] (the address under the server, from a join) with [token]. Returns once connected, with the
     * microphone off: the data channel is in use before the microphone is (asking for it can take a while), the session
     * turns it on with [RoomConnection.setMic]. Throws when the room cannot be reached.
     */
    suspend fun connect(url: String, token: String, listener: RoomListener): RoomConnection
}

/** Where the room's link stands. */
enum class RoomLink { Connected, Reconnecting, Disconnected }

/** Somebody else in the room: [identity] is the room's own (the pass's, never two the same), [name] the profile's name (for show only). */
data class RoomPeer(val identity: String, val name: String)

/** What the room tells the session. Always called on the main thread. */
interface RoomListener {
    /** A message of the data channel; [from] is its sender. */
    fun onMessage(message: TogetherMessage, from: RoomPeer)

    /**
     * The level (RMS, 0..1) of this device's microphone, as it goes out (after the platform's and the library's echo
     * cancelling and noise suppression, never the raw microphone), and of each other voice by room identity; about every 50 ms.
     */
    fun onLevels(self: Double, others: Map<String, Double>)

    /** Who else is in the room now. */
    fun onPeers(peers: List<RoomPeer>)

    fun onLink(link: RoomLink)
}

/** A joined room. */
interface RoomConnection {
    /** The microphone is on. */
    val micOn: Boolean

    /**
     * A headset (wired or Bluetooth) carries the voices when the room was joined: the film cannot get into the microphone
     * from the phone's own speaker. False: it can (the screen says «Лучше в наушниках» once).
     */
    val withHeadset: Boolean

    /** Sends [message] to the room; false when the room is not there to take it (nothing was sent). */
    fun send(message: TogetherMessage): Boolean

    /** Turns the microphone on or off; false when it could not be turned on (not allowed, none). */
    suspend fun setMic(on: Boolean): Boolean

    /** Lets the others' voices be heard ([on]) or holds them (the app is away; a voice that comes meanwhile is held too). */
    fun setVoices(on: Boolean)

    /**
     * The others' voices at [gain] (linear, 1.0 = as they arrive, up to 10): the viewer's balance, applied live, to the voices
     * that are there and to those that come after. Above 1 the voice is boosted, so the platform's limiter, if there is one,
     * matters; the room says in its own words what it gives.
     */
    fun setVoiceGain(gain: Double)

    /**
     * What this device's voice looks like now (the audio route, the jitter buffer, the playout, the loss, the round trip) for
     * the session's report, or null when it cannot be read (the room is gone, nothing to say). Never throws for a room that went away.
     */
    suspend fun diagnose(): VoiceDiag?

    fun disconnect()
}
