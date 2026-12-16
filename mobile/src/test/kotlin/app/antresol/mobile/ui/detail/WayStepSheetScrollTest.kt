package app.antresol.mobile.ui.detail

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.AddonWay
import app.antresol.core.model.StepRow
import app.antresol.core.model.WayStep
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayPicker
import app.antresol.core.ways.WayTarget
import app.antresol.ui.theme.AntresolTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A step with more rows than the sheet shows (an addon's releases: up to 40, the 4K ones often far down) scrolls to
 * its last row. The list's height cap once came after its scroll, which cut the list itself and left only the first
 * rows reachable.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w411dp-h891dp-xxhdpi")
class WayStepSheetScrollTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theLastOfManyRowsCanBeScrolledTo() {
        val rows = (0 until 40).map { i ->
            StepRow(
                ref = "r$i",
                label = if (i == 39) "4K · 66,8 GB" else "1080p · ${20 + i} GB",
                detail = "Studio · Source · ${100 - i}",
                badges = listOf("WEB-DL", "whole season", "Dub"),
                isFinal = true,
            )
        }
        val picker = WayPicker(
            call = WayCall(AddonWay("watch", "Watch now"), WayTarget("series", 94997, inLibrary = false)),
            steps = listOf(WayStep(title = "Releases", rows = rows)),
            loading = false,
        )
        compose.setContent { AntresolTheme { WayStepSheet(picker, onChoose = {}, onBack = {}, onDismiss = {}) } }
        compose.waitForIdle()

        compose.onNode(hasScrollAction() and hasAnyChild(hasTestTag("way-step-row-0"))).performScrollToNode(hasTestTag("way-step-row-39"))
        compose.waitForIdle()
        compose.onNodeWithTag("way-step-row-39").assertIsDisplayed()
    }
}
