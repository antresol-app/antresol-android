package app.antresol.tv.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.AntresolTvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The app's buttons answer to a mouse and a finger as they do to OK. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class PointerClicksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val did = mutableListOf<String>()

    private fun buttons() = compose.setContent {
        AntresolTvTheme {
            Column(Modifier.padding(60.dp)) {
                Row {
                    PillButton("One", onClick = { did += "one" })
                    PillButton("Two", onClick = { did += "two" }, onLongClick = { did += "two held" })
                }
                PillButton("Off", onClick = { did += "off" }, enabled = false)
            }
        }
    }

    @Test
    fun `a click presses the button under it once and focuses it`() {
        buttons()
        compose.onNodeWithText("Two").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("two"), did)
        compose.onNodeWithText("Two").assertIsFocused()
        compose.onNodeWithText("One").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("two", "one"), did)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a mouse works too`() {
        buttons()
        compose.onNodeWithText("One").performMouseInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("one"), did)
    }

    @Test
    fun `a long click is a held OK, and a plain press where there is none`() {
        buttons()
        compose.onNodeWithText("Two").performTouchInput { longClick() }
        compose.onNodeWithText("One").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf("two held", "one"), did)
    }

    @Test
    fun `a disabled button and an empty place do nothing`() {
        buttons()
        compose.onNodeWithText("Off").performTouchInput { click() }
        compose.onRoot().performTouchInput { click(bottomRight.copy(x = right - 2f, y = bottom - 2f)) }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), did)
    }

    @Test
    fun `a drag scrolls a list and presses nothing`() {
        var first = { 0 }
        compose.setContent {
            AntresolTvTheme {
                val state = rememberLazyListState()
                first = { state.firstVisibleItemIndex }
                LazyColumn(Modifier.height(300.dp), state = state) {
                    items(40) { n -> PillButton("Row $n", onClick = { did += "row $n" }) }
                }
            }
        }
        compose.onNodeWithText("Row 3").performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, -30f)) }; up() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), did)
        assertTrue("scrolled to ${first()}", first() > 0)
    }
}
