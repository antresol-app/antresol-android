package app.antresol.mobile.ui.update

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.ui.theme.AntresolTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** «Обновите Антресоль» on the phone: one button opens the store. Screenshots: `mobile/build/screenshots/too-old-*.png`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TooOldScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }

    @Test
    fun theButtonOpensPlay() {
        var opened = 0
        compose.setContent { AntresolTheme { TooOldScreen(fromPlay = true, onOpen = { opened++ }) } }
        compose.onNodeWithText("Обновите Антресоль").assertIsDisplayed()
        shot("too-old-phone")
        compose.onNodeWithText("Открыть Google Play").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun anInstallNotFromPlayOpensGitHub() {
        compose.setContent { AntresolTheme { TooOldScreen(fromPlay = false, onOpen = {}) } }
        compose.onNodeWithText("Открыть GitHub").assertIsDisplayed()
        shot("too-old-phone-github")
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
