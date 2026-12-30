package app.antresol.ui.playback

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.nio.ByteBuffer

/**
 * The renderers of the video players: ExoPlayer's, with [FreshCodecVideoRenderer] for the picture.
 * [dolbyVision]: the choice [DolbyVision] holds.
 */
@UnstableApi
internal class VideoRenderersFactory(context: Context, private val dolbyVision: Boolean = false) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        out.add(
            FreshCodecVideoRenderer(
                context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback,
                eventHandler, eventListener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY, dolbyVision,
            ),
        )
    }
}

/**
 * A video renderer that gives the decoder a new surface only by starting a new decoder on it.
 *
 * The picture's surface goes away whenever the player's window does (a screensaver, Home, another
 * app) and a new one comes back. ExoPlayer moves the running decoder onto the new surface
 * (`MediaCodec.setOutputSurface`, via a placeholder surface meanwhile), which some TV chips do
 * without an error and without a picture: sound and subtitles play on, the video stays black.
 * ExoPlayer starts a new decoder instead only on the devices it knows; here it always does. It
 * costs one decoder start when the window comes back, while the video is paused anyway.
 */
@UnstableApi
internal class FreshCodecVideoRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    private val selector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: VideoRendererEventListener?,
    maxDroppedFramesToNotify: Int,
    private val dolbyVision: Boolean,
) : MediaCodecVideoRenderer(
    context, codecAdapterFactory, selector, allowedJoiningTimeMs, enableDecoderFallback,
    eventHandler, eventListener, maxDroppedFramesToNotify,
) {
    /** Every decoder: a new surface means a new decoder (and no placeholder surface between). */
    public override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean = true

    /** No decoder runs without a surface either (Android 15's detached mode): it starts on the next one. */
    public override fun shouldUseDetachedSurface(codecInfo: MediaCodecInfo): Boolean = false

    public override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> = super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
        .let { if (dolbyVision) it else baseLayerFirst(format, it) }

    /** ExoPlayer names the Dolby Vision profile to the base layer's decoder too: there it is plain HEVC. */
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): MediaFormat = super.getMediaFormat(
        format, codecMimeType, codecMaxValues, codecOperatingRate, deviceNeedsNoPostProcessWorkaround, tunnelingAudioSessionId,
    ).also {
        if (codecMimeType == MimeTypes.VIDEO_H265 && format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) {
            it.setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.HEVCProfileMain10)
        }
    }

    /** The format given to the decoder last, and whether it is one of [UnstatedSizes]. */
    private var played: Format? = null
    private var unstated = false
    private val lateFrames = LateFrames()

    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        val answer = super.supportsFormat(mediaCodecSelector, format)
        if (RendererCapabilities.getFormatSupport(answer) != C.FORMAT_EXCEEDS_CAPABILITIES || unstatedBy(mediaCodecSelector, format) == null) return answer
        return RendererCapabilities.create(
            C.FORMAT_HANDLED,
            RendererCapabilities.getAdaptiveSupport(answer),
            RendererCapabilities.getTunnelingSupport(answer),
            RendererCapabilities.getHardwareAccelerationSupport(answer),
            RendererCapabilities.getDecoderSupport(answer),
        )
    }

    /** The decoder that takes [format] as one of [UnstatedSizes]: the first, the one that would play it. */
    private fun unstatedBy(selector: MediaCodecSelector, format: Format): String? =
        getDecoderInfos(selector, format, false).firstOrNull()
            ?.takeIf { !it.isFormatSupported(format) && UnstatedSizes.allows(it, format) }?.name

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        played = formatHolder.format
        unstated = played?.let { unstatedBy(selector, it) } != null
        lateFrames.reset()
        return super.onInputFormatChanged(formatHolder)
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        super.onPositionReset(positionUs, joining)
        lateFrames.reset()
    }

    override fun onCodecError(codecError: Exception) {
        if (unstated) giveUp(failed = true)
        super.onCodecError(codecError)
    }

    override fun updateDroppedBufferCounters(droppedInputBufferCount: Int, droppedDecoderBufferCount: Int) {
        super.updateDroppedBufferCounters(droppedInputBufferCount, droppedDecoderBufferCount)
        val dropped = droppedInputBufferCount + droppedDecoderBufferCount
        if (unstated && lateFrames.add(dropped, SystemClock.elapsedRealtime(), played?.frameRate ?: 0f)) {
            giveUp(failed = false)
            // the tracks are chosen again, without the size that was too much
            onRendererCapabilitiesChanged()
        }
    }

    private fun giveUp(failed: Boolean) {
        val format = played ?: return
        unstated = false
        val decoder = codecInfo?.name ?: unstatedBy(selector, format) ?: return
        Log.w(TAG, "$decoder does not manage ${format.width}x${format.height}, which its performance points leave out")
        UnstatedSizes.refuse(decoder, failed)
    }

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        super.onQueueInputBuffer(buffer)
        if (codecInfo?.mimeType == MimeTypes.VIDEO_H265 && !buffer.isEncrypted) buffer.data?.let(::cutDolbyVisionTail)
    }
}

