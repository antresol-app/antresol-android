package app.antresol.tv.ui.update

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.AntresolTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** «Обновите Антресоль» on the TV: one focused pill, OK opens the store. Screenshots: `tv/build/screenshots/too-old-*.png`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TooOldScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }

    @Test
    fun theOnePillIsFocusedAndOkOpensPlay() {
        var opened = 0
        compose.setContent { AntresolTvTheme { TooOldScreen(fromPlay = true, onOpen = { opened++ }, onBack = {}) } }
        compose.onNodeWithText("Обновите Антресоль").assertIsDisplayed()
        compose.onNodeWithText("Открыть Google Play").assertIsDisplayed()
        compose.onNodeWithTag(TooOldTags.OPEN).assertIsFocused()
        shot("too-old-tv")
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        compose.waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun anInstallNotFromPlayOpensGitHub() {
        compose.setContent { AntresolTvTheme { TooOldScreen(fromPlay = false, onOpen = {}, onBack = {}) } }
        compose.onNodeWithText("Открыть GitHub").assertIsDisplayed()
        shot("too-old-tv-github")
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
