package app.antresol.tv.ui.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import app.antresol.ui.playback.VideoPlayerViewModel
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

private val sessions = AtomicInteger()

/**
 * The media session of the film player while its screen is up: the system's transport controls, a phone's remote and voice
 * commands reach it. Positions are the file's and seeking goes through the view model (a transcoded stream is restarted for a
 * place before its start); «next» is the next episode.
 */
@Composable
internal fun FilmMediaSession(viewModel: VideoPlayerViewModel) {
    val context = LocalContext.current
    val player = remember(viewModel) { FilmSessionPlayer(viewModel) }
    DisposableEffect(player) {
        val session = buildFilmSession(context, player)
        onDispose { session.release() }
    }
    LaunchedEffect(player) {
        snapshotFlow { Triple(viewModel.item, viewModel.nextEpisode != null, viewModel.canSeek) }.collect { player.changed() }
    }
}

internal fun buildFilmSession(context: Context, player: Player): MediaSession =
    MediaSession.Builder(context, player)
        // A unique id: the previous player's session may not be released yet, and music and live TV have their own.
        .setId("antresol-film-${sessions.incrementAndGet()}")
        .build()

/** The film's player as the system sees it (see [FilmMediaSession]). */
@androidx.annotation.OptIn(UnstableApi::class)
internal class FilmSessionPlayer(private val viewModel: VideoPlayerViewModel) : ForwardingPlayer(viewModel.player) {
    private val listeners = CopyOnWriteArraySet<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        listeners += listener
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners -= listener
        super.removeListener(listener)
    }

    /** The title, the next episode or seeking changed without the player having anything to say about it. */
    fun changed() {
        val commands = availableCommands
        val metadata = mediaMetadata
        listeners.forEach {
            it.onAvailableCommandsChanged(commands)
            it.onMediaMetadataChanged(metadata)
        }
    }

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands().buildUpon().removeAll(*OWN_COMMANDS)
        if (viewModel.canSeek) commands.addAll(*SEEKS)
        if (viewModel.nextEpisode != null) commands.addAll(*NEXT)
        return commands.build()
    }

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

    override fun getMediaMetadata(): MediaMetadata {
        val item = viewModel.item ?: return MediaMetadata.EMPTY
        return MediaMetadata.Builder().setTitle(item.title).setArtist(item.subtitle.ifBlank { null }).build()
    }

    override fun getCurrentPosition(): Long = viewModel.positionNowMs()

    override fun getContentPosition(): Long = currentPosition

    override fun getBufferedPosition(): Long = maxOf(viewModel.bufferedMs, currentPosition)

    override fun getContentBufferedPosition(): Long = bufferedPosition

    override fun getDuration(): Long = viewModel.durationMs.takeIf { it > 0 } ?: C.TIME_UNSET

    override fun getContentDuration(): Long = duration

    override fun seekTo(positionMs: Long) = viewModel.seekTo(positionMs)

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = viewModel.seekTo(positionMs)

    override fun seekBack() = viewModel.seekBy(-VideoPlayerViewModel.SEEK_STEP_MS)

    override fun seekForward() = viewModel.seekBy(VideoPlayerViewModel.SEEK_STEP_MS)

    override fun seekToNext() = viewModel.playNext()

    override fun seekToNextMediaItem() = viewModel.playNext()

    private companion object {
        val SEEKS = intArrayOf(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD)
        val NEXT = intArrayOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)

        /** What the film's session decides itself, or never offers (there is one video, chosen in the app). */
        val OWN_COMMANDS = SEEKS + NEXT + intArrayOf(
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_SET_SHUFFLE_MODE,
            Player.COMMAND_CHANGE_MEDIA_ITEMS,
            Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_SET_PLAYLIST_METADATA,
        )
    }
}
