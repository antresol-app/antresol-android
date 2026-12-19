package app.antresol.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * The design's line icons: 24-unit grid, stroke 1.9, round caps and joins. Tint them with the
 * `Icon` composable of the current Material library (the paths are drawn in black).
 */
object AntresolIcons {
    val Search: ImageVector = lineIcon("Search") {
        // Lens
        moveTo(10.5f, 4f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, 0f, 13f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, 0f, -13f)
        close()
        // Handle
        moveTo(15.3f, 15.3f)
        lineTo(20f, 20f)
    }

    /** A microphone: the capsule, the cup under it and the stem. */
    val Mic: ImageVector = lineIcon("Mic") {
        // Capsule
        moveTo(9f, 6f)
        arcToRelative(3f, 3f, 0f, false, true, 6f, 0f)
        lineTo(15f, 11f)
        arcToRelative(3f, 3f, 0f, false, true, -6f, 0f)
        close()
        // Cup
        moveTo(5.5f, 11f)
        arcToRelative(6.5f, 6.5f, 0f, false, false, 13f, 0f)
        // Stem
        moveTo(12f, 17.5f)
        lineTo(12f, 21f)
    }

    /** The microphone crossed out: it is off (or not allowed). */
    val MicSlash: ImageVector = lineIcon("MicSlash") {
        // Capsule, as in [Mic], with the cup and stem
        moveTo(9f, 6f)
        arcToRelative(3f, 3f, 0f, false, true, 6f, 0f)
        lineTo(15f, 11f)
        arcToRelative(3f, 3f, 0f, false, true, -6f, 0f)
        close()
        moveTo(5.5f, 11f)
        arcToRelative(6.5f, 6.5f, 0f, false, false, 13f, 0f)
        moveTo(12f, 17.5f)
        lineTo(12f, 21f)
        // The slash
        moveTo(4f, 4f)
        lineTo(20f, 20f)
    }

    /** A speaker with two waves, drawn as a line like [Mic] and [Smile]: the sound's balance of the film and the voices. */
    val Sound: ImageVector = lineIcon("Sound") {
        // The speaker
        moveTo(4f, 9.5f)
        lineTo(7.5f, 9.5f)
        lineTo(12f, 5.5f)
        lineTo(12f, 18.5f)
        lineTo(7.5f, 14.5f)
        lineTo(4f, 14.5f)
        close()
        // The two waves
        moveTo(15.5f, 9f)
        arcTo(4.2f, 4.2f, 0f, false, true, 15.5f, 15f)
        moveTo(18f, 6.5f)
        arcTo(7.8f, 7.8f, 0f, false, true, 18f, 17.5f)
    }

