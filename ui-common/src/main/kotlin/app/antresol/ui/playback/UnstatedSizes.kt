package app.antresol.ui.playback

import android.media.MediaCodecInfo.VideoCapabilities
import android.media.MediaCodecInfo.VideoCapabilities.PerformancePoint
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The picture sizes a decoder takes by its limits while its performance points say nothing of them.
 *
 * From Android 10 a maker may list the points a decoder is sure to keep up with, and ExoPlayer reads the list as complete:
 * a size no point covers is "too much". Xiaomi's MiTV-AYFR0 names only 1080p for H.264, though its decoder declares
 * 3840x2160 at 30 frames a second, so a film's 2160p track lost to its 1080p one. Here the decoder's own limits count for a
 * size the points leave out altogether. A size they do name keeps the rate they give it.
 *
 * A guess, so it is taken back: a decoder that fails on such a picture or drops its frames is [refuse]d such sizes until the
 * app's process ends.
 */
@UnstableApi
internal object UnstatedSizes {
    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failure = AtomicBoolean()

    /** A decoder may play [format] though ExoPlayer says it is too much. */
    fun allows(info: MediaCodecInfo, format: Format): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !info.hardwareAccelerated || info.name in refused) return false
        if (format.width <= 0 || format.height <= 0 || !info.isFormatFunctionallySupported(format)) return false
        val video = info.capabilities?.videoCapabilities ?: return false
        return allows(video, format.width, format.height, format.frameRate.toDouble())
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    internal fun allows(video: VideoCapabilities, width: Int, height: Int, frameRate: Double): Boolean {
        val points = video.supportedPerformancePoints
        // no list: ExoPlayer went by the limits already
        if (points.isNullOrEmpty()) return false
        if (points.any { it.covers(PerformancePoint(width, height, 1)) }) return false
        // a rate nobody gave: a film's
        val rate = if (frameRate > 0) frameRate else UNKNOWN_RATE
        if (!video.areSizeAndRateSupported(width, height, rate)) return false
        // what was measured on the device, where its maker says it
        val measured = runCatching { video.getAchievableFrameRatesFor(width, height) }.getOrNull() ?: return true
        return measured.upper >= rate
    }

    /**
     * Whether the decoder [name] would be given a film of [width]x[height]: a size its performance points name by the
     * rate they give it, one they leave out by [allows] (and not one it was [refuse]d), else by its limits.
     */
    fun takes(name: String, video: VideoCapabilities, width: Int, height: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return video.isSizeSupported(width, height)
        val points = video.supportedPerformancePoints
        if (points.isNullOrEmpty()) return video.isSizeSupported(width, height)
        if (points.any { it.covers(PerformancePoint(width, height, 1)) }) return points.any { it.covers(PerformancePoint(width, height, FILM_RATE)) }
        return name !in refused && allows(video, width, height, UNKNOWN_RATE)
    }

    /** [decoder] did not manage such a size. [failed]: with an error, not by dropping frames. */
    fun refuse(decoder: String, failed: Boolean) {
        refused += decoder
        if (failed) failure.set(true)
    }

    /** Whether a decoder failed on such a size since the last call: playing again takes a size it is sure of. */
    fun takeFailure(): Boolean = failure.getAndSet(false)

    internal fun forget() {
        refused.clear()
        failure.set(false)
    }

    private const val UNKNOWN_RATE = 30.0

    /** The slowest a film comes: what a named size has to keep up with. */
    private const val FILM_RATE = 24
}

/**
 * Tells a decoder that does not keep up from a short hiccup: in two spans of [SPAN_MS] in a row at least a fifth of the
 * frames were dropped.
 */
internal class LateFrames {
    private var spanStart = -1L
    private var dropped = 0
    private var badSpans = 0

    /** [count] frames more were dropped at [nowMs] of a picture of [frameRate]; true when it is too many. */
    fun add(count: Int, nowMs: Long, frameRate: Float): Boolean {
        if (spanStart < 0 || nowMs - spanStart > 2 * SPAN_MS) {
            // the first ones, or none for a while: a new count
            spanStart = nowMs
            dropped = 0
            badSpans = 0
        }
        dropped += count
        if (nowMs - spanStart < SPAN_MS) return false
        val frames = (if (frameRate > 0) frameRate else 24f) * (nowMs - spanStart) / 1000
        badSpans = if (dropped >= frames * SHARE) badSpans + 1 else 0
        spanStart = nowMs
        dropped = 0
        return badSpans >= 2
    }

    fun reset() {
        spanStart = -1L
    }

    private companion object {
        const val SPAN_MS = 4_000L
        const val SHARE = 0.2f
    }
}
