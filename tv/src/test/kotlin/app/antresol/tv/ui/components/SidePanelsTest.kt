package app.antresol.tv.ui.components

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.ui.channels.KeyPanel
import app.antresol.tv.ui.channels.PanelAction
import app.antresol.tv.ui.settings.DiagnosticsPanel
import app.antresol.ui.playback.MenuOption
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the side panels have in common: one frame, and the page behind them out of the remote's reach. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class SidePanelsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** «Quality» of the film player and of the live one are the same menu to a viewer. */
    @Test
    fun theKeyPanelStandsWhereTheOptionsPanelDoes() {
        var keys by mutableStateOf(false)
        val labels = listOf("Auto", "1080p", "720p")
        compose.setContent {
            AntresolTvTheme {
                if (keys) {
                    KeyPanel("Quality", labels.map { PanelAction(it) }, selected = 0)
                } else {
                    OptionsPanel("Quality", labels.map { MenuOption(it, selected = false) {} }, onDismiss = {})
                }
            }
        }
        compose.waitForIdle()
        val title = compose.onNodeWithText("Quality").getBoundsInRoot()
        val row = compose.onNodeWithText("Auto").getBoundsInRoot()
        compose.runOnIdle { keys = true }
        compose.waitForIdle()
        val keyTitle = compose.onNodeWithText("Quality").getBoundsInRoot()
        assertEquals("the title's left", title.left, keyTitle.left)
        assertEquals("the title's top", title.top, keyTitle.top)
        val keyRow = compose.onNodeWithText("Auto").getBoundsInRoot()
        assertEquals("the first row's top", row.top.value, keyRow.top.value, 1f)
        assertEquals("the rows' width", row.right.value, keyRow.right.value, 1f)
    }

    @Test
    fun theDiagnosticsKeepTheFocusFromThePageBehindThem() {
        var clicks = 0
        compose.setContent {
            AntresolTvTheme {
                Box {
                    Column { repeat(8) { PillButton("Behind $it", onClick = { clicks++ }) } }
                    DiagnosticsPanel(report = { "line of the report\n".repeat(80) }, onDismiss = {})
                }
            }
        }
        compose.waitForIdle()
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER)) {
            key(code)
            compose.onNodeWithTag("diagnostics-text").assertIsFocused()
        }
        assertEquals(0, clicks)
    }

    @Test
    fun aNoticeIsSaid() {
        compose.setContent { AntresolTvTheme { GlassNotice("Could not start") } }
        val node = compose.onNodeWithText("Could not start").fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config[SemanticsProperties.LiveRegion])
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }
}
