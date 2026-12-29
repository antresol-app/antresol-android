package app.antresol.ui.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AdPlaybackState
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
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

/** A transcoded track that was sought streams from its middle; played again after its end, it is the whole track. */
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

    @Test
    fun theDefaultPositionIsTheStartOfTheWholeTrack() {
        val exo = TestExoPlayerBuilder(ApplicationProvider.getApplicationContext()).setMediaSourceFactory(Unseekable()).build()
        val player = TranscodeSeekingPlayer(exo, { 100_000L }) { item, ms -> item.buildUpon().setUri(Uri.parse("$TRACK?t=$ms")).build() }
        try {
            for (again in listOf<Player.() -> Unit>({ seekToDefaultPosition() }, { seekToDefaultPosition(0) })) {
                player.setMediaItems(listOf(MediaItem.Builder().setMediaId("a").setUri(TRACK).build()), 0, 0)
                player.prepare()
                TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_READY)
                player.seekTo(60_000)
                assertEquals("$TRACK?t=60000", exo.currentMediaItem?.localConfiguration?.uri.toString())
                player.play()
                TestPlayerRunHelper.runUntilPlaybackState(exo, Player.STATE_ENDED)
                player.again()
                assertEquals(TRACK, exo.currentMediaItem?.localConfiguration?.uri.toString())
                assertEquals(0, player.currentPosition)
            }
        } finally {
            exo.release()
        }
    }

    private companion object {
        const val TRACK = "http://example.test/track"
    }
}
