package app.antresol.mobile

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.fixtures.FakeServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A tap on a cast member the server knows opens their page in the browser; for a kid the cast is pictures only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xxhdpi")
class PhoneCastLinkUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shell = PhoneShell(compose, FakeServer().apply { castIds = true })

    @After
    fun tearDown() = shell.close()

    private fun openMovie() {
        shell.click(hasTestTag("tab-Movies"))
        shell.waitFor(hasText("Movie 1"))
        compose.onAllNodes(hasText("Movie 1"), useUnmergedTree = true).onFirst().performClick()
        shell.waitFor(hasTestTag("detail-play"))
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
            .performScrollToNode(hasText("Ada Lovelace"))
        shell.settle()
    }

    /** A clickable node that is, or holds, [name]. */
    private fun link(name: String) = shell.nodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
        .filter { node -> node.children.any { child -> child.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == name } } }

    @Test
    fun aCastMemberWithAnIdOpensTheirPage() {
        shell.open()
        openMovie()
        // the second member has no id: nothing to open
        assertTrue(link("Alan Turing").isEmpty())
        val ada = link("Ada Lovelace").single()
        compose.runOnUiThread { ada.config[SemanticsActions.OnClick].action!!.invoke() }
        var opened: Intent? = null
        compose.waitUntil(15_000) {
            shell.settle(2)
            opened = shadowOf(shell.app).nextStartedActivity
            opened != null
        }
        assertEquals(Intent.ACTION_VIEW, opened?.action)
        assertEquals("https://www.imdb.com/name/nm0000001/", opened?.dataString)
        assertTrue(shell.fake.requests.contains("GET /api/people/1"))
    }

    @Test
    fun aKidsCastOpensNothing() {
        shell.fake.kid = true
        shell.open()
        openMovie()
        assertTrue(link("Ada Lovelace").isEmpty())
        assertNull(shadowOf(shell.app).nextStartedActivity)
    }
}
