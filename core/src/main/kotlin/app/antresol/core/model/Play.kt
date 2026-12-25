package app.antresol.core.model

import kotlinx.serialization.Serializable

/** What the player can decode; sent as `caps` to `/api/play`. Without caps the server transcodes everything. */
@Serializable
data class PlaybackCaps(
    val videoCodecs: List<String> = emptyList(),
    val audioCodecs: List<String> = emptyList(),
    val containers: List<String> = emptyList(),
    val maxHeight: Int? = null,
    val maxBitrate: Long? = null,
    val hevcNeedsHvc1: Boolean? = null,
    /**
     * Dolby Vision profiles the player shows right (5, 8…); null: not said (the server then goes by
     * the platform). Profile 5 has no base layer another decoder shows: without a Dolby Vision
     * decoder it comes out green and purple, so the server refuses it instead.
     */
    val dvProfiles: List<Int>? = null,
) {
    companion object {
        /** A safe ExoPlayer baseline; apps refine it from MediaCodecList. `mkv` enables direct MKV play; QuickTime `mov` plays through the MP4 extractor. */
        val EXOPLAYER_BASELINE = PlaybackCaps(
            videoCodecs = listOf("h264", "hevc"),
            audioCodecs = listOf("aac", "mp3", "ac3", "eac3", "opus", "flac"),
            containers = listOf("mp4", "mov", "mkv", "webm"),
        )
    }
}

/** Values for [PlayRequest.quality]. */
object Quality {
    const val AUTO = "auto"
    const val ORIGINAL = "original"
    const val P1080 = "1080"
    const val P720 = "720"
    const val P480 = "480"
    val ALL = listOf(AUTO, ORIGINAL, P1080, P720, P480)
}

/** Body of `POST /api/play/{fileId}`. Null fields are omitted. */
@Serializable
data class PlayRequest(
    val caps: PlaybackCaps,
    val startSec: Double? = null,
    val quality: String? = null,
    val audioIndex: Int? = null,
    /** The `src` of an external or cleaned track (index 2000+): it wins over the index. */
    val audioSrc: String? = null,
    val replaceSession: String? = null,
    val burnSubtitle: Int? = null,
    /** «Усиление диалогов», one of [EnhanceDialogue]; an older server ignores it. */
    val enhanceDialogue: String? = null,
)

/** Values of [PlayRequest.enhanceDialogue]: the profile's choice, or on or off, which the server keeps as the profile's. */
object EnhanceDialogue {
    const val AUTO = "auto"
    const val ON = "on"
    const val OFF = "off"
}

/** The switch «Усиление диалогов» of the track that plays. */
@Serializable
data class DialogueState(
    val on: Boolean = false,
    val state: String = "",
) {
    /** On, but the track plays as it is until the server has isolated its speech. */
    val isPreparing: Boolean get() = on && state == "preparing"
}

/** Values of [PlayResponse.mode]. */
object PlayMode {
    const val DIRECT = "direct"
    const val REMUX = "remux"
    const val TRANSCODE = "transcode"
}

@Serializable
data class PlayResponse(
    val mode: String,
    /** `/api/stream/{fileId}` for direct play or `/api/hls/{session}/index.m3u8`. */
    val url: String,
    val reason: String = "",
    /** Effective start. For HLS, playlist time 0 is this position in the file. */
    val startSec: Double = 0.0,
    val durationMs: Long = 0,
    val audioIndex: Int? = null,
    val audio: List<AudioTrack> = emptyList(),
    val subtitles: List<SubTrack> = emptyList(),
    val quality: QualityInfo = QualityInfo(),
    val hlsComplete: Boolean = false,
    val burnedSubtitle: Int? = null,
    /** The recap, intro and credits of the file (file time, seconds); empty on older servers. */
    val segments: List<PlaySegment> = emptyList(),
    /** Null: the track cannot be enhanced, or an older server. */
    val dialogue: DialogueState? = null,
) {
    val isHls: Boolean get() = mode != PlayMode.DIRECT

    /** The HLS session id parsed from [url], or null for direct play. */
    val hlsSession: String? get() = hlsSessionFromUrl(url)

    companion object {
        private val HLS_URL = Regex("""/api/hls/([^/?#]+)/""")

        fun hlsSessionFromUrl(url: String): String? = HLS_URL.find(url)?.groupValues?.get(1)
    }
}

/** One skip segment of [PlayResponse.segments]: [kind] is `recap`, `intro` or `credits`. */
@Serializable
data class PlaySegment(
    val kind: String = "",
    val startSec: Double = 0.0,
    val endSec: Double = 0.0,
)

@Serializable
data class QualityInfo(
    val selected: String = "",
    val applied: String = "",
    val remote: Boolean = false,
)

/** `PUT /api/hls/{session}` keepalive response. */
@Serializable
data class HlsStatus(
    val segments: Int = 0,
    val running: Boolean = false,
    val paused: Boolean = false,
)
