package app.antresol.ui.playback

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A live channel starts on about a second of media (two after a stall); a film keeps ExoPlayer's 2.5 s. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveStartBufferTest {
    private fun starts(live: Boolean, bufferedMs: Long, rebuffering: Boolean = false): Boolean {
        val control = videoLoadControl(ApplicationProvider.getApplicationContext(), live)
        // Without it the byte target is zero, which counts as a full buffer whatever its length.
        control.onPrepared(PlayerId.UNSET)
        return control.shouldStartPlayback(
            LoadControl.Parameters(
                PlayerId.UNSET, Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID,
                0, bufferedMs * 1_000, 1f, true, rebuffering, C.TIME_UNSET,
            ),
        )
    }

    @Test
    fun liveStartsSooner() {
        assertTrue(starts(live = true, bufferedMs = 1_100))
        assertFalse(starts(live = false, bufferedMs = 1_100))
        assertFalse(starts(live = true, bufferedMs = 1_100, rebuffering = true))
        assertTrue(starts(live = true, bufferedMs = 2_100, rebuffering = true))
        assertFalse(starts(live = false, bufferedMs = 2_100))
    }
}
