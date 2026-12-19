package app.antresol.core.together

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The voice's diagnostics (`POST /api/me/together/{id}/diag`, one log line on the server per report): what this device's audio
// and the room's connection look like every [VOICE_DIAG_EVERY_MS], so a delay or a quiet voice heard in a real test can be placed
// without anyone opening a debugger. The server's shape is internal/api/together_diag.go and the web's twin is
// web/src/together/voiceDiag.ts: a field that could not be read is left out, never guessed. Nothing here names anybody.

/** How often a report goes (milliseconds); the server takes one per profile every 4 s. */
const val VOICE_DIAG_EVERY_MS = 5_000L

/** The most incoming voices a report describes (a session has four profiles at most: three others). */
const val VOICE_DIAG_MAX_VOICES = 3

/** One incoming voice over the report's window; a field that could not be read is null. */
@Serializable
data class VoiceDiagIn(
    /** The jitter buffer's and the playout's mean delay over the window (ms). */
    val jbMs: Double? = null,
    val jbTargetMs: Double? = null,
    val playoutMs: Double? = null,
    /** Now minus the estimated playout timestamp: mouth (as the sender stamped it) to playout, if both clocks keep time (ms). */
    val e2eMs: Double? = null,
    val lost: Double? = null,
    val concealed: Double? = null,
    val samples: Double? = null,
    val emitted: Double? = null,
)

/** The report, as the server takes it. Words are letters, digits, `.`, `_` and `-` up to 40 characters. */
@Serializable
data class VoiceDiag(
    val platform: String = "android",
    @SerialName("in") val input: String? = null,
    val out: String? = null,
    val mode: String? = null,
    val vp: String? = null,
    val cand: String? = null,
    val proto: String? = null,
    val echoIn: Boolean? = null,
    val echoOn: Boolean? = null,
    /** The microphone's echo return loss and its enhancement (dB), where the library gives them. */
    val erl: Double? = null,
    val erle: Double? = null,
    val rate: Double? = null,
    val engOutRate: Double? = null,
    val engInRate: Double? = null,
    val ioMs: Double? = null,
    val inLatMs: Double? = null,
    val outLatMs: Double? = null,
    val rttMs: Double? = null,
    val outPackets: Double? = null,
    val outRttMs: Double? = null,
    val voices: List<VoiceDiagIn> = emptyList(),
)

/** What the phone's audio system says (the platform's side of a report); null is "not read". */
data class AudioDeviceDiag(
    val input: String? = null,
    val out: String? = null,
    val mode: String? = null,
    val vp: String? = null,
    val echoIn: Boolean? = null,
    val rate: Double? = null,
    val ioMs: Double? = null,
    val inLatMs: Double? = null,
    val outLatMs: Double? = null,
)

/** One entry of a WebRTC statistics report, as the voice library hands it over: its [type], [id] and [members] (numbers of any kind). */
data class StatEntry(val id: String, val type: String, val members: Map<String, Any?>)

/** The running counters of one receiver, kept to take the next window's means from. */
data class InboundTotals(
    val jbDelay: Double = 0.0,
    val jbTarget: Double = 0.0,
    val emitted: Double = 0.0,
    val playout: Double = 0.0,
    val playoutSamples: Double = 0.0,
)

/** The selected candidate pair: the local candidate's type and protocol and its round trip (ms). */
data class SelectedPair(val cand: String? = null, val proto: String? = null, val rttMs: Double? = null)

/** The microphone's sender report: packets sent, the round trip the far end reported, the echo canceller's loss and enhancement. */
data class OutboundDiag(
    val outPackets: Double? = null,
    val outRttMs: Double? = null,
    val erl: Double? = null,
    val erle: Double? = null,
)

/** Milliseconds between 1900 (the NTP epoch) and 1970. */
private const val NTP_UNIX_MS = 2_208_988_800_000.0
private const val MAX_MS = 600_000.0
private val WORD = Regex("^[A-Za-z0-9._-]{1,40}$")

private fun num(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }

private fun word(v: Any?): String? = (v as? String)?.takeIf { WORD.matches(it) }

/** The non-negative value, rounded to 0.1 (a report stays small). */
private fun ms(v: Double?): Double? = if (v == null || v < 0) null else (v * 10).roundToLong() / 10.0

private fun secToMs(v: Any?): Double? = num(v)?.let { ms(it * 1000) }

private fun List<StatEntry>.byId(id: Any?): StatEntry? = if (id is String) firstOrNull { it.id == id } else null

private fun List<StatEntry>.ofType(type: String) = filter { it.type == type }

/** The selected candidate pair of a report (the transport's, else a nominated one that succeeded, else a selected one). */
fun selectedPair(stats: List<StatEntry>): SelectedPair {
    val transport = stats.ofType("transport").firstOrNull()
    val pairs = stats.ofType("candidate-pair")
    val pair = stats.byId(transport?.members?.get("selectedCandidatePairId"))
        ?: pairs.firstOrNull { it.members["nominated"] == true && it.members["state"] == "succeeded" }
        ?: pairs.firstOrNull { it.members["selected"] == true }
        ?: return SelectedPair()
    val local = stats.byId(pair.members["localCandidateId"])
    return SelectedPair(
        cand = word(local?.members?.get("candidateType")),
        proto = word(local?.members?.get("protocol")),
        rttMs = secToMs(pair.members["currentRoundTripTime"]),
    )
}

