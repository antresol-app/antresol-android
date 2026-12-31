package app.antresol.tv.ui.components

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Card
import app.antresol.core.model.Channel
import app.antresol.core.model.ChannelProgram
import app.antresol.core.model.Kind
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.ui.channels.TvChannelRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What a screen reader gets from the tiles of the long lists, as the accessibility nodes Compose hands to the system: one
 * node per tile, that says and does all of it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Regions, by which Compose finds what is on screen.
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class TileSpokenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val first = FocusRequester()

    /** The nodes under the root that say or do anything, and how many there are in all. */
    private fun show(focus: Boolean = true, content: @Composable () -> Unit): Pair<List<AccessibilityNodeInfo>, Int> {
        val manager = compose.activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(manager).setEnabled(true)
        compose.setContent { AntresolTvTheme { Column { content() } } }
        val root = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().root!!
        return compose.runOnIdle {
            root.forceAccessibilityForTesting(true)
            if (focus) first.requestFocus()
            val provider = (root as View).accessibilityNodeProvider
            val nodes = ids(root, provider::createAccessibilityNodeInfo)
            nodes.filter { !it.contentDescription.isNullOrEmpty() || !it.text.isNullOrEmpty() || it.isClickable } to nodes.size
        }
    }

    private fun ids(root: RootForTest, info: (Int) -> AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        val all = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: SemanticsNode) {
            info(node.id)?.let { all += it }
            node.children.forEach(::visit)
        }
        root.semanticsOwner.unmergedRootSemanticsNode.children.forEach(::visit)
        return all
    }

    private val AccessibilityNodeInfo.offered get() = actionList.map { it.id }

    @Test
    fun aCardIsOneNodeWithItsTitleStateAndActions() {
        val clicks = mutableListOf<String>()
        val card = Card(id = 1, kind = Kind.MOVIE, title = "Movie 1", year = 2000, badges = listOf("4K", "RU"), watched = true)
        val (said, all) = show {
            MediaCard(card, onClick = { clicks += "open" }, onLongClick = { clicks += "hold" }, surfaceModifier = Modifier.focusRequester(first))
        }
        val tile = said.single()
        assertEquals("Movie 1", tile.contentDescription.toString())
        assertEquals("2000, Watched, 4K, RU", tile.stateDescription.toString())
        assertTrue(tile.isClickable && tile.isLongClickable && tile.isFocusable && tile.isFocused && tile.isEnabled)
        assertTrue(tile.isScreenReaderFocusable)
        assertTrue(tile.offered.containsAll(listOf(AccessibilityNodeInfo.ACTION_CLICK, AccessibilityNodeInfo.ACTION_LONG_CLICK)))
        // The tile and its silent caption: every node is walked at each step of a held key.
        assertEquals(2, all)
    }

    @Test
    fun aCardSaysHowFarItIsAndOffersNoHoldItDoesNotHave() {
        val card = Card(id = 1, kind = Kind.EPISODE, title = "Movie 1", subtitle = "Season 1", progress = 0.4)
        val tile = show(focus = false) { MediaCard(card, onClick = {}) }.first.single()
        assertEquals("Season 1, 40%", tile.stateDescription.toString())
        assertFalse(tile.isLongClickable)
        assertFalse(AccessibilityNodeInfo.ACTION_LONG_CLICK in tile.offered)
        assertFalse(tile.isFocused)
    }

    @Test
    fun aChannelIsOneNodeWithItsNumberNameStarProgrammeAndPlace() {
        val channel = Channel(id = 1, number = 7, name = "News", favorite = true, now = ChannelProgram(title = "The Evening", start = "1970-01-01T00:00:00Z", end = "1970-01-01T01:00:00Z"))
        val (said, all) = show {
            TvChannelRow(
                channel, numberWidth = 40.dp, nowMs = 60_000, last = true, height = 64.dp, still = false,
                onClick = {}, onLongClick = {}, modifier = Modifier.focusRequester(first),
            )
        }
        val row = said.single()
        assertEquals("7 · News. Favourite. The Evening. Last channel", row.contentDescription.toString())
        assertNull(row.stateDescription)
        assertTrue(row.isClickable && row.isLongClickable && row.isFocused && row.isScreenReaderFocusable)
        assertEquals(1, all)
    }
}
