package app.antresol.core.playback

import app.antresol.core.model.PlayRequest
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.model.Quality

/**
 * «Экономия трафика»: a switch of this device (never the profile's, never sent to the server) for a slow
 * connection. While it is on, the video asks the server for 480p at about 2 Mbit/s whatever the quality
 * setting says: the server already transcodes to such a preset (`quality` of `/api/play`, `q` of a live
 * channel), so only what the app asks for changes. The saved quality stays and applies again when the
 * switch goes off.
 *
 * Every function takes the state as [on], read by the caller when it sends, so a switch needs no restart.
 * [app.antresol.core.api.AntresolClient] applies them to every request that carries a quality or a cap.
 */
object DataSaver {
    /** The one quality the saver plays at: 480p, the server's preset of about 2 Mbit/s. */
    const val QUALITY = Quality.P480

    /** The tallest picture the saver asks for, in `maxHeight` of the caps and of a way's request. */
    const val MAX_HEIGHT = 480

    /** The highest bitrate the saver asks for (bits per second), in `maxBitrate` of the caps. */
    const val MAX_BITRATE = 2_000_000L

    /** The quality to ask the server for: [selected], but 480p whatever it is (auto, original, 1080p, 720p) while [on]. */
    fun quality(selected: String, on: Boolean): String = if (on) QUALITY else selected

    /** The picture height to report: at most [MAX_HEIGHT] while [on]; a lower [height] stays, none (no limit) becomes the cap. */
    fun maxHeight(height: Int?, on: Boolean): Int? =
        if (on) minOf(height?.takeIf { it > 0 } ?: MAX_HEIGHT, MAX_HEIGHT) else height

    /** The caps to report: with the saver on, at most 480p and 2 Mbit/s (a lower cap of the device's own stays). */
    fun caps(caps: PlaybackCaps, on: Boolean): PlaybackCaps {
        if (!on) return caps
        return caps.copy(
            maxHeight = maxHeight(caps.maxHeight, on = true),
            maxBitrate = minOf(caps.maxBitrate?.takeIf { it > 0 } ?: MAX_BITRATE, MAX_BITRATE),
        )
    }

    /** The play request to send: the quality and the caps of [request] under the saver ([request] itself while it is off). */
    fun request(request: PlayRequest, on: Boolean): PlayRequest {
        if (!on) return request
        return request.copy(quality = QUALITY, caps = caps(request.caps, on = true))
    }
}
