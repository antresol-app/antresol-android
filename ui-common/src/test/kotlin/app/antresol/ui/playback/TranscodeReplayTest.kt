package app.antresol.ui.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AdPlaybackState
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.test.utils.FakeMediaSource
import androidx.media3.test.utils.FakeMediaSourceFactory
import androidx.media3.test.utils.FakeTimeline
import androidx.media3.test.utils.FakeTimeline.TimelineWindowDefinition
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A transcoded track that was sought streams from its middle, however often it is asked for again; played again after its end, it is the whole track. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(UnstableApi::class)
class TranscodeReplayTest {
    /** Streams without ranges, as the server's transcodes are. */
    private class Unseekable(private val fakes: MediaSource.Factory = FakeMediaSourceFactory()) : MediaSource.Factory by fakes {
        override fun createMediaSource(mediaItem: MediaItem): MediaSource = FakeMediaSource(
            FakeTimeline(TimelineWindowDefinition(1, 0, false, false, false, false, 100_000_000L, 0L, 0L, listOf(AdPlaybackState.NONE), mediaItem)),
        )
    }

    private fun withPlayer(block: (ExoPlayer, TranscodeSeekingPlayer) -> Unit) {
        val exo = TestExoPlayerBuilder(ApplicationProvider.getApplicationContext()).setMediaSourceFactory(Unseekable()).build()
        try {
            block(exo, TranscodeSeekingPlayer(exo, { 100_000L }) { item, ms -> item.buildUpon().setUri(Uri.parse("$TRACK?t=$ms")).build() })
        } finally {
            exo.release()
        }
    }

    private val ExoPlayer.uri: String get() = currentMediaItem?.localConfiguration?.uri.toString()

    /** What each retry after a failure does while the server is away. */
    @Test
    fun theSamePlaceAskedForAgainBeforeItsStreamCameStaysTheSame() = withPlayer { exo, player ->
        player.setMediaItems(listOf(MediaItem.Builder().setMediaId("a").setUri(TRACK).build()), 0, 0)
        player.prepare()
        TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_READY)
        player.seekTo(20_000)
        player.stop()
        repeat(4) {
            player.seekTo(player.currentPosition)
            assertEquals(20_000, player.currentPosition)
            assertEquals("$TRACK?t=20000", exo.uri)
        }
        player.prepare()
        TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_READY)
        assertEquals(20_000, player.currentPosition)
        assertEquals("$TRACK?t=20000", exo.uri)
    }

    @Test
    fun aSeekWhileTheStreamLoadsReplacesTheStartAskedForBefore() = withPlayer { exo, player ->
        player.setMediaItems(listOf(MediaItem.Builder().setMediaId("a").setUri(TRACK).build()), 0, 20_000)
        player.prepare()
        TestPlayerRunHelper.runUntilTimelineChanged(exo)
        player.seekTo(60_000)
        TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_READY)
        assertEquals("$TRACK?t=60000", exo.uri)
        assertEquals(60_000, player.currentPosition)
    }

    @Test
    fun theDefaultPositionIsTheStartOfTheWholeTrack() = withPlayer { exo, player ->
        for (again in listOf<Player.() -> Unit>({ seekToDefaultPosition() }, { seekToDefaultPosition(0) })) {
            player.setMediaItems(listOf(MediaItem.Builder().setMediaId("a").setUri(TRACK).build()), 0, 0)
            player.prepare()
            TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_READY)
            player.seekTo(60_000)
            assertEquals("$TRACK?t=60000", exo.uri)
            player.play()
            TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_ENDED)
            player.again()
            assertEquals(TRACK, exo.uri)
            assertEquals(0, player.currentPosition)
        }
    }

    private companion object {
        const val TRACK = "http://example.test/track"
    }
}
