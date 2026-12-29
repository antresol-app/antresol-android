package app.antresol.tv.ui.player

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.channels.LiveApi
import app.antresol.core.model.Channel
import app.antresol.core.model.ChannelProgram
import app.antresol.core.model.PlaybackPrefs
import app.antresol.tv.AntresolTvTheme
import app.antresol.ui.playback.LivePlayerViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The remote on the live player's channel list: a held key, the panel's wait, and the list not being
 * worked out again on a key press; and on the banner's buttons. The stream never opens (nothing plays).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class LiveListKeysTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val channels = (1..200).map { Channel(id = it.toLong(), number = it, name = "Channel $it") }

    private val api = object : LiveApi {
        override suspend fun channels() = channels
        override suspend fun guide(channelId: Long) = emptyList<ChannelProgram>()
        override suspend fun open(channelId: Long): String = awaitCancellation()
        override suspend fun setLast(channelId: Long) = Unit
        override suspend fun setFavorite(channelId: Long, favorite: Boolean) = Unit
        override suspend fun prefs() = PlaybackPrefs()
    }

    /** The player on [channel]. The clock is driven by hand: the spinner never idles. */
    private fun openPlayer(channel: Int = 1): LivePlayerViewModel {
        val viewModel = LivePlayerViewModel(ApplicationProvider.getApplicationContext(), AntresolClient("http://server.test"), channelId = channel.toLong(), api = api)
        compose.mainClock.autoAdvance = false
        compose.setContent { AntresolTvTheme { LivePlayerScreen(viewModel) } }
        repeat(10) { frames(100) }
        return viewModel
    }

    /** The player with its channel list open on [channel]. */
    private fun openList(channel: Int = 1): LivePlayerViewModel {
        val viewModel = openPlayer(channel)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        frames(1_000)
        assertEquals("$channel", selectedNumber())
        return viewModel
    }

    private fun frames(ms: Long) {
        ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(ms)
    }

    private fun send(action: Int, code: Int, repeat: Int = 0) = compose.runOnUiThread {
        val now = SystemClock.uptimeMillis()
        compose.activity.dispatchKeyEvent(KeyEvent(now, now, action, code, repeat))
    }

    private fun press(code: Int) {
        send(KeyEvent.ACTION_DOWN, code)
        send(KeyEvent.ACTION_UP, code)
        frames(100)
    }

    private val selected get() = compose.onAllNodes(isSelected() and hasAnyAncestor(hasTestTag("mini-guide-list")))

    private fun listShown() = compose.onAllNodes(hasTestTag("mini-guide-list")).fetchSemanticsNodes().isNotEmpty()

    private fun selectedRow() = selected.fetchSemanticsNodes().singleOrNull()

    private fun selectedNumber(): String? = selectedRow()?.config?.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.first()?.text

    private fun assertSelectedInList(step: String) {
        val list: Rect = compose.onNodeWithTag("mini-guide-list").fetchSemanticsNode().boundsInRoot
        val row = selectedRow()
        assertTrue("$step: no selected row", row != null)
        val bounds = row!!.boundsInRoot
        assertTrue("$step: the selected row $bounds is not whole in $list", bounds.top >= list.top - 1f && bounds.bottom <= list.bottom + 1f && bounds.height > 99f)
    }

    /** The row of the panel the selection is drawn in, 0 at the top (a row and its gap: 68 dp at xhdpi). */
    private fun slot(): Int {
        val list = compose.onNodeWithTag("mini-guide-list").fetchSemanticsNode().boundsInRoot
        return ((selectedRow()!!.boundsInRoot.top - list.top) / 136f).toInt()
    }

    /** One press and a single frame: the list has moved in the same frame as the selection. */
    private fun step(code: Int): Pair<String?, Int> {
        send(KeyEvent.ACTION_DOWN, code)
        send(KeyEvent.ACTION_UP, code)
        frames(16)
        return selectedNumber() to slot()
    }

    // Six rows fit: the middle one is the third.

    @Test
    fun theSelectionGoesDownToTheMiddleAndStaysThere() {
        openList()
        assertEquals(0, slot())
        assertEquals("2" to 1, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("3" to 2, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("4" to 2, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("5" to 2, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("4" to 2, step(KeyEvent.KEYCODE_DPAD_UP))
        // Back to the top edge: the list stops, the selection goes on.
        assertEquals("3" to 2, step(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("2" to 1, step(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("1" to 0, step(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("1" to 0, step(KeyEvent.KEYCODE_DPAD_UP))
    }

    @Test
    fun theListOpensWithTheChannelInTheMiddle() {
        openList(channel = 100)
        assertEquals(2, slot())
    }

    @Test
    fun atTheEndTheSelectionGoesOnToTheLastRow() {
        openList(channel = 198)
        assertEquals(3, slot())
        assertEquals("199" to 4, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("200" to 5, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("200" to 5, step(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("199" to 4, step(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("198" to 3, step(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("197" to 2, step(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("196" to 2, step(KeyEvent.KEYCODE_DPAD_UP))
    }

    /** A key held: the first down, then its repeats with one frame each, as on a slow stick. */
    private fun hold(code: Int, repeats: Int) {
        send(KeyEvent.ACTION_DOWN, code)
        frames(400)
        for (i in 1..repeats) {
            send(KeyEvent.ACTION_DOWN, code, repeat = i)
            frames(16)
            assertSelectedInList("repeat $i")
            // Away from the ends it does not leave the middle.
            if (selectedNumber()!!.toInt() > 2) assertEquals("repeat $i", 2, slot())
        }
        send(KeyEvent.ACTION_UP, code)
        frames(500)
    }

    @Test
    fun aHeldKeyKeepsTheSelectedRowOnScreen() {
        openList()
        hold(KeyEvent.KEYCODE_DPAD_DOWN, repeats = 40)
        assertEquals("42", selectedNumber())
        hold(KeyEvent.KEYCODE_DPAD_UP, repeats = 30)
        assertEquals("11", selectedNumber())
    }

    @Test
    fun aKeyPressDoesNotWorkTheListOutAgain() {
        val viewModel = openList()
        val guide = viewModel.miniGuide
        val listed = viewModel.state.listed
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("4", selectedNumber())
        assertSame(guide, viewModel.miniGuide)
        assertSame(listed, viewModel.state.listed)
    }

    @Test
    fun eachKeyStartsThePanelsWaitAgain() {
        openList()
        frames(10_000)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        frames(10_000)
        assertTrue("open 10 s after the last key", listShown())
        frames(7_000)
        assertTrue("closed 17 s after the last key", !listShown())
    }

    /** What the live clock sets twice a second. It has no stream here, so the tests stand in for it, between its ticks. */
    private fun LivePlayerViewModel.fallBehind() = compose.runOnUiThread {
        javaClass.getDeclaredMethod("setBehindLive", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(this, true)
    }

    private fun highlighted(label: String) = compose.onAllNodes(hasContentDescription(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun goLiveComingBackDoesNotTakeTheHighlight() {
        val viewModel = openPlayer()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(highlighted("Pause"))
        viewModel.fallBehind()
        compose.mainClock.advanceTimeBy(100)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(highlighted("Go Live"))
        // The next channel starts at the live edge: no «Go Live», the button before it is highlighted.
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(highlighted("Pause"))
        viewModel.fallBehind()
        compose.mainClock.advanceTimeBy(100)
        assertTrue("the highlight jumped", highlighted("Pause"))
        // «Go Live» is back beside it.
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(highlighted("Go Live"))
    }
}
