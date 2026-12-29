package app.antresol.mobile.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The pull-to-refresh sign leaves the screen after every pull, also one the page had nothing to show for: a load was
 * already running (after a sign-in, back from the player), or it ended before the next frame.
 */
@OptIn(ExperimentalFoundationApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w411dp-h891dp-xxhdpi")
class RefreshBoxTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var refreshing by mutableStateOf(false)
    private var asked = 0

    private fun show(onRefresh: () -> Unit) = compose.setContent {
        AntresolTheme {
            RefreshBox(refreshing, onRefresh = { asked++; onRefresh() }) {
                LazyColumn(Modifier.fillMaxSize().testTag("list")) {
                    items(3) { Text("Row $it", Modifier.fillMaxWidth().height(64.dp)) }
                }
            }
        }
    }

    private fun pull() {
        compose.onNodeWithTag("list").performTouchInput { swipe(topCenter.copy(y = 20f), bottomCenter.copy(y = bottom - 20f), durationMillis = 500) }
        compose.waitForIdle()
    }

    /** How far the sign is out: 0 is off the screen, 1 is where it turns while refreshing. */
    private fun sign(): Float = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true)
        .fetchSemanticsNodes().maxOfOrNull { it.config[SemanticsProperties.ProgressBarRangeInfo].current } ?: 0f

    /**
     * After a sign-in or back from the player the page's focused control asks to be brought into view. At the top of the
     * list nothing can scroll, and Compose hands the rest up as a finger's scroll: no pull, and no sign.
     */
    @Test
    fun focusBroughtIntoViewAtTheTopIsNotAPull() {
        val bring = BringIntoViewRequester()
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            AntresolTheme {
                RefreshBox(refreshing, onRefresh = { asked++ }) {
                    LazyColumn(Modifier.fillMaxSize().testTag("list")) {
                        item { Text("Top", Modifier.fillMaxWidth().height(64.dp).bringIntoViewRequester(bring)) }
                        items(30) { Text("Row $it", Modifier.fillMaxWidth().height(64.dp)) }
                    }
                }
            }
        }
        compose.runOnIdle { scope.launch { bring.bringIntoView(Rect(0f, -600f, 100f, 0f)) } }
        compose.waitForIdle()
        assertEquals(0f, sign(), 0.01f)
    }

    @Test
    fun aPullThatStartsNothingPutsTheSignAway() {
        show {}
        pull()
        assertEquals(1, asked)
        assertEquals(0f, sign(), 0.01f)
    }

    @Test
    fun aLoadOverBeforeTheNextFramePutsTheSignAway() {
        show {
            refreshing = true
            refreshing = false
        }
        pull()
        assertEquals(1, asked)
        assertEquals(0f, sign(), 0.01f)
    }
}
