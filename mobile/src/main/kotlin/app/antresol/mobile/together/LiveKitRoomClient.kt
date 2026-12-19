package app.antresol.mobile.together

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import app.antresol.core.together.TogetherMessage
import app.antresol.core.together.InboundTotals
import app.antresol.core.together.StatEntry
import app.antresol.core.together.TogetherProtocol
import app.antresol.core.together.VoiceDiag
import app.antresol.core.together.buildVoiceDiag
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
import kotlin.coroutines.resume
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import livekit.org.webrtc.AudioTrackSink
import livekit.org.webrtc.RTCStats
import livekit.org.webrtc.RTCStatsCollectorCallback

/**
 * The phone's voice room: the voice library behind [RoomClient] (it is the only file that knows it besides the room's own
 * helpers; the TV app carries none of it). One [Room] per connection.
 *
 * Audio, so that the film is not touched by the voice and the voice not by the film ([AudioRoute] holds the system side):
 * - without a headset the voices are voice-communication audio (`USAGE_VOICE_COMMUNICATION`) and the session runs in
 *   `MODE_IN_COMMUNICATION` on the built-in speaker, with the platform's echo canceller and noise suppressor asked for, so the
 *   film that leaks from the speaker into the microphone is cancelled against the whole output;
 * - with a headset (wired, USB, Bluetooth) the voices are media audio and the mode is left alone: no echo path;
 * - the film's player keeps `USAGE_MEDIA` and its own focus (it is ExoPlayer's, `buildVideoPlayer`); nothing here takes audio
 *   focus ([NoAudioHandler]), so the voice never pauses or ducks the film by the system's doing; the volume keys of the player's
 *   window are the film's (`VideoPlayerActivity`);
 * - what the voices are is decided when the room is joined; the route (the mode, the speaker) follows a headset that comes or goes,
 *   and is given back while the voices are held (the app is away) and taken again with them.
 *
 * The level of each remote voice (RMS of the decoded samples, about every [LEVEL_EVERY_MS]) is read from the tracks' sinks, since
 * the server's active-speaker news lags by 300 ms and the film's ducking has to start with the voice. This device's own level is
 * what the library says it sends (the sender's `media-source` `audioLevel`, taken after the echo cancelling and noise suppression),
 * never the raw microphone, which carries the film.
 *
 * The others' voices are boosted or cut by the viewer's balance with `RemoteAudioTrack.setVolume` (a gain of 0..10 in libwebrtc,
 * 1 = as it arrives). libwebrtc applies it per voice with a saturating scale (`ChannelReceive`, `ScaleWithSat`: a hard clip at full
 * scale), before the mixer, whose limiter only works on the mix and cannot undo that clip; there is no per-voice limiter on this
 * path. A voice that peaks above `1 / gain` (−4 dBFS at the middle balance, −10 dBFS at the far end) therefore clips.
 */
class LiveKitRoomClient(context: Context) : RoomClient {
    private val appContext = context.applicationContext

    override suspend fun connect(url: String, token: String, listener: RoomListener): RoomConnection {
        val route = AudioRoute(AndroidAudioSystem(appContext))
        route.engage()
        val room = try {
            LiveKit.create(
                appContext = appContext,
                options = RoomOptions(adaptiveStream = false, dynacast = false),
                overrides = LiveKitOverrides(audioOptions = audioOptions(withHeadset = route.headset)),
            )
        } catch (e: Throwable) {
            route.release()
            throw e
        }
        val connection = LiveKitConnection(room, listener, route, AndroidAudioDiag(appContext))
        try {
            room.connect(url, token)
        } catch (e: Throwable) {
            connection.disconnect()
            throw e
        }
        connection.opened()
        return connection
    }

    private fun audioOptions(withHeadset: Boolean) = AudioOptions(
        audioOutputType = if (withHeadset) {
            AudioType.MediaAudioType()
        } else {
            AudioType.CustomAudioType(
                AudioManager.MODE_IN_COMMUNICATION,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
                AudioManager.STREAM_VOICE_CALL,
            )
        },
        // no focus, no mode, no route of the library's own: AudioRoute sets them
        audioHandler = NoAudioHandler(),
        disableCommunicationModeWorkaround = true,
        // the platform's echo canceller and noise suppressor on every version the device has them (the library asks for them
        // from Android 10 only); where it has none the library's own software ones stay
        javaAudioDeviceModuleCustomizer = { builder ->
            builder.setUseHardwareAcousticEchoCanceler(true)
            builder.setUseHardwareNoiseSuppressor(true)
        },
    )
}

