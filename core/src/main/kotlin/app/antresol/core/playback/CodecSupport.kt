package app.antresol.core.playback

import app.antresol.core.model.PlaybackCaps

/**
 * Builds `/api/play` caps for ExoPlayer from what the device decodes. Apps pass the MIME types of
 * the decoders found in `MediaCodecList` plus the encodings the audio output passes through.
 */
object CodecSupport {
    /** API video codec name → decoder MIME type. H.264 is always present on Android. */
    val VIDEO_MIMES: Map<String, String> = linkedMapOf(
        "h264" to "video/avc",
        "hevc" to "video/hevc",
        "vp9" to "video/x-vnd.on2.vp9",
        "av1" to "video/av01",
    )

    /** Audio codecs ExoPlayer decodes on every device (platform decoders since API 21). */
    val ALWAYS_AUDIO: List<String> = listOf("aac", "mp3", "opus", "flac")

    /** Dolby codecs: need a decoder or HDMI/optical passthrough. */
    val OPTIONAL_AUDIO_MIMES: Map<String, String> = linkedMapOf(
        "ac3" to "audio/ac3",
        "eac3" to "audio/eac3",
    )

    val CONTAINERS: List<String> = listOf("mp4", "mov", "mkv", "webm")

    /**
     * Dolby Vision profiles Media3 plays without a Dolby Vision decoder: it decodes the HEVC base
     * layer of 4 and 8 and the H.264 one of 9 (`MediaCodecUtil.getAlternativeCodecMimeType`).
     * Never 5: it has no such layer.
     */
    val DV_BASE_LAYER_PROFILES: Map<Int, String> = linkedMapOf(4 to "video/hevc", 8 to "video/hevc", 9 to "video/avc")

    /**
     * [decoderMimes]: lower-case MIME types with a decoder. [passthrough]: API codec names
     * (`ac3`, `eac3`) the current audio output accepts as a bitstream. [maxHeight]: the tallest video
     * the device can show and decode (null = no limit); the server transcodes larger sources.
     */
    fun caps(
        decoderMimes: Set<String>,
        passthrough: Set<String> = emptySet(),
        maxHeight: Int? = null,
        dvDecoderProfiles: Set<Int> = emptySet(),
    ): PlaybackCaps {
        val video = VIDEO_MIMES.filter { (name, mime) -> name == "h264" || mime in decoderMimes }.keys.toList()
        val optionalAudio = OPTIONAL_AUDIO_MIMES.filter { (name, mime) -> mime in decoderMimes || name in passthrough }.keys
        return PlaybackCaps(
            videoCodecs = video,
            audioCodecs = ALWAYS_AUDIO + optionalAudio,
            containers = CONTAINERS,
            maxHeight = maxHeight,
            dvProfiles = dvProfiles(decoderMimes, dvDecoderProfiles),
        )
    }

    /**
     * The Dolby Vision profiles to announce: those a Dolby Vision decoder declares
     * ([dvDecoderProfiles], from [dvProfileOf]) and those whose base layer Media3 decodes instead.
     */
    fun dvProfiles(decoderMimes: Set<String>, dvDecoderProfiles: Set<Int>): List<Int> =
        (dvDecoderProfiles + DV_BASE_LAYER_PROFILES.filter { (_, mime) -> mime == "video/avc" || mime in decoderMimes }.keys)
            .sorted()

    /** The Dolby Vision profile number of a `MediaCodecInfo.CodecProfileLevel.DolbyVisionProfile*` value. */
    fun dvProfileOf(codecProfile: Int): Int? = DV_CODEC_PROFILES[codecProfile]

    private val DV_CODEC_PROFILES: Map<Int, Int> = mapOf(
        0x1 to 0, 0x2 to 1, 0x4 to 2, 0x8 to 3, 0x10 to 4, 0x20 to 5, 0x40 to 6, 0x80 to 7, 0x100 to 8, 0x200 to 9,
        0x400 to 10,
    )

    /** The tallest video asked for once the device failed to decode a stream it claimed to support. */
    const val SAFE_MAX_HEIGHT = 1080

    /**
     * Caps after the video decoder failed on a direct stream: H.264 up to [SAFE_MAX_HEIGHT] only, so
     * the server remuxes or transcodes what the hardware cannot actually decode. Null when the caps
     * are already that small (nothing left to try).
     */
    fun withoutFailingVideo(caps: PlaybackCaps): PlaybackCaps? {
        val reduced = caps.copy(
            videoCodecs = listOf("h264"),
            maxHeight = minOf(caps.maxHeight ?: SAFE_MAX_HEIGHT, SAFE_MAX_HEIGHT),
            // a Dolby Vision decoder that failed is not trusted either: the server refuses profile 5
            dvProfiles = caps.dvProfiles?.filter { it in DV_BASE_LAYER_PROFILES },
        )
        return reduced.takeIf { it != caps }
    }

    /** Caps after the audio output failed (a Dolby bitstream it could not take): decoded codecs only. */
    fun withoutFailingAudio(caps: PlaybackCaps): PlaybackCaps? {
        val reduced = caps.copy(audioCodecs = caps.audioCodecs.filter { it in ALWAYS_AUDIO })
        return reduced.takeIf { it != caps }
    }
}
