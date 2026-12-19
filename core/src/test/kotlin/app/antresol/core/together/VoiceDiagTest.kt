package app.antresol.core.together

import app.antresol.core.api.AntresolClient
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The voice's report: built from the library's statistics the way the web's is, and in a shape the server's validator takes. */
class VoiceDiagTest {
    private fun stat(type: String, id: String = "id-$type", vararg members: Pair<String, Any?>) = StatEntry(id, type, mapOf(*members))

    private val device = AudioDeviceDiag(
        input = "builtin_mic",
        out = "builtin_speaker",
        mode = "in_communication",
        vp = "hw",
        echoIn = true,
        rate = 48_000.0,
        ioMs = 10.0,
    )

    private fun subscriber(
        jbDelay: Double,
        jbTarget: Double,
        emitted: Long,
        playout: Double,
        samples: Long,
        id: String = "in1",
        extra: List<StatEntry> = emptyList(),
    ) = listOf(
        stat("transport", members = arrayOf("selectedCandidatePairId" to "pair")),
        stat("candidate-pair", "pair", "localCandidateId" to "lc", "currentRoundTripTime" to 0.0456, "state" to "succeeded"),
        stat("local-candidate", "lc", "candidateType" to "srflx", "protocol" to "udp"),
        stat(
            "inbound-rtp", id,
            "kind" to "audio",
            "playoutId" to "po",
            "jitterBufferDelay" to jbDelay,
            "jitterBufferTargetDelay" to jbTarget,
            "jitterBufferEmittedCount" to emitted,
            "packetsLost" to 3L,
            "concealedSamples" to 120L,
            "totalSamplesReceived" to 96_000L,
            "estimatedPlayoutTimestamp" to 999_850.0,
        ),
        stat("media-playout", "po", "totalPlayoutDelay" to playout, "totalSamplesCount" to samples),
    ) + extra

    private val publisher = listOf(
        stat("outbound-rtp", members = arrayOf("kind" to "audio", "packetsSent" to 250L)),
        stat("remote-inbound-rtp", members = arrayOf("kind" to "audio", "roundTripTime" to 0.0612)),
        stat("media-source", members = arrayOf("kind" to "audio", "echoReturnLoss" to 31.04, "echoReturnLossEnhancement" to 4.26)),
    )

    @Test
    fun theFirstReportTakesTheMeansOfTheWholeCallSoFar() {
        // 96000 jitter-buffer samples that waited 3840 s·samples in all: 40 ms; the target 4800: 50 ms; the playout 9600 over 96000: 100 ms
        val reading = buildVoiceDiag(device, subscriber(3_840.0, 4_800.0, 96_000, 9_600.0, 96_000), publisher, emptyMap(), nowMs = 1_000_000.0)
        val report = reading.report
        assertEquals("android", report.platform)
        assertEquals("builtin_mic", report.input)
        assertEquals("builtin_speaker", report.out)
        assertEquals("in_communication", report.mode)
        assertEquals("hw", report.vp)
        assertEquals(true, report.echoIn)
        assertEquals(48_000.0, report.rate!!, 0.0)
        assertEquals(10.0, report.ioMs!!, 0.0)
        assertEquals("srflx", report.cand)
        assertEquals("udp", report.proto)
        assertEquals(45.6, report.rttMs!!, 1e-9)
        assertEquals(250.0, report.outPackets!!, 0.0)
        assertEquals(61.2, report.outRttMs!!, 1e-9)
        assertEquals(31.0, report.erl!!, 1e-9)
        assertEquals(4.3, report.erle!!, 1e-9)
        val voice = report.voices.single()
        assertEquals(40.0, voice.jbMs!!, 1e-9)
        assertEquals(50.0, voice.jbTargetMs!!, 1e-9)
        assertEquals(100.0, voice.playoutMs!!, 1e-9)
        assertEquals(150.0, voice.e2eMs!!, 0.0)
        assertEquals(3.0, voice.lost!!, 0.0)
        assertEquals(120.0, voice.concealed!!, 0.0)
        assertEquals(96_000.0, voice.samples!!, 0.0)
        assertEquals(96_000.0, voice.emitted!!, 0.0)
    }

