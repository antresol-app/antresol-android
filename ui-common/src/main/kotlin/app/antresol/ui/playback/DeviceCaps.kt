package app.antresol.ui.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import app.antresol.core.model.OfferCaps
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.playback.CodecSupport
import app.antresol.core.playback.DataSaver

/**
 * The `/api/play` caps of this device for ExoPlayer: decoders from [MediaCodecList] (HEVC, VP9, AV1,
 * AC-3/E-AC-3), Dolby passthrough ExoPlayer's audio sink can use on the current output, and the
 * tallest video the hardware decoders handle (a stick that decodes 1080p at most gets 4K transcoded).
 */
@OptIn(UnstableApi::class)
object DeviceCaps {
    @Volatile
    private var decoderMimes: Set<String>? = null

    @Volatile
    private var decoderMaxHeight: Int? = null

    /**
     * Enumerates the codecs on first use (slow on low-end sticks): call off the main thread.
     * The display does not limit the height: any decodable video is scaled to the surface, and a TV
     * device may name only the 1080p mode its interface is drawn in while it shows video in 4K. The
     * user's quality setting decides the rest.
     */
    fun current(context: Context): PlaybackCaps =
        CodecSupport.caps(decoders(), passthrough(context), decoderHeight()?.takeIf { it >= MIN_PLAUSIBLE_HEIGHT }, dvDecoderProfiles())

    /**
     * What the server is told when a title's offers are asked: the codecs, Dolby Vision profiles and height of
     * [current], the tallest picture each decoder is given ([UnstatedSizes] counted), whether the screen shows HDR and
     * that HEVC plays in MPEG-TS segments. With [dataSaver] the height is the saver's. Slow on first use, like [current].
     * The screen's size is not told: a stick names the 1080p its interface is drawn in while it shows video in 4K.
     */
    fun offerCaps(context: Context, dataSaver: Boolean = false): OfferCaps {
        val caps = current(context)
        return OfferCaps(
            videoCodecs = caps.videoCodecs,
            maxHeight = DataSaver.maxHeight(caps.maxHeight, dataSaver),
            maxHeights = maxHeights(caps.videoCodecs).ifEmpty { null },
            hdr = screenShowsHdr(context),
            dvProfiles = caps.dvProfiles,
            hevcTS = true.takeIf { "hevc" in caps.videoCodecs },
        )
    }

    private fun maxHeights(codecs: List<String>): Map<String, Int> {
        val decoders = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && it.isHardware() }
        }.getOrDefault(emptyList())
        return buildMap {
            for (codec in codecs) {
                val mime = CodecSupport.VIDEO_MIMES[codec] ?: continue
                val tallest = decoders.mapNotNull { info ->
                    runCatching {
                        val type = info.supportedTypes.firstOrNull { it.equals(mime, ignoreCase = true) } ?: return@runCatching null
                        val video = info.getCapabilitiesForType(type).videoCapabilities ?: return@runCatching null
                        OFFER_SIZES.firstOrNull { (w, h) -> UnstatedSizes.takes(info.name, video, w, h) }?.second
                    }.getOrNull()
                }.maxOrNull()
                if (tallest != null) put(codec, tallest)
            }
        }
    }

    /** Null when the screen does not say. */
    @Suppress("DEPRECATION") // the per-mode list that replaces it (API 34) is empty on many TV devices
    private fun screenShowsHdr(context: Context): Boolean? = runCatching {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        display.hdrCapabilities?.supportedHdrTypes?.isNotEmpty()
    }.getOrNull()

    /** Slow on first use, like [current]. */
    internal fun hasDolbyVisionDecoder(): Boolean = dvDecoderProfiles().isNotEmpty()

    @Volatile
    private var dvProfiles: Set<Int>? = null

    /**
     * The Dolby Vision profiles a hardware `video/dolby-vision` decoder declares (dvhe.05 is what
     * profile 5 needs). Most TVs and boxes have none.
     */
    @Synchronized
    private fun dvDecoderProfiles(): Set<Int> = dvProfiles ?: runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && it.isHardware() }
            .flatMapTo(HashSet()) { info ->
                info.supportedTypes.filter { it.equals(DV_MIME, ignoreCase = true) }.flatMap { type ->
                    info.getCapabilitiesForType(type).profileLevels.mapNotNull { CodecSupport.dvProfileOf(it.profile) }
                }
            }
    }.getOrDefault(emptySet()).also { dvProfiles = it }

    /**
     * The tallest standard size (2160 or 1080 lines, landscape) a hardware H.264/HEVC decoder
     * accepts. `supportedHeights` is not used: it counts portrait sizes (1920 for a 1080p decoder).
     * Computed once; [NO_LIMIT] caches "unknown".
     */
    @Synchronized
    private fun decoderHeight(): Int? {
        val cached = decoderMaxHeight ?: runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { !it.isEncoder && it.isHardware() }
                .flatMap { info ->
                    info.supportedTypes
                        .filter { it.lowercase() in SIZE_LIMITED_MIMES }
                        .mapNotNull { type ->
                            val video = info.getCapabilitiesForType(type).videoCapabilities ?: return@mapNotNull null
                            STANDARD_SIZES.firstOrNull { (w, h) -> video.isSizeSupported(w, h) }?.second
                        }
                }
                .maxOrNull()
        }.getOrNull().let { it ?: NO_LIMIT }.also { decoderMaxHeight = it }
        return cached.takeIf { it != NO_LIMIT }
    }

    /**
     * Decoder MIME types. Video counts only hardware decoders: a software VP9/AV1/HEVC decoder
     * stutters on TV-class CPUs, and the server transcodes to H.264 instead.
     */
    @Synchronized
    private fun decoders(): Set<String> = decoderMimes ?: runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filterNot { it.isEncoder }
            .flatMapTo(HashSet()) { info ->
                info.supportedTypes.map { it.lowercase() }.filter { !it.startsWith("video/") || info.isHardware() }
            }
    }.getOrDefault(emptySet()).also { decoderMimes = it }

    private fun MediaCodecInfo.isHardware(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isHardwareAccelerated
        } else {
            val lower = name.lowercase()
            !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.") && !lower.contains(".sw.")
        }

    /**
     * Re-read on every call: the audio output can change (a receiver switched on). Uses the same
     * source as ExoPlayer's audio sink, so the caps claim exactly what the renderer will bitstream.
     */
    private fun passthrough(context: Context): Set<String> {
        val capabilities = runCatching { AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null) }
            .getOrNull() ?: return emptySet()
        return buildSet {
            if (capabilities.supportsEncoding(C.ENCODING_AC3)) add("ac3")
            if (capabilities.supportsEncoding(C.ENCODING_E_AC3)) add("eac3")
        }
    }

    private const val DV_MIME = "video/dolby-vision"
    private const val MIN_PLAUSIBLE_HEIGHT = 720
    private const val NO_LIMIT = -1
    private val SIZE_LIMITED_MIMES = setOf("video/avc", "video/hevc")
    private val STANDARD_SIZES = listOf(3840 to 2160, 1920 to 1080, 1280 to 720)
    private val OFFER_SIZES = listOf(3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720)
}
