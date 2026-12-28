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

    private var lastChannel = 1L

    private val api = object : ChannelsApi {
        override suspend fun channels() = ChannelList(channels, lastChannel = lastChannel)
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

    private fun panel() = compose.onNodeWithTag("tv/channel-list").fetchSemanticsNode().boundsInRoot

    private fun focusedBounds() = compose.onAllNodes(isFocused() and rows).fetchSemanticsNodes().single().boundsInRoot

    /** How far the focused row's middle is below the panel's middle, in px. */
    private fun belowMiddle(): Float = focusedBounds().center.y - panel().center.y

    private fun step(code: Int) {
        press(code)
        compose.waitForIdle()
    }

    @Test
    fun theFocusGoesDownToTheMiddleAndStaysThere() {
        show()
        // The top edge: the first row under the panel's margin (12 dp).
        assertEquals(panel().top + 24f, focusedBounds().top, 3f)
        var above = belowMiddle()
        var reached = 0
        for (n in 2..10) {
            step(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(n, focusedNumber())
            val now = belowMiddle()
            if (Math.abs(now) < 2f) {
                reached++
            } else {
                assertEquals("channel $n is past the middle", 0, reached)
                assertTrue("channel $n moved down: $above to $now", now > above && now < 0f)
            }
            above = now
        }
        assertTrue("held at the middle: $reached", reached >= 5)
        // Up again: the list moves under the focus until its top edge, then the focus goes on.
        for (n in 9 downTo 1) step(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1, focusedNumber())
        assertEquals(panel().top + 24f, focusedBounds().top, 3f)
    }

    @Test
    fun theListOpensWithTheLastChannelInTheMiddle() {
        lastChannel = 50
        show()
        assertEquals(50, focusedNumber())
        assertEquals(0f, belowMiddle(), 2f)
    }

    @Test
    fun atTheEndTheFocusGoesOnToTheLastRow() {
        lastChannel = 96
        show()
        assertEquals(0f, belowMiddle(), 2f)
        repeat(5) { step(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(100, focusedNumber())
        assertEquals(panel().bottom - 24f, focusedBounds().bottom, 3f)
        repeat(6) { step(KeyEvent.KEYCODE_DPAD_UP) }
        assertEquals(94, focusedNumber())
        assertEquals(0f, belowMiddle(), 2f)
    }

    /** Presses [apartMs] of frames apart, the clock driven by hand. */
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
        // Past the middle now: the list moves with every press, a frame apart.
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
    fun aHeldKeyKeepsTheFocusedRowInTheMiddle() {
        show()
        compose.mainClock.autoAdvance = false
        for ((code, expected) in listOf(KeyEvent.KEYCODE_DPAD_DOWN to 41, KeyEvent.KEYCODE_DPAD_UP to 1)) {
            compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, code, 0) }
            compose.mainClock.advanceTimeBy(400)
            for (i in 1..39) {
                compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, code, i) }
                // One frame: the list has moved with the focus.
                compose.mainClock.advanceTimeBy(16)
                assertFocusedInPanel("$code repeat $i")
                if (focusedNumber()!! in 5..96) assertEquals("$code repeat $i", 0f, belowMiddle(), 2f)
            }
            compose.runOnUiThread { send(KeyEvent.ACTION_UP, code, 0) }
            compose.mainClock.advanceTimeBy(500)
            assertEquals(expected, focusedNumber())
        }
    }

    @Test
    fun aHeldUpStopsAtTheFirstChannelAndAPressLeavesTheList() {
        lastChannel = 4
        show()
        compose.mainClock.autoAdvance = false
        for (i in 0..12) {
            compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, i) }
            compose.mainClock.advanceTimeBy(50)
        }
        compose.runOnUiThread { send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP, 0) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, focusedNumber())
        step(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(null, focusedNumber())
    }

    @Test
    fun theCardFollowsWhenAHeldKeyRests() {
        show()
        fun onCard(number: Int) = compose.onAllNodes(
            androidx.compose.ui.test.hasText("Channel $number", substring = true) and androidx.compose.ui.test.hasAnyAncestor(hasTestTag("tv/channel-card")),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().isNotEmpty()
        assertTrue(onCard(1))
        step(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("a press shows at once", onCard(2))
        compose.mainClock.autoAdvance = false
        for (i in 0..10) {
            compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, i) }
            compose.mainClock.advanceTimeBy(50)
        }
        assertEquals(13, focusedNumber())
        assertTrue("the card waits: a held key passes", !onCard(13))
        compose.runOnUiThread { send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN, 0) }
        compose.mainClock.advanceTimeBy(300)
        assertTrue("the card follows", onCard(13))
        compose.mainClock.autoAdvance = true
    }
}
