package app.antresol.core.playback

import app.antresol.core.model.PlaybackCaps
import org.junit.Assert.assertEquals
import org.junit.Test

class CodecSupportTest {
    @Test
    fun minimalDeviceGetsBaseline() {
        val caps = CodecSupport.caps(decoderMimes = setOf("video/avc", "audio/mp4a-latm"))
        assertEquals(listOf("h264"), caps.videoCodecs)
        assertEquals(listOf("aac", "mp3", "opus", "flac"), caps.audioCodecs)
        assertEquals(listOf("mp4", "mov", "mkv", "webm"), caps.containers)
    }

    @Test
    fun decodersAndPassthroughAddCodecs() {
        val caps = CodecSupport.caps(
            decoderMimes = setOf("video/avc", "video/hevc", "video/x-vnd.on2.vp9", "video/av01", "audio/ac3"),
            passthrough = setOf("eac3"),
        )
        assertEquals(listOf("h264", "hevc", "vp9", "av1"), caps.videoCodecs)
        assertEquals(listOf("aac", "mp3", "opus", "flac", "ac3", "eac3"), caps.audioCodecs)
    }

    @Test
    fun dolbyVisionWithoutADecoderIsTheBaseLayerProfilesOnly() {
        // the Mi TV of the report: HEVC, no Dolby Vision decoder; profile 5 must not be claimed
        assertEquals(listOf(4, 8, 9), CodecSupport.caps(setOf("video/avc", "video/hevc")).dvProfiles)
        assertEquals(listOf(9), CodecSupport.caps(setOf("video/avc")).dvProfiles)
    }

    @Test
    fun dolbyVisionDecoderProfilesAreAnnounced() {
        val dv = setOf(0x20, 0x100, 0x7).mapNotNull { CodecSupport.dvProfileOf(it) }.toSet()
        assertEquals(setOf(5, 8), dv)
        assertEquals(listOf(4, 5, 8, 9), CodecSupport.caps(setOf("video/hevc"), dvDecoderProfiles = dv).dvProfiles)
    }

    @Test
    fun anEmptyDolbyVisionListIsSentNotLeftOut() {
        // [] tells the server "none"; a missing field would mean "not said"
        val json = app.antresol.core.api.AntresolClient.json
        val body = json.encodeToString(PlaybackCaps.serializer(), PlaybackCaps(videoCodecs = listOf("h264"), dvProfiles = emptyList()))
        assertEquals(true, body.contains("\"dvProfiles\":[]"))
        assertEquals(false, json.encodeToString(PlaybackCaps.serializer(), PlaybackCaps()).contains("dvProfiles"))
    }

    @Test
    fun aFailedDecoderDropsTheDolbyVisionClaim() {
        val caps = CodecSupport.caps(setOf("video/hevc"), dvDecoderProfiles = setOf(5, 8))
        assertEquals(listOf(4, 8, 9), CodecSupport.withoutFailingVideo(caps)!!.dvProfiles)
    }

    @Test
    fun failingDecodersLowerTheCapsOnce() {
        val caps = CodecSupport.caps(setOf("video/hevc", "audio/eac3"), passthrough = setOf("ac3"), maxHeight = 2160)
        val video = CodecSupport.withoutFailingVideo(caps)!!
        assertEquals(listOf("h264"), video.videoCodecs)
        assertEquals(1080, video.maxHeight)
        assertEquals(null, CodecSupport.withoutFailingVideo(video))
        val audio = CodecSupport.withoutFailingAudio(caps)!!
        assertEquals(CodecSupport.ALWAYS_AUDIO, audio.audioCodecs)
        assertEquals(null, CodecSupport.withoutFailingAudio(audio))
    }
}
