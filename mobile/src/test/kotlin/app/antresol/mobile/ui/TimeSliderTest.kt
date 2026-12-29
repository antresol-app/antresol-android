package app.antresol.mobile.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.mobile.ui.components.TimeSlider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The seek slider tells a screen reader the time, not a percentage. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class TimeSliderTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun saysThePositionAsTime() {
        compose.setContent { TimeSlider(positionMs = 754_000, durationMs = 3_720_000, onSeek = {}) }
        compose.onNodeWithTag("time-slider")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "12:34 of 1:02:00"))
    }

    /** A video whose length is not known (yet): the time elapsed runs, nothing says how much is left, nothing is seeked by the bar. */
    @Test
    fun runsTheElapsedTimeAndSaysNothingIsLeftWhileTheLengthIsUnknown() {
        compose.setContent { TimeSlider(positionMs = 754_000, durationMs = 0, onSeek = {}) }
        compose.onNodeWithText("12:34").assertExists()
        compose.onAllNodesWithText("-", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("time-slider").assertIsNotEnabled()
    }

    /** The thumb grows around its middle: the bar neither jumps nor changes its length under the finger. */
    @Test
    fun theBarStaysWhereItIsWhileTheThumbIsDragged() {
        compose.setContent { TimeSlider(positionMs = 1_860_000, durationMs = 3_720_000, onSeek = {}) }
        val slider = compose.onNodeWithTag("time-slider")
        val rest = compose.onNodeWithTag("time-slider-track", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        slider.performTouchInput {
            down(center)
            moveBy(Offset(viewConfiguration.touchSlop + 20f, 0f))
        }
        compose.waitForIdle()
        assertEquals(rest, compose.onNodeWithTag("time-slider-track", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
        slider.performTouchInput { up() }
        // The bar is on the line of the thumb: the middle of the slider.
        assertEquals(slider.fetchSemanticsNode().boundsInRoot.center.y, rest.center.y, 1f)
    }
}
