package app.antresol.ui.together

/**
 * What a watch-together session does to the local video, and what it reads of it ([TogetherModel] knows the player
 * only through this). The phone's own is [VideoTogetherPlayer].
 */
interface TogetherPlayer {
    /** The title now playing (library item id); 0 while none is loaded. */
    val itemId: Long

    /** Seconds on the whole title, as exactly as the player knows (a seek in flight counts as done). */
    fun positionSec(): Double

    /** Seconds in the whole title; 0 until it is known. */
    fun durationSec(): Double

    /** The video is not playing (it is held, or the viewer paused it). */
    fun paused(): Boolean

    /** The player has not shown its first frame of this title yet (loading it). Not a stall. */
    fun loading(): Boolean

    /** The video waits for data after its first frame (a seek that restarts the stream, a slow source). */
    fun buffering(): Boolean

    /** The title has played to its end here. */
    fun ended(): Boolean

    /** Where the app is: in front, in a picture-in-picture window, or away (another app, the lock screen). */
    fun away(): TogetherAway

    /** The player is stopped by something of its own (a question, an error, the next episode's countdown, the app away): leave it be. */
    fun blocked(): Boolean

    fun play()

    fun pause()

    /** A seek that is not the viewer's: the session must not hear of it as a change. */
    fun seek(toSec: Double)

    /** The speed the player has now (a new media source puts it back to 1.0). */
    fun rate(): Double

    /** 1.0, or 0.95 / 1.05 while the video catches up. */
    fun setRate(rate: Double)

    /** The film's gain from the ducking (1.0 = as the viewer set it). */
    fun setGain(gain: Double)

    /** Another title is on (the next episode): go to it. */
    fun goToItem(itemId: Long)
}

/** Where the app is while a session runs ([TogetherPlayer.away]). */
enum class TogetherAway { None, PictureInPicture, Background }

/** What the viewer did in the player. */
sealed interface TogetherTransport {
    data object Play : TogetherTransport

    data object Pause : TogetherTransport

    /** A seek to [toSec] seconds on the whole title. */
    data class Seek(val toSec: Double) : TogetherTransport
}
