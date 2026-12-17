package app.antresol.mobile.together

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import app.antresol.core.together.TogetherMessage
import app.antresol.core.together.TogetherProtocol
import app.antresol.ui.together.RoomClient
import app.antresol.ui.together.RoomConnection
import app.antresol.ui.together.RoomLink
import app.antresol.ui.together.RoomListener
import app.antresol.ui.together.RoomPeer
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.Track
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import livekit.org.webrtc.AudioTrackSink

/**
 * The phone's voice room: the voice library behind [RoomClient] (it is the only file that knows it besides the room's own
 * helpers; the TV app carries none of it). One [Room] per connection.
 *
 * Audio, so that the film is not touched by the voice:
 * - the voice plays with the usage of a call (`USAGE_VOICE_COMMUNICATION`), the film's player keeps `USAGE_MEDIA` and its own
 *   focus (it is ExoPlayer's, `buildVideoPlayer`);
 * - nothing here takes audio focus, nor changes the audio mode or the output route ([NoAudioHandler]): a voice that took
 *   focus would pause the film; the system's route is the film's.
 *
 * The level of every voice (RMS of the decoded samples, about every [LEVEL_EVERY_MS]) is read from the tracks' sinks, since
 * the server's active-speaker news lags by 300 ms and the film's ducking has to start with the voice.
 */
class LiveKitRoomClient(context: Context) : RoomClient {
    private val appContext = context.applicationContext

    override suspend fun connect(url: String, token: String, listener: RoomListener): RoomConnection {
        val room = LiveKit.create(
            appContext = appContext,
            options = RoomOptions(adaptiveStream = false, dynacast = false),
            overrides = LiveKitOverrides(
                audioOptions = AudioOptions(
                    audioOutputType = AudioType.CustomAudioType(
                        AudioManager.MODE_NORMAL,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                        AudioManager.STREAM_VOICE_CALL,
                    ),
                    audioHandler = NoAudioHandler(),
                    disableCommunicationModeWorkaround = true,
                ),
            ),
        )
        val connection = LiveKitConnection(room, listener)
        try {
            room.connect(url, token)
        } catch (e: Throwable) {
            connection.disconnect()
            throw e
        }
        connection.opened()
        return connection
    }
}

private class LiveKitConnection(private val room: Room, private val listener: RoomListener) : RoomConnection {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The newest level of each remote voice (by track sid) and of the microphone, written on the audio threads. */
    private val levels = ConcurrentHashMap<String, Float>()
    private val owners = ConcurrentHashMap<String, String>()
    private val sinks = ConcurrentHashMap<String, Pair<RemoteAudioTrack, AudioTrackSink>>()

    @Volatile
    private var selfLevel = 0f
    private var selfSink: Pair<LocalAudioTrack, AudioTrackSink>? = null
    private var closed = false

    override var micOn: Boolean = false
        private set

    init {
        scope.launch {
            room.events.events.collect { event ->
                when (event) {
                    is RoomEvent.TrackSubscribed -> {
                        val track = event.track
                        if (track is RemoteAudioTrack) listen(track, event.participant.identity?.value.orEmpty())
                    }
                    is RoomEvent.TrackUnsubscribed -> drop(event.track.sid ?: event.track.name)
                    is RoomEvent.ParticipantConnected, is RoomEvent.ParticipantDisconnected -> announce()
                    is RoomEvent.DataReceived -> {
                        val message = TogetherProtocol.decode(event.data)
                        // data of a device that has only just joined can come before the room lists it (no sender): heard all the same
                        val from = event.participant
                        if (message != null) {
                            listener.onMessage(message, RoomPeer(from?.identity?.value.orEmpty(), from?.name.orEmpty()))
                        }
                    }
                    is RoomEvent.Reconnecting -> listener.onLink(RoomLink.Reconnecting)
                    is RoomEvent.Reconnected -> listener.onLink(RoomLink.Connected)
                    is RoomEvent.Disconnected -> listener.onLink(RoomLink.Disconnected)
                    else -> Unit
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(LEVEL_EVERY_MS)
                val others = HashMap<String, Double>()
                for ((sid, level) in levels) {
                    val identity = owners[sid] ?: continue
                    others[identity] = maxOf(others[identity] ?: 0.0, level.toDouble())
                }
                listener.onLevels(if (micOn) selfLevel.toDouble() else 0.0, others)
            }
        }
    }

    /** The room is up: those already in it are told, and the voices already there are listened to. */
    fun opened() {
        for (p in room.remoteParticipants.values) {
            for ((_, track) in p.audioTrackPublications) {
                if (track is RemoteAudioTrack) listen(track, p.identity?.value.orEmpty())
            }
        }
        announce()
    }

    private fun announce() {
        listener.onPeers(room.remoteParticipants.values.map { RoomPeer(it.identity?.value.orEmpty(), it.name.orEmpty()) })
    }

    private fun listen(track: RemoteAudioTrack, identity: String) {
        val sid = track.sid ?: track.name
        if (sinks.containsKey(sid)) return
        val sink = levelSink { levels[sid] = it }
        sinks[sid] = track to sink
        owners[sid] = identity
        track.addSink(sink)
    }

    private fun drop(sid: String) {
        sinks.remove(sid)?.let { (track, sink) -> runCatching { track.removeSink(sink) } }
        levels.remove(sid)
        owners.remove(sid)
    }

    override fun send(message: TogetherMessage): Boolean {
        if (closed || room.state != Room.State.CONNECTED) return false
        val bytes = TogetherProtocol.encode(message).toByteArray(Charsets.UTF_8)
        scope.launch {
            try {
                room.localParticipant.publishData(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the next message and the server's snapshot carry on
            }
        }
        return true
    }

    override suspend fun setMic(on: Boolean): Boolean {
        if (closed || room.state != Room.State.CONNECTED) return false
        return try {
            val ok = room.localParticipant.setMicrophoneEnabled(on)
            unlistenSelf()
            if (on) {
                if (!ok) {
                    micOn = false
                    return false
                }
                (room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)?.track as? LocalAudioTrack)?.let { track ->
                    val sink = levelSink { selfLevel = it }
                    track.addSink(sink)
                    selfSink = track to sink
                }
                micOn = true
                true
            } else {
                micOn = false
                selfLevel = 0f
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // not allowed (no permission), none, or the room went away
            micOn = false
            false
        }
    }

    private fun unlistenSelf() {
        selfSink?.let { (track, sink) -> runCatching { track.removeSink(sink) } }
        selfSink = null
    }

    override fun disconnect() {
        if (closed) return
        closed = true
        unlistenSelf()
        for (sid in sinks.keys.toList()) drop(sid)
        scope.cancel()
        runCatching { room.release() }
    }

    companion object {
        /** How often the voices' levels are read (milliseconds). */
        const val LEVEL_EVERY_MS = 50L
    }
}

/** A sink that reports the RMS of the 16-bit samples it is given (0..1) to [report], on the audio thread. */
private fun levelSink(report: (Float) -> Unit) = AudioTrackSink { data: ByteBuffer, bitsPerSample, _, _, frames, _ ->
    if (bitsPerSample != 16 || frames <= 0) return@AudioTrackSink
    val samples = data.duplicate().order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
    val count = minOf(samples.remaining(), frames * 2)
    if (count <= 0) return@AudioTrackSink
    var sum = 0.0
    for (i in 0 until count) {
        val v = samples.get(i) / 32768.0
        sum += v * v
    }
    report(sqrt(sum / count).toFloat())
}
