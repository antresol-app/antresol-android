package app.antresol.mobile.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.AddonWay
import app.antresol.core.model.KidCandidate
import app.antresol.core.model.KidRequestState
import app.antresol.core.model.Kind
import app.antresol.core.model.WayState
import app.antresol.core.requests.RequestsApi
import app.antresol.mobile.ui.detail.KeepMenuSheet
import app.antresol.mobile.ui.search.AskSheet
import app.antresol.ui.requests.TitleRequest
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/** Sheets whose text is taller than a small phone on its side: their last button is whole and can be scrolled to. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w640dp-h312dp-land-xhdpi")
class LowSheetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun lastButtonIsReached(tag: String, sheet: @Composable () -> Unit) {
        RuntimeEnvironment.setFontScale(1.3f)
        compose.setContent { AntresolTheme { sheet() } }
        compose.waitForIdle()
        val button = compose.onNode(hasTestTag(tag))
        button.performScrollTo().assertIsDisplayed()
        val density = compose.activity.resources.displayMetrics.density
        val node = button.fetchSemanticsNode()
        val shown = node.boundsInRoot.height
        assertTrue("$tag is ${node.size.height / density} dp high, ${shown / density} dp of it in sight", node.size.height >= 44 * density && shown >= node.size.height - 1)
    }

    @Test
    fun theAskSheetScrolls() {
        val api = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(RequestsApi::class.java)) { _, _, _ -> error("not called") } as RequestsApi
        val request = TitleRequest(api, MainScope()).apply { load(KidRequestState(key = "mb-1", allowed = true)) }
        lastButtonIsReached("request-ask") { AskSheet(KidCandidate(kind = Kind.ALBUM, title = LONG, subtitle = "Test Artist", year = 2001), request, onDismiss = {}) }
    }

    @Test
    fun theMenuOfAKeepWayScrolls() =
        lastButtonIsReached("way-keep-cancel") { KeepMenuSheet(AddonWay("keep", LONG), WayState(active = true, text = LONG, cancel = true), onCancel = {}, onDismiss = {}) }

    private companion object {
        val LONG = "A Very Long Title That Goes On and On ".repeat(8).trim()
    }
}