/**
 * Cuts the Dolby Vision NAL units (62: the RPU, 63: an enhancement layer) off the end of an HEVC
 * access unit (Annex B, position to limit), where the format puts them.
 *
 * An HEVC decoder should pass over them, but Amlogic's finds the RPU and switches HDMI to Dolby
 * Vision for a picture that is HDR10: the whole screen, menus too, turned magenta on a Xiaomi TV
 * Stick 4K. Without them the picture is the HDR10 the base layer is.
 */
internal fun cutDolbyVisionTail(data: ByteBuffer) {
    val start = data.position()
    var i = data.limit() - 5
    // an RPU is a few hundred bytes: no need to read a whole 4K frame that has none
    val stop = maxOf(start, data.limit() - DV_TAIL_MAX)
    while (i >= stop) {
        if (data.get(i + 2).toInt() == 1 && data.get(i + 1).toInt() == 0 && data.get(i).toInt() == 0) {
            val type = (data.get(i + 3).toInt() shr 1) and 0x3f
            // never the whole unit: a decoder gets no empty buffer
            if (type != NAL_DV_RPU && type != NAL_DV_EL || i <= start + 1) return
            data.limit(if (data.get(i - 1).toInt() == 0) i - 1 else i)
            i = data.limit() - 5
        } else {
            i--
        }
    }
}

private const val TAG = "VideoRenderers"
private const val NAL_DV_RPU = 62
private const val NAL_DV_EL = 63
private const val DV_TAIL_MAX = 16 * 1024

/**
 * Dolby Vision with a base layer of its own (profiles 8, 9, 10: HDR10, SDR or HLG under the RPU)
 * goes to the base layer's decoder first and to a Dolby Vision decoder only if none takes it.
 *
 * The base layer (its Dolby Vision data cut, [cutDolbyVisionTail]) shows right on every HDR
 * screen; Dolby Vision over HDMI depends on the stick, its settings and the TV agreeing.
 * Profile 5 has no base layer: unchanged.
 */
@UnstableApi
internal fun baseLayerFirst(format: Format, infos: List<MediaCodecInfo>): List<MediaCodecInfo> {
    if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || dvProfile(format.codecs) !in BASE_LAYER_DV_PROFILES) return infos
    val (dv, base) = infos.partition { it.mimeType == MimeTypes.VIDEO_DOLBY_VISION }
    return base + dv
}

private val BASE_LAYER_DV_PROFILES = setOf(8, 9, 10)

/**
 * The profile of a Dolby Vision codecs string, null if none: `dvhe.08.06` as a stream names it, or
 * `hev1.08.06`, as ExoPlayer names a file's own track with a base layer.
 */
internal fun dvProfile(codecs: String?): Int? =
    codecs?.split(',')?.firstNotNullOfOrNull { c ->
        val parts = c.trim().split('.')
        when (parts[0].lowercase()) {
            in DV_CODECS -> parts.getOrNull(1)?.toIntOrNull()
            // plain HEVC, AVC and AV1 strings (`hvc1.2.4.L153.B0`) never have just two two-digit numbers
            in BASE_LAYER_CODECS ->
                if (parts.size == 3 && parts.drop(1).all { p -> p.length == 2 && p.all(Char::isDigit) }) parts[1].toInt() else null
            else -> null
        }
    }

private val DV_CODECS = setOf("dvhe", "dvh1", "dvav", "dva1", "dav1")
private val BASE_LAYER_CODECS = setOf("hev1", "hvc1", "avc1", "avc3", "av01")

/**
 * For the return to a stream that kept its place while its decoder went with the surface: a new decoder would start at
 * the next key frame of what is not read yet, seconds on, so the player is sought to where it stands: a millisecond
 * before it, as it ignores a seek to the very millisecond it is at. A stream that cannot be sought (no seek index) is
 * left alone: there any seek is a seek to its start.
 */
internal fun Player.seekToWhereItStands() {
    if (!isCurrentMediaItemSeekable) return
    val place = currentPosition
    seekTo(if (place > 0) place - 1 else 1)
}
