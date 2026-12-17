package app.antresol.ui.together

import androidx.media3.common.Player
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.PlayerWatcher
import app.antresol.ui.playback.VideoPlayerViewModel
import kotlin.math.roundToLong

/**
 * A watch-together session's hands on the phone's video player: what the session does to it ([TogetherPlayer]) goes
 * through the view model (a seek before the start of a restarted stream reopens it, as any seek does; positions are
 * the file's, absolute), and what the viewer does to it ([PlayerWatcher]) goes the other way, to [model]. The session's
 * own commands are not told back to it.
 */
class VideoTogetherPlayer(
    private val viewModel: VideoPlayerViewModel,
    /**
     * The viewer's own volume of the film, 0..1, which the ducking multiplies (the phone's is the system's volume, which
     * is not the player's: 1.0).
     */
    private val userVolume: () -> Double = { 1.0 },
) : TogetherPlayer, PlayerWatcher {
    /** The session to tell what the viewer does; set once it exists. */
    var model: TogetherModel? = null

    /** The player's window is a picture-in-picture one (the activity knows; the view model does not). */
    var inPictureInPicture: Boolean = false

    private val exo: Player get() = viewModel.player

    /** The title whose first frame has been shown (0: none yet). */
    private var shownFor = 0L

    override val itemId: Long get() = viewModel.item?.id ?: 0L

    override fun positionSec(): Double = viewModel.positionNowMs() / 1000.0

    override fun durationSec(): Double = viewModel.durationNowMs() / 1000.0

    override fun paused(): Boolean = !exo.playWhenReady

    /** The first frame of this title has not been shown: loading it, or its stream has not come up yet. */
    override fun loading(): Boolean {
        val phase = viewModel.phase
        if (phase == PlayerPhase.Loading) shownFor = 0L
        val id = itemId
        if (id == 0L) return true
        if (shownFor == id) return false
        val shown = phase == PlayerPhase.Playing && viewModel.source != null && !viewModel.isSeeking &&
            exo.playbackState == Player.STATE_READY
        if (shown) shownFor = id
        return !shown
    }

    /** The stream waits for data, or a seek or the start of another stream is under way. */
    override fun buffering(): Boolean = viewModel.isBuffering || viewModel.isSeeking

    override fun ended(): Boolean = viewModel.isEnded

    override fun away(): TogetherAway = when {
        viewModel.isInBackground -> TogetherAway.Background
        inPictureInPicture -> TogetherAway.PictureInPicture
        else -> TogetherAway.None
    }

    /** Held by something of its own: a question, an error, the countdown to the next episode, the app away. */
    override fun blocked(): Boolean {
        val phase = viewModel.phase
        return (phase != PlayerPhase.Playing && phase != PlayerPhase.Loading) || viewModel.isInBackground
    }

    override fun play() {
        if (exo.playbackState == Player.STATE_ENDED) return
        viewModel.silently { exo.playWhenReady = true }
    }

    override fun pause() {
        viewModel.silently { exo.playWhenReady = false }
    }

    override fun seek(toSec: Double) {
        viewModel.silently { viewModel.seekTo((toSec * 1000).roundToLong()) }
    }

    override fun rate(): Double = exo.playbackParameters.speed.toDouble()

    override fun setRate(rate: Double) {
        exo.setPlaybackSpeed(rate.toFloat())
    }

    override fun setGain(gain: Double) {
        exo.volume = (gain * userVolume()).coerceIn(0.0, 1.0).toFloat()
    }

    override fun goToItem(itemId: Long) {
        viewModel.playItemTogether(itemId)
    }

    override fun onPlayWhenReady(play: Boolean) {
        model?.transport(if (play) TogetherTransport.Play else TogetherTransport.Pause)
    }

    override fun onSeek(toMs: Long) {
        model?.transport(TogetherTransport.Seek(toMs / 1000.0))
    }

    override fun onNextItem(itemId: Long): Boolean {
        val session = model ?: return false
        session.announceItem(itemId)
        return true
    }
}
