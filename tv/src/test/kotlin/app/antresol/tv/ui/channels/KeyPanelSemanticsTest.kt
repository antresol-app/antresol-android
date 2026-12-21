package app.antresol.tv.ui.channels

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import app.antresol.tv.AntresolTvTheme
import app.antresol.ui.components.AntresolIcons
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The panel's rows take no focus: a screen reader is told the highlighted one by the title's live region. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class KeyPanelSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test
    fun theHighlightedRowIsSaidAndMarkedSelected() {
        val selected = mutableIntStateOf(0)
        compose.setContent {
            AntresolTvTheme {
                KeyPanel("Audio", listOf(PanelAction("English", AntresolIcons.Check), PanelAction("French")), selected.intValue)
            }
        }
        compose.onNode(polite and hasContentDescription("English, Selected")).assertExists()
        compose.onNode(hasText("English")).assertIsSelected()
        compose.onNode(hasText("French")).assertIsNotSelected()
        selected.intValue = 1
        compose.onNode(polite and hasContentDescription("French")).assertExists()
        compose.onNode(hasText("French")).assertIsSelected()
    }
}
