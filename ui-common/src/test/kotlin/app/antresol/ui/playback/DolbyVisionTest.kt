package app.antresol.ui.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** «Dolby Vision» is off until chosen, and counts only on a screen that takes it. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DolbyVisionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun screen(vararg hdr: Int) {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        shadowOf(display).setDisplayHdrCapabilities(display.displayId, 1000f, 400f, 0f, *hdr)
    }

    @Test
    fun offUntilChosen() {
        screen(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION, Display.HdrCapabilities.HDR_TYPE_HDR10)
        assertFalse(DolbyVision.plays(context))
        DolbyVision.setEnabled(context, true)
        assertTrue(DolbyVision.plays(context))
    }

    @Test
    fun aScreenWithoutItKeepsHdr10() {
        screen(Display.HdrCapabilities.HDR_TYPE_HDR10)
        DolbyVision.setEnabled(context, true)
        assertFalse(DolbyVision.plays(context))
        assertFalse(DolbyVision.available(context))
    }
}