    @Test
    fun theNextReportTakesTheMeansOfItsOwnWindow() {
        val first = buildVoiceDiag(device, subscriber(3_840.0, 4_800.0, 96_000, 9_600.0, 96_000), publisher, emptyMap(), 1_000_000.0)
        // 48000 more samples that waited 3840 s·samples more: 80 ms; the playout 4800 over 48000: 100 ms
        val second = buildVoiceDiag(device, subscriber(7_680.0, 7_200.0, 144_000, 14_400.0, 144_000), publisher, first.totals, 1_000_000.0)
        val voice = second.report.voices.single()
        assertEquals(80.0, voice.jbMs!!, 1e-9)
        assertEquals(50.0, voice.jbTargetMs!!, 1e-9)
        assertEquals(100.0, voice.playoutMs!!, 1e-9)
        assertEquals(144_000.0, voice.emitted!!, 0.0)
    }

    // A window in which nothing came out gives no mean, not zero.
    @Test
    fun aWindowWithoutSamplesHasNoMeans() {
        val first = buildVoiceDiag(device, subscriber(3_840.0, 4_800.0, 96_000, 9_600.0, 96_000), publisher, emptyMap(), 1_000_000.0)
        val second = buildVoiceDiag(device, subscriber(3_840.0, 4_800.0, 96_000, 9_600.0, 96_000), publisher, first.totals, 1_000_000.0)
        val voice = second.report.voices.single()
        assertNull(voice.jbMs)
        assertNull(voice.jbTargetMs)
        assertNull(voice.playoutMs)
        assertEquals(96_000.0, voice.emitted!!, 0.0)
    }

    // What could not be read is left out: nothing is guessed, and the server takes the report all the same.
    @Test
    fun whatWasNotReadIsLeftOut() {
        val reading = buildVoiceDiag(AudioDeviceDiag(), emptyList(), emptyList(), emptyMap(), 0.0)
        val report = reading.report
        assertEquals(VoiceDiag(), report)
        val json = AntresolClient.json.encodeToJsonElement(VoiceDiag.serializer(), report).jsonObject
        assertEquals(setOf("platform", "voices"), json.keys)
        assertTrue(ServerValidator.accepts(report))
    }

    @Test
    fun theE2eIsReadFromBothClocksOfTheEstimate() {
        val ntp = 2_208_988_800_000.0
        val stats = listOf(stat("inbound-rtp", "a", "kind" to "audio", "estimatedPlayoutTimestamp" to ntp + 999_700.0))
        assertEquals(300.0, inboundVoices(stats, emptyMap(), 1_000_000.0).single().voice.e2eMs!!, 0.0)
        // an estimate far from now (the clocks are apart) is no estimate
        val far = listOf(stat("inbound-rtp", "a", "kind" to "audio", "estimatedPlayoutTimestamp" to 5_000.0))
        assertNull(inboundVoices(far, emptyMap(), 10_000_000.0).single().voice.e2eMs)
    }

    @Test
    fun theCandidatePairFallsBackToTheNominatedOne() {
        val stats = listOf(
            stat("candidate-pair", "p1", "state" to "failed", "nominated" to false),
            stat("candidate-pair", "p2", "state" to "succeeded", "nominated" to true, "localCandidateId" to "l", "currentRoundTripTime" to 0.02),
            stat("local-candidate", "l", "candidateType" to "relay", "protocol" to "tcp"),
        )
        assertEquals(SelectedPair("relay", "tcp", 20.0), selectedPair(stats))
        assertEquals(SelectedPair(), selectedPair(emptyList()))
    }