/** An incoming voice's report. */
data class InboundReading(val id: String, val voice: VoiceDiagIn, val totals: InboundTotals)

/**
 * Each audio receiver of [stats], taken against its totals of the last report ([prev] by the receiver's id; absent: the means are
 * of the whole call so far). [nowMs] is this device's wall clock in milliseconds (for the estimated mouth-to-ear).
 */
fun inboundVoices(stats: List<StatEntry>, prev: Map<String, InboundTotals>, nowMs: Double): List<InboundReading> =
    stats.ofType("inbound-rtp").filter { it.members["kind"] == "audio" }.map { rtp ->
        val m = rtp.members
        val playout = stats.byId(m["playoutId"]) ?: if (m["playoutId"] == null) stats.ofType("media-playout").firstOrNull() else null
        val totals = InboundTotals(
            jbDelay = num(m["jitterBufferDelay"]) ?: 0.0,
            jbTarget = num(m["jitterBufferTargetDelay"]) ?: 0.0,
            emitted = num(m["jitterBufferEmittedCount"]) ?: 0.0,
            playout = num(playout?.members?.get("totalPlayoutDelay")) ?: 0.0,
            playoutSamples = num(playout?.members?.get("totalSamplesCount")) ?: 0.0,
        )
        val p = prev[rtp.id] ?: InboundTotals()
        val dEmitted = totals.emitted - p.emitted
        val dSamples = totals.playoutSamples - p.playoutSamples
        fun mean(d: Double, n: Double) = if (n > 0) ms(d / n * 1000) else null
        val est = num(m["estimatedPlayoutTimestamp"])
        // the NTP epoch per the spec; a library that gives it in Unix time is taken as it is
        val e2e = if (est == null || est <= 0) null else nowMs + (if (est > NTP_UNIX_MS) NTP_UNIX_MS else 0.0) - est
        InboundReading(
            id = rtp.id,
            voice = VoiceDiagIn(
                jbMs = mean(totals.jbDelay - p.jbDelay, dEmitted),
                jbTargetMs = mean(totals.jbTarget - p.jbTarget, dEmitted),
                playoutMs = if (playout != null) mean(totals.playout - p.playout, dSamples) else null,
                e2eMs = if (e2e == null || abs(e2e) > MAX_MS) null else e2e.roundToLong().toDouble(),
                lost = num(m["packetsLost"]),
                concealed = num(m["concealedSamples"])?.takeIf { it >= 0 },
                samples = num(m["totalSamplesReceived"])?.takeIf { it >= 0 },
                emitted = num(m["jitterBufferEmittedCount"])?.takeIf { it >= 0 },
            ),
            totals = totals,
        )
    }

/** The microphone's sender report. */
fun outboundDiag(stats: List<StatEntry>): OutboundDiag {
    val rtp = stats.ofType("outbound-rtp").firstOrNull { it.members["kind"] == "audio" }
    val remote = stats.ofType("remote-inbound-rtp").firstOrNull { it.members["kind"] == "audio" }
    val source = stats.ofType("media-source").firstOrNull { it.members["kind"] == "audio" }
    fun db(v: Any?) = num(v)?.takeIf { abs(it) <= 200 }?.let { (it * 10).roundToLong() / 10.0 }
    return OutboundDiag(
        outPackets = num(rtp?.members?.get("packetsSent"))?.takeIf { it >= 0 },
        outRttMs = secToMs(remote?.members?.get("roundTripTime")),
        erl = db(source?.members?.get("echoReturnLoss")),
        erle = db(source?.members?.get("echoReturnLossEnhancement")),
    )
}

/** A report and the receivers' totals to take the next one's means from. */
data class VoiceDiagReading(val report: VoiceDiag, val totals: Map<String, InboundTotals>)

/**
 * The report from what the phone's audio says ([device]) and the library's statistics: [subscriber] (the voices coming in) and
 * [publisher] (the microphone going out; either may be empty). The candidate pair is the subscriber's, else the publisher's.
 */
fun buildVoiceDiag(
    device: AudioDeviceDiag,
    subscriber: List<StatEntry>,
    publisher: List<StatEntry>,
    prev: Map<String, InboundTotals>,
    nowMs: Double,
): VoiceDiagReading {
    val pair = selectedPair(subscriber).takeIf { it.cand != null || it.rttMs != null } ?: selectedPair(publisher)
    val out = outboundDiag(publisher)
    val voices = inboundVoices(subscriber, prev, nowMs)
    return VoiceDiagReading(
        report = VoiceDiag(
            input = word(device.input),
            out = word(device.out),
            mode = word(device.mode),
            vp = word(device.vp),
            cand = pair.cand,
            proto = pair.proto,
            echoIn = device.echoIn,
            erl = out.erl,
            erle = out.erle,
            rate = device.rate?.takeIf { it in 0.0..768_000.0 },
            ioMs = ms(device.ioMs)?.takeIf { it <= MAX_MS },
            inLatMs = ms(device.inLatMs)?.takeIf { it <= MAX_MS },
            outLatMs = ms(device.outLatMs)?.takeIf { it <= MAX_MS },
            rttMs = pair.rttMs?.takeIf { it <= MAX_MS },
            outPackets = out.outPackets,
            outRttMs = out.outRttMs?.takeIf { it <= MAX_MS },
            voices = voices.take(VOICE_DIAG_MAX_VOICES).map { it.voice },
        ),
        totals = voices.associate { it.id to it.totals },
    )
}
