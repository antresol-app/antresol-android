package app.antresol.ui.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** What the Now Playing screens say of the audio that did not play, beside the player's own error. */
class AudioNotices {
    /** The server's words for a refusal the listener cannot change («Экранное время»): the playback stopped at it. */
    var refusal: String? by mutableStateOf(null)
        internal set

    /** A track that cannot be played was just passed over; true for a few seconds. */
    var skipped: Boolean by mutableStateOf(false)
        internal set
}

/**
 * What the music and audiobook player of both apps does when an item cannot be played ([Player.Listener.onPlayerError]):
 * - 401: [onUnauthorized] asks the server about the session; the playback stops;
 * - a kid's time is over (403 `screen_time`): it stops, with the server's words in [notices];
 * - a passing failure (the network, 408, 429, 5xx) of a track: the same place is loaded again, [MAX_RETRIES] times (the
 *   player waits between its own attempts inside each);
 * - any other failure of a track: the next one plays; [MAX_FAILED_TRACKS] in a row, or the end of the queue, stop it.
 *
 * An audiobook always stops where it is, and nothing moves on while the listener has paused.
 */
class AudioFailures(
    private val player: Player,
    private val scope: CoroutineScope,
    private val notices: AudioNotices,
    /** The queue is music, not one audiobook. */
    private val isMusic: () -> Boolean,
    private val onUnauthorized: () -> Unit,
) : Player.Listener {
    private var retries = 0
    private var failedTracks = 0
    private var noticeJob: Job? = null

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) played()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (!timeline.isEmpty) return
        played()
        noticeJob?.cancel()
    }

    override fun onPlayerError(error: PlaybackException) {
        val refusal = error.screenTimeRefusal
        when {
            error.isUnauthorized -> onUnauthorized()
            refusal != null -> notices.refusal = refusal
            !isMusic() || !player.playWhenReady -> Unit
            error.isPassing && retries < MAX_RETRIES -> {
                retries++
                // A transcoded stream has no ranges: the seek asks for it from this place.
                player.seekTo(player.currentPosition)
                player.prepare()
            }
            else -> skip()
        }
    }

    private fun skip() {
        retries = 0
        failedTracks++
        val next = player.nextMediaItemIndex
        if (failedTracks >= MAX_FAILED_TRACKS || next == C.INDEX_UNSET || next == player.currentMediaItemIndex) return
        noticeJob?.cancel()
        notices.skipped = true
        noticeJob = scope.launch {
            try {
                delay(SKIPPED_NOTICE_MS)
            } finally {
                // Also when the player closes ([scope] ends, the notices stay), but not when a later notice took over.
                if (noticeJob === coroutineContext.job) notices.skipped = false
            }
        }
        player.seekToNextMediaItem()
        player.prepare()
    }

    /** Something plays, or there is nothing to play any more: the failures before it no longer count. */
    private fun played() {
        retries = 0
        failedTracks = 0
        notices.refusal = null
    }

    companion object {
        const val MAX_RETRIES = 3
        const val MAX_FAILED_TRACKS = 3
        private const val SKIPPED_NOTICE_MS = 5_000L
    }
}

/** Plays, or will as soon as it has loaded: not paused, not ended and not stopped by an error (the player leaves [Player.getPlayWhenReady] set in both). */
val Player.isMeantToPlay: Boolean
    get() = playWhenReady && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED
