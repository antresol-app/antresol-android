package app.antresol.tv.ui.channels

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Channel
import app.antresol.core.model.ChannelEpg
import app.antresol.core.model.ChannelList
import app.antresol.tv.AntresolTvTheme
import app.antresol.ui.channels.ChannelsApi
import app.antresol.ui.channels.ChannelsViewModel
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The remote held or pressed fast on the «ТВ» list: every press counts and the focused row stays in the panel. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class ChannelKeysTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val channels = (1..100).map { Channel(id = it.toLong(), number = it, name = "Channel $it") }

    private val api = object : ChannelsApi {
        override suspend fun channels() = ChannelList(channels, lastChannel = 1)
        override suspend fun setFavorite(channelId: Long, favorite: Boolean) = Unit
        override suspend fun epg(fromIso: String, hours: Int) = ChannelEpg()
    }

    private val rows get() = hasClickAction() and hasContentDescription(" · ", substring = true)

    private fun show() {
        val viewModel = ChannelsViewModel(api)
        compose.setContent {
            AntresolTvTheme {
                ChannelsScreen(viewModel, onWatch = { _, _ -> }, onScrolledToTop = {}, canTakeFocus = { true })
            }
        }
        compose.waitUntil(15_000) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.onAllNodes(isFocused() and rows).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    private fun send(action: Int, code: Int, repeat: Int) {
        val now = SystemClock.uptimeMillis()
        compose.activity.dispatchKeyEvent(KeyEvent(now, now, action, code, repeat))
    }

    private fun press(code: Int) = compose.runOnUiThread {
        send(KeyEvent.ACTION_DOWN, code, 0)
        send(KeyEvent.ACTION_UP, code, 0)
    }

    private fun focusedNumber(): Int? = compose.onAllNodes(isFocused() and rows).fetchSemanticsNodes().singleOrNull()
        ?.config?.getOrNull(SemanticsProperties.ContentDescription)?.first()?.substringBefore(" ")?.toInt()

    private fun assertFocusedInPanel(step: String) {
        val panel = compose.onNodeWithTag("tv/channel-list").fetchSemanticsNode().boundsInRoot
        val row = compose.onAllNodes(isFocused() and rows).fetchSemanticsNodes().singleOrNull()
        assertTrue("$step: no focused row", row != null)
        val bounds = row!!.boundsInRoot
        assertTrue("$step: the focused row $bounds is not whole in $panel", bounds.top >= panel.top && bounds.bottom <= panel.bottom + 1f && bounds.height > 99f)
    }

    /** Presses [apartMs] of frames apart, the clock driven by hand (an animation is still running at the next one). */
    private fun hurried(code: Int, times: Int, apartMs: Long) {
        compose.mainClock.autoAdvance = false
        repeat(times) {
            press(code)
            if (apartMs > 0) compose.mainClock.advanceTimeBy(apartMs)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun fastPressesAtTheEdgeAllCount() {
        show()
        hurried(KeyEvent.KEYCODE_DPAD_DOWN, times = 12, apartMs = 500)
        assertEquals(13, focusedNumber())
        // Past the edge now: presses that come while the list is still scrolling.
        hurried(KeyEvent.KEYCODE_DPAD_DOWN, times = 10, apartMs = 16)
        assertEquals(23, focusedNumber())
        // And with no frame at all between them.
        hurried(KeyEvent.KEYCODE_DPAD_DOWN, times = 10, apartMs = 0)
        assertEquals(33, focusedNumber())
        hurried(KeyEvent.KEYCODE_DPAD_UP, times = 20, apartMs = 16)
        assertEquals(13, focusedNumber())
        assertFocusedInPanel("after going up")
        assertTrue(compose.onAllNodes(hasTestTag("tv/channel-card")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aHeldKeyKeepsTheFocusedRowOnScreen() {
        show()
        compose.mainClock.autoAdvance = false
        for ((code, expected) in listOf(KeyEvent.KEYCODE_DPAD_DOWN to 41, KeyEvent.KEYCODE_DPAD_UP to 1)) {
            compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, code, 0) }
            compose.mainClock.advanceTimeBy(400)
            for (i in 1..39) {
                compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, code, i) }
                compose.mainClock.advanceTimeBy(50)
                assertFocusedInPanel("$code repeat $i")
            }
            compose.runOnUiThread { send(KeyEvent.ACTION_UP, code, 0) }
            compose.mainClock.advanceTimeBy(500)
            assertEquals(expected, focusedNumber())
        }
    }
}