private class LiveKitConnection(
    private val room: Room,
    private val listener: RoomListener,
    private val route: AudioRoute,
    private val deviceDiag: AndroidAudioDiag,
) : RoomConnection {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The newest level of each remote voice (by track sid) and of the microphone, written on the audio threads. */
    private val levels = ConcurrentHashMap<String, Float>()
    private val owners = ConcurrentHashMap<String, String>()
    private val sinks = ConcurrentHashMap<String, Pair<RemoteAudioTrack, AudioTrackSink>>()

    /** This device's own level as it goes out, from the sender's statistics. */
    @Volatile
    private var selfLevel = 0f
    private var selfPoll: Job? = null
    private var voicesOn = true
    private var closed = false

    /** The gain of each remote voice (the viewer's balance), put on the voices that are there and on those that come. */
    @Volatile
    private var voiceGain = 1.0

    /** The receivers' running counters at the last report, to take the next window's means from. */
    private var diagTotals: Map<String, InboundTotals> = emptyMap()

    override val withHeadset: Boolean = route.headset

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
        runCatching { track.setVolume(voiceGain) }
        // held while the app is away: a voice that comes meanwhile is held too
        if (!voicesOn) track.enabled = false
    }

    override fun setVoiceGain(gain: Double) {
        if (closed) return
        voiceGain = gain.coerceIn(0.0, MAX_VOICE_GAIN)
        for ((_, entry) in sinks) runCatching { entry.first.setVolume(voiceGain) }
    }

    override suspend fun diagnose(): VoiceDiag? {
        if (closed || room.state != Room.State.CONNECTED) return null
        val subscriber = statistics { room.getSubscriberRTCStats(it) }
        val publisher = statistics { room.getPublisherRTCStats(it) }
        if (closed) return null
        val reading = buildVoiceDiag(deviceDiag.read(), subscriber, publisher, diagTotals, System.currentTimeMillis().toDouble())
        diagTotals = reading.totals
        return reading.report
    }

    /** One report of the library's statistics as entries; none when it does not come in [STATS_TIMEOUT_MS] or cannot be had. */
    private suspend fun statistics(request: (RTCStatsCollectorCallback) -> Unit): List<StatEntry> = try {
        withTimeoutOrNull(STATS_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                request(
                    RTCStatsCollectorCallback { report ->
                        if (continuation.isActive) continuation.resume(report.statsMap.values.map { StatEntry(it.id, it.type, it.members) })
                    },
                )
            }
        } ?: emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    override fun setVoices(on: Boolean) {
        if (closed) return
        voicesOn = on
        // the call route only while the voices are heard: an app in the background is not to hold the phone in a call
        route.forVoices(on)
        for ((_, entry) in sinks) runCatching { entry.first.enabled = on }
        // a held voice has no level (the tracks give silence)
        if (!on) for (sid in levels.keys) levels[sid] = 0f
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
            stopSelfLevel()
            if (on) {
                if (!ok) {
                    micOn = false
                    return false
                }
                (room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)?.track as? LocalAudioTrack)?.let(::watchSelfLevel)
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

    /**
     * Reads the level of what [track] sends every [SELF_LEVEL_EVERY_MS], from its sender's statistics: that is the level after
     * the platform's and the library's echo cancelling and noise suppression. The microphone's own samples (a sink on the track)
     * are taken before them and carry whatever the speaker plays, the film included.
     */
    private fun watchSelfLevel(track: LocalAudioTrack) {
        selfPoll = scope.launch {
            while (isActive) {
                delay(SELF_LEVEL_EVERY_MS)
                val report = try {
                    track.getRTCStats()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                selfLevel = audioLevelOf(report?.statsMap?.values) ?: 0f
            }
        }
    }

    private fun stopSelfLevel() {
        selfPoll?.cancel()
        selfPoll = null
    }

    override fun disconnect() {
        if (closed) return
        closed = true
        stopSelfLevel()
        for (sid in sinks.keys.toList()) drop(sid)
        scope.cancel()
        runCatching { room.release() }
        // the mode and the route as they were before the room
        route.release()
    }

    companion object {
        /** How often the voices' levels are read (milliseconds). */
        const val LEVEL_EVERY_MS = 50L

        /** How often this device's own level is read from the sender's statistics (milliseconds). */
        const val SELF_LEVEL_EVERY_MS = 100L

        /** The most gain `setVolume` takes (libwebrtc: a gain in 0..10). */
        const val MAX_VOICE_GAIN = 10.0

        /** How long a statistics report is waited for (milliseconds). */
        const val STATS_TIMEOUT_MS = 2_000L
    }
}

/**
 * The level (0..1, linear RMS) of the audio the library sends, from the statistics of its sender: the `audioLevel` of the
 * audio `media-source`. Null when the statistics carry none (nothing sent yet).
 */
internal fun audioLevelOf(stats: Collection<RTCStats>?): Float? {
    for (stat in stats ?: return null) {
        if (stat.type != "media-source") continue
        val members = stat.members
        val kind = members["kind"]
        if (kind != null && kind != "audio") continue
        val level = (members["audioLevel"] as? Number)?.toFloat() ?: continue
        return level.coerceIn(0f, 1f)
    }
    return null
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