    /** A film strip: a frame with the sprocket holes down both sides (the film's end of the balance slider). */
    val Film: ImageVector = lineIcon("Film") {
        // The frame (rounded rectangle, 17 x 14)
        moveTo(5.5f, 5f)
        lineTo(18.5f, 5f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
        lineTo(20.5f, 17f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
        lineTo(5.5f, 19f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        lineTo(3.5f, 7f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
        close()
        // The two rails and the holes
        moveTo(7.5f, 5f)
        lineTo(7.5f, 19f)
        moveTo(16.5f, 5f)
        lineTo(16.5f, 19f)
        moveTo(3.5f, 9.5f)
        lineTo(7.5f, 9.5f)
        moveTo(3.5f, 14.5f)
        lineTo(7.5f, 14.5f)
        moveTo(16.5f, 9.5f)
        lineTo(20.5f, 9.5f)
        moveTo(16.5f, 14.5f)
        lineTo(20.5f, 14.5f)
    }

    /** A head and shoulders with two sound waves beside them: the voices (the voices' end of the balance slider). */
    val Voices: ImageVector = lineIcon("Voices") {
        // The head
        moveTo(9f, 5.3f)
        arcToRelative(3.2f, 3.2f, 0f, true, true, 0f, 6.4f)
        arcToRelative(3.2f, 3.2f, 0f, true, true, 0f, -6.4f)
        close()
        // The shoulders
        moveTo(3.5f, 19f)
        arcToRelative(5.5f, 5.5f, 0f, false, true, 11f, 0f)
        // The waves
        moveTo(17f, 7.5f)
        arcToRelative(3.5f, 3.5f, 0f, false, true, 0f, 5f)
        moveTo(19.6f, 5.2f)
        arcToRelative(7f, 7f, 0f, false, true, 0f, 9.6f)
    }

    /** A smiling face: reactions. */
    val Smile: ImageVector = lineIcon("Smile") {
        moveTo(12f, 3f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, 18f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, -18f)
        close()
        // Mouth
        moveTo(8f, 14f)
        quadTo(12f, 18f, 16f, 14f)
        // Eyes
        moveTo(9f, 9.6f)
        lineTo(9f, 9.7f)
        moveTo(15f, 9.6f)
        lineTo(15f, 9.7f)
    }

    /** Two circles that overlap: watching together. */
    val Together: ImageVector = lineIcon("Together") {
        moveTo(9f, 6f)
        arcToRelative(6f, 6f, 0f, true, true, 0f, 12f)
        arcToRelative(6f, 6f, 0f, true, true, 0f, -12f)
        close()
        moveTo(15f, 6f)
        arcToRelative(6f, 6f, 0f, true, true, 0f, 12f)
        arcToRelative(6f, 6f, 0f, true, true, 0f, -12f)
        close()
    }

    val Info: ImageVector = lineIcon("Info") {
        moveTo(12f, 3f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, 18f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, -18f)
        close()
        moveTo(12f, 11f)
        lineTo(12f, 16.5f)
        moveTo(12f, 7.6f)
        lineTo(12f, 7.7f)
    }

    /** Back to the channel watched before (a hooked arrow). */
    val Recall: ImageVector = lineIcon("Recall") {
        moveTo(9f, 5f)
        lineTo(4.5f, 9.5f)
        lineTo(9f, 14f)
        moveTo(4.5f, 9.5f)
        lineTo(14.5f, 9.5f)
        arcToRelative(5f, 5f, 0f, false, true, 0f, 10f)
        lineTo(11f, 19.5f)
    }

    val ChevronUp: ImageVector = lineIcon("ChevronUp") {
        moveTo(5.5f, 14.5f)
        lineTo(12f, 8f)
        lineTo(18.5f, 14.5f)
    }

    val ChevronDown: ImageVector = lineIcon("ChevronDown") {
        moveTo(5.5f, 9.5f)
        lineTo(12f, 16f)
        lineTo(18.5f, 9.5f)
    }

    val ChevronRight: ImageVector = lineIcon("ChevronRight") {
        moveTo(9.5f, 5.5f)
        lineTo(16f, 12f)
        lineTo(9.5f, 18.5f)
    }

    val Lock: ImageVector = lineIcon("Lock") {
        moveTo(6.5f, 10.5f)
        lineTo(17.5f, 10.5f)
        quadTo(19f, 10.5f, 19f, 12f)
        lineTo(19f, 19f)
        quadTo(19f, 20.5f, 17.5f, 20.5f)
        lineTo(6.5f, 20.5f)
        quadTo(5f, 20.5f, 5f, 19f)
        lineTo(5f, 12f)
        quadTo(5f, 10.5f, 6.5f, 10.5f)
        close()
        moveTo(8f, 10.5f)
        lineTo(8f, 7.5f)
        arcToRelative(4f, 4f, 0f, false, true, 8f, 0f)
        lineTo(16f, 10.5f)
    }

    val Server: ImageVector = lineIcon("Server") {
        moveTo(5f, 4.5f)
        lineTo(19f, 4.5f)
        lineTo(19f, 10.5f)
        lineTo(5f, 10.5f)
        close()
        moveTo(5f, 13.5f)
        lineTo(19f, 13.5f)
        lineTo(19f, 19.5f)
        lineTo(5f, 19.5f)
        close()
        moveTo(8f, 7.5f)
        lineTo(8.1f, 7.5f)
        moveTo(8f, 16.5f)
        lineTo(8.1f, 16.5f)
    }

    val SignOut: ImageVector = lineIcon("SignOut") {
        moveTo(14f, 4.5f)
        lineTo(6.5f, 4.5f)
        quadTo(5f, 4.5f, 5f, 6f)
        lineTo(5f, 18f)
        quadTo(5f, 19.5f, 6.5f, 19.5f)
        lineTo(14f, 19.5f)
        moveTo(10f, 12f)
        lineTo(20f, 12f)
        moveTo(16.5f, 8.5f)
        lineTo(20f, 12f)
        lineTo(16.5f, 15.5f)
    }

    /** A gear: six teeth round a hub (Settings). */
    val Settings: ImageVector = lineIcon("Settings") {
        // The hub
        moveTo(12f, 9.4f)
        arcToRelative(2.6f, 2.6f, 0f, true, true, 0f, 5.2f)
        arcToRelative(2.6f, 2.6f, 0f, true, true, 0f, -5.2f)
        close()
        // The rim: per tooth a flat top on the outer radius, flanks down to the root radius, and the root to the next tooth.
        for (tooth in 0 until GEAR_TEETH) {
            val centre = tooth * 360.0 / GEAR_TEETH
            val points = listOf(
                (centre - GEAR_ROOT_HALF_DEG) to GEAR_ROOT,
                (centre - GEAR_TIP_HALF_DEG) to GEAR_TIP,
                (centre + GEAR_TIP_HALF_DEG) to GEAR_TIP,
                (centre + GEAR_ROOT_HALF_DEG) to GEAR_ROOT,
            )
            points.forEachIndexed { index, (degrees, radius) ->
                val x = 12f + radius * cos(Math.toRadians(degrees)).toFloat()
                val y = 12f + radius * sin(Math.toRadians(degrees)).toFloat()
                if (tooth == 0 && index == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        close()
    }

    private const val GEAR_TEETH = 6
    private const val GEAR_ROOT = 6.8f
    private const val GEAR_TIP = 9.6f
    private const val GEAR_ROOT_HALF_DEG = 16.0
    private const val GEAR_TIP_HALF_DEG = 11.0

    val SwitchProfile: ImageVector = lineIcon("SwitchProfile") {
        moveTo(12f, 4f)
        arcToRelative(3.8f, 3.8f, 0f, true, true, 0f, 7.6f)
        arcToRelative(3.8f, 3.8f, 0f, true, true, 0f, -7.6f)
        close()
        moveTo(4.8f, 20f)
        quadTo(5.5f, 14.5f, 12f, 14.5f)
        quadTo(18.5f, 14.5f, 19.2f, 20f)
    }

    /** Two profiles side by side: the family (the player's «Семья» menu). */
    val People: ImageVector = lineIcon("People") {
        moveTo(9.4f, 5.2f)
        arcToRelative(3.3f, 3.3f, 0f, true, true, 0f, 6.6f)
        arcToRelative(3.3f, 3.3f, 0f, true, true, 0f, -6.6f)
        close()
        moveTo(3.2f, 19.6f)
        quadTo(3.8f, 14.6f, 9.4f, 14.6f)
        quadTo(15f, 14.6f, 15.6f, 19.6f)
        moveTo(15.6f, 5.7f)
        arcToRelative(2.9f, 2.9f, 0f, true, true, 0f, 5.8f)
        moveTo(17.4f, 14.7f)
        quadTo(20.3f, 15f, 20.8f, 19.6f)
    }

    /** Filled play triangle with rounded corners (the white "Play" pill). */
    val Play: ImageVector = ImageVector.Builder("Play", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(7.5f, 5.2f)
            lineTo(18.5f, 12f)
            lineTo(7.5f, 18.8f)
            close()
        }
    }.build()

    /** Two filled bars with rounded corners, the counterpart of [Play]. */
    val Pause: ImageVector = ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(7f, 5.5f)
            lineTo(9.8f, 5.5f)
            lineTo(9.8f, 18.5f)
            lineTo(7f, 18.5f)
            close()
            moveTo(14.2f, 5.5f)
            lineTo(17f, 5.5f)
            lineTo(17f, 18.5f)
            lineTo(14.2f, 18.5f)
            close()
        }
    }.build()

    val Plus: ImageVector = lineIcon("Plus") {
        moveTo(12f, 5f)
        lineTo(12f, 19f)
        moveTo(5f, 12f)
        lineTo(19f, 12f)
    }

    val Check: ImageVector = lineIcon("Check") {
        moveTo(5f, 12.5f)
        lineTo(10f, 17.5f)
        lineTo(19f, 7f)
    }

    /** A circle with a check mark: "watched". */
    val CheckCircle: ImageVector = lineIcon("CheckCircle") {
        moveTo(12f, 3f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, 18f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, -18f)
        close()
        moveTo(8f, 12.3f)
        lineTo(10.8f, 15f)
        lineTo(16f, 9.3f)
    }

    /** A paper plane: «ask a parent». */
    val Send: ImageVector = lineIcon("Send") {
        moveTo(20.5f, 3.5f)
        lineTo(10.5f, 13.5f)
        moveTo(20.5f, 3.5f)
        lineTo(14f, 20.5f)
        lineTo(10.5f, 13.5f)
        lineTo(3.5f, 10f)
        close()
    }

    /** A clock: a request that waits for an answer. */
    val Clock: ImageVector = lineIcon("Clock") {
        moveTo(12f, 3f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, 18f)
        arcToRelative(9f, 9f, 0f, true, true, 0f, -18f)
        close()
        moveTo(12f, 7.5f)
        lineTo(12f, 12f)
        lineTo(15.5f, 14f)
    }

    /** An open eye: "watched" on cards. */
    val Eye: ImageVector = lineIcon("Eye") {
        moveTo(2.5f, 12f)
        quadTo(7f, 5f, 12f, 5f)
        quadTo(17f, 5f, 21.5f, 12f)
        quadTo(17f, 19f, 12f, 19f)
        quadTo(7f, 19f, 2.5f, 12f)
        close()
        moveTo(12f, 9f)
        arcToRelative(3f, 3f, 0f, true, true, 0f, 6f)
        arcToRelative(3f, 3f, 0f, true, true, 0f, -6f)
        close()
    }

    /** A YouTube-style play badge for trailers: a rounded rectangle with a play triangle. */
    val Trailer: ImageVector = lineIcon("Trailer") {
        moveTo(6f, 5.5f)
        lineTo(18f, 5.5f)
        quadTo(21.5f, 5.5f, 21.5f, 9f)
        lineTo(21.5f, 15f)
        quadTo(21.5f, 18.5f, 18f, 18.5f)
        lineTo(6f, 18.5f)
        quadTo(2.5f, 18.5f, 2.5f, 15f)
        lineTo(2.5f, 9f)
        quadTo(2.5f, 5.5f, 6f, 5.5f)
        close()
        moveTo(10f, 9.2f)
        lineTo(15f, 12f)
        lineTo(10f, 14.8f)
        close()
    }

    /** Speech bubble: audio track. */
    val Audio: ImageVector = lineIcon("Audio") {
        moveTo(5.5f, 5f)
        lineTo(18.5f, 5f)
        quadTo(20f, 5f, 20f, 6.5f)
        lineTo(20f, 14.5f)
        quadTo(20f, 16f, 18.5f, 16f)
        lineTo(10f, 16f)
        lineTo(6f, 19.5f)
        lineTo(6f, 16f)
        lineTo(5.5f, 16f)
        quadTo(4f, 16f, 4f, 14.5f)
        lineTo(4f, 6.5f)
        quadTo(4f, 5f, 5.5f, 5f)
        close()
    }

    /** A speaker with two waves: the audio languages of a badge (the web's «speaker»). */
    val Speaker: ImageVector = ImageVector.Builder("Speaker", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(4f, 9.5f)
            lineTo(7.2f, 9.5f)
            lineTo(12f, 5.5f)
            lineTo(12f, 18.5f)
            lineTo(7.2f, 14.5f)
            lineTo(4f, 14.5f)
            close()
        }
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(15.5f, 9f)
            arcTo(4.2f, 4.2f, 0f, false, true, 15.5f, 15f)
            moveTo(18f, 6.5f)
            arcTo(7.8f, 7.8f, 0f, false, true, 18f, 17.5f)
        }
    }.build()

    /** A screen with two caption lines: subtitles. */
    val Subtitles: ImageVector = lineIcon("Subtitles") {
        moveTo(5f, 5f)
        lineTo(19f, 5f)
        quadTo(21f, 5f, 21f, 7f)
        lineTo(21f, 17f)
        quadTo(21f, 19f, 19f, 19f)
        lineTo(5f, 19f)
        quadTo(3f, 19f, 3f, 17f)
        lineTo(3f, 7f)
        quadTo(3f, 5f, 5f, 5f)
        close()
        moveTo(6.5f, 12.5f)
        lineTo(10.5f, 12.5f)
        moveTo(13f, 12.5f)
        lineTo(17.5f, 12.5f)
        moveTo(6.5f, 15.5f)
        lineTo(14f, 15.5f)
    }

    /** Three sliders: quality settings. */
    val Sliders: ImageVector = lineIcon("Sliders") {
        moveTo(4f, 7f)
        lineTo(20f, 7f)
        moveTo(4f, 12f)
        lineTo(20f, 12f)
        moveTo(4f, 17f)
        lineTo(20f, 17f)
        moveTo(9f, 5f)
        lineTo(9f, 9f)
        moveTo(15f, 10f)
        lineTo(15f, 14f)
        moveTo(7f, 15f)
        lineTo(7f, 19f)
    }

    /** Play-and-bar: next episode. */
    val SkipNext: ImageVector = lineIcon("SkipNext") {
        moveTo(6f, 6f)
        lineTo(15f, 12f)
        lineTo(6f, 18f)
        close()
        moveTo(18f, 6f)
        lineTo(18f, 18f)
    }

    /** Two chevrons: skip ahead (the recap, intro or credits; «Пропускать сам»). */
    val SkipAhead: ImageVector = lineIcon("SkipAhead") {
        moveTo(5f, 6f)
        lineTo(11f, 12f)
        lineTo(5f, 18f)
        moveTo(12f, 6f)
        lineTo(18f, 12f)
        lineTo(12f, 18f)
    }

    /** Circular arrow: play from the beginning. */
    val Restart: ImageVector = lineIcon("Restart") {
        moveTo(5.6f, 9f)
        arcTo(7.5f, 7.5f, 0f, true, true, 4.5f, 12.5f)
        moveTo(5.2f, 4.8f)
        lineTo(5.6f, 9f)
        lineTo(9.8f, 8.6f)
    }

    /** A television: the placeholder of a programme without a picture, and the «ТВ» tab. */
    val Tv: ImageVector = lineIcon("Tv") {
        moveTo(5f, 5f)
        lineTo(19f, 5f)
        quadTo(21f, 5f, 21f, 7f)
        lineTo(21f, 14.5f)
        quadTo(21f, 16.5f, 19f, 16.5f)
        lineTo(5f, 16.5f)
        quadTo(3f, 16.5f, 3f, 14.5f)
        lineTo(3f, 7f)
        quadTo(3f, 5f, 5f, 5f)
        close()
        moveTo(8.5f, 20f)
        lineTo(15.5f, 20f)
    }

    /**
     * «Continue on TV» (icon A): a screen `2.5,4 19×13 r2`, its stand `M8 21h8`, and an arrow into it
     * `M9 10.5h6 M12.5 8l2.5 2.5-2.5 2.5`. Stroke 1.8, as the spec draws it.
     */
    val SendToTv: ImageVector = ImageVector.Builder("SendToTv", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Screen
            moveTo(4.5f, 4f)
            lineTo(19.5f, 4f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
            lineTo(21.5f, 15f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
            lineTo(4.5f, 17f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
            lineTo(2.5f, 6f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
            close()
            // Stand
            moveTo(8f, 21f)
            lineTo(16f, 21f)
            // Arrow
            moveTo(9f, 10.5f)
            lineTo(15f, 10.5f)
            moveTo(12.5f, 8f)
            lineTo(15f, 10.5f)
            lineTo(12.5f, 13f)
        }
    }.build()

    /** A phone: «Sign in with your phone» on the TV. */
    val Phone: ImageVector = lineIcon("Phone") {
        moveTo(8.5f, 3f)
        lineTo(15.5f, 3f)
        quadTo(17.5f, 3f, 17.5f, 5f)
        lineTo(17.5f, 19f)
        quadTo(17.5f, 21f, 15.5f, 21f)
        lineTo(8.5f, 21f)
        quadTo(6.5f, 21f, 6.5f, 19f)
        lineTo(6.5f, 5f)
        quadTo(6.5f, 3f, 8.5f, 3f)
        close()
        moveTo(11f, 18f)
        lineTo(13f, 18f)
    }

    /** A QR code: «Sign in a TV» on the phone (scan the TV's code). */
    val QrCode: ImageVector = lineIcon("QrCode") {
        // Three finder squares
        moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
        moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
        // Data modules
        moveTo(14f, 14f); lineTo(16.5f, 14f)
        moveTo(19.5f, 14f); lineTo(20f, 14f)
        moveTo(14f, 17f); lineTo(14f, 20f)
        moveTo(17f, 17f); lineTo(20f, 17f)
        moveTo(17f, 20f); lineTo(20f, 20f)
    }

    /** A list of rows: the channel list. */
    val List: ImageVector = lineIcon("List") {
        moveTo(8f, 6f)
        lineTo(20f, 6f)
        moveTo(8f, 12f)
        lineTo(20f, 12f)
        moveTo(8f, 18f)
        lineTo(20f, 18f)
        moveTo(4f, 6f)
        lineTo(4.1f, 6f)
        moveTo(4f, 12f)
        lineTo(4.1f, 12f)
        moveTo(4f, 18f)
        lineTo(4.1f, 18f)
    }

    val Star: ImageVector = lineIcon("Star") { star() }

    val StarFilled: ImageVector = ImageVector.Builder("StarFilled", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = SolidColor(Color.Black),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = { star() },
        )
    }.build()

    private fun PathBuilder.star() {
        moveTo(12f, 3.6f)
        lineTo(14.29f, 9.44f)
        lineTo(20.56f, 9.82f)
        lineTo(15.71f, 13.81f)
        lineTo(17.29f, 19.88f)
        lineTo(12f, 16.5f)
        lineTo(6.71f, 19.88f)
        lineTo(8.29f, 13.81f)
        lineTo(3.44f, 9.82f)
        lineTo(9.71f, 9.44f)
        close()
    }

    private fun lineIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()
}
