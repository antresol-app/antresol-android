package app.antresol.mobile.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Card
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A card is clipped to a 10 dp corner, and its badges sit in the bottom-left one: they have to stay clear of the arc.
 * With a 6 dp badge radius that takes 4 dp under the badge. A render goes to `mobile/build/test-results/badge-corner/`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BadgeCornerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp-port-xxxhdpi")
    fun theBadgesOfACardAreClearOfItsRoundedCorner() {
        compose.setContent {
            AntresolTheme {
                Box(Modifier.background(AntresolColors.Background).padding(16.dp)) {
                    MediaCard(Card(id = 1, kind = "movie", title = "A Film", year = 2020, badges = listOf("1080p")), onClick = {}, modifier = Modifier.testTag("card"), width = 120.dp)
                }
            }
        }
        compose.waitForIdle()
        val card = compose.onNodeWithTag("card", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val label = compose.onNodeWithContentDescription("1080p", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        shoot()
        // The label's bounds are inside the badge's own 2 dp.
        val under = with(compose.density) { (card.bottom - label.bottom).toDp() }
        assertTrue("the badge is ${under - 2.dp} from the card's bottom, its corner is cut under 4 dp", under >= 6.dp)
    }

    private fun shoot() {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height / 2, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        val file = File("build/test-results/badge-corner/card.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