    // The subscriber's pair first; the publisher's when the subscriber has none.
    @Test
    fun thePublishersPairIsUsedWhenTheSubscriberHasNone() {
        val pub = publisher + listOf(
            stat("transport", members = arrayOf("selectedCandidatePairId" to "pp")),
            stat("candidate-pair", "pp", "localCandidateId" to "pl", "currentRoundTripTime" to 0.03),
            stat("local-candidate", "pl", "candidateType" to "host", "protocol" to "udp"),
        )
        val report = buildVoiceDiag(device, emptyList(), pub, emptyMap(), 0.0).report
        assertEquals("host", report.cand)
        assertEquals(30.0, report.rttMs!!, 1e-9)
    }

    // A session has three others at most; the server refuses more.
    @Test
    fun noMoreThanThreeVoicesAreReported() {
        val voices = (1..5).map { stat("inbound-rtp", "in$it", "kind" to "audio", "packetsLost" to 0L) }
        val report = buildVoiceDiag(device, voices, publisher, emptyMap(), 0.0).report
        assertEquals(3, report.voices.size)
        assertTrue(ServerValidator.accepts(report))
    }

    @Test
    fun aWordTheServerWouldRefuseIsLeftOut() {
        val odd = AudioDeviceDiag(input = "built in mic", out = "x".repeat(41), mode = "in_communication", vp = "")
        val report = buildVoiceDiag(odd, emptyList(), emptyList(), emptyMap(), 0.0).report
        assertNull(report.input)
        assertNull(report.out)
        assertNull(report.vp)
        assertEquals("in_communication", report.mode)
    }

    @Test
    fun aFullReportPassesTheServersValidator() {
        val reading = buildVoiceDiag(device, subscriber(3_840.0, 4_800.0, 96_000, 9_600.0, 96_000), publisher, emptyMap(), 1_000_000.0)
        assertTrue(ServerValidator.accepts(reading.report))
        // and the validator is not blind
        assertFalse(ServerValidator.accepts(reading.report.copy(platform = "symbian")))
        assertFalse(ServerValidator.accepts(reading.report.copy(rate = -1.0)))
        assertNotNull(reading.totals["in1"])
    }

    @Test
    fun theReportGoesEveryFiveSeconds() {
        assertEquals(5_000L, VOICE_DIAG_EVERY_MS)
    }

    /** A port of `togetherDiag.valid()` of internal/api/together_diag.go. */
    private object ServerValidator {
        private val word = Regex("^[A-Za-z0-9._-]{0,40}$")

        private fun num(v: Double?, lo: Double, hi: Double) = v == null || (v.isFinite() && v in lo..hi)

        fun accepts(d: VoiceDiag): Boolean {
            if (d.platform !in setOf("ios", "web", "android") || d.voices.size > 3) return false
            if (listOf(d.input, d.out, d.mode, d.vp, d.cand, d.proto).any { it != null && !word.matches(it) }) return false
            val ms = 600_000.0
            val count = 1e12
            if (!num(d.rate, 0.0, 768_000.0) || !num(d.engOutRate, 0.0, 768_000.0) || !num(d.engInRate, 0.0, 768_000.0) ||
                !num(d.ioMs, 0.0, ms) || !num(d.inLatMs, 0.0, ms) || !num(d.outLatMs, 0.0, ms) || !num(d.rttMs, 0.0, ms) ||
                !num(d.outPackets, 0.0, count) || !num(d.outRttMs, 0.0, ms) || !num(d.erl, -200.0, 200.0) || !num(d.erle, -200.0, 200.0)
            ) {
                return false
            }
            return d.voices.all {
                num(it.jbMs, 0.0, ms) && num(it.jbTargetMs, 0.0, ms) && num(it.playoutMs, 0.0, ms) && num(it.e2eMs, -ms, ms) &&
                    num(it.lost, -count, count) && num(it.concealed, 0.0, count) && num(it.samples, 0.0, count) && num(it.emitted, 0.0, count)
            }
        }
    }
}
