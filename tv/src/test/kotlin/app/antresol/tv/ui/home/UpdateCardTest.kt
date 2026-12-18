package app.antresol.tv.ui.home

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.ui.theme.AntresolTheme
import app.antresol.ui.update.UpdateBanner
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File

/** «Доступно обновление» on the TV's Home: its pills work with the D-pad. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdateCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun thePillsAreReachedAndPressedWithTheDpad() {
        var state: UpdateBanner by mutableStateOf(UpdateBanner.Available(1_000_093, required = false, versionName = "1.0.0"))
        val taps = mutableListOf<String>()
        compose.setContent {
            AntresolTheme {
                UpdateCard(state, onUpdate = { taps += "update" }, onLater = { taps += "later" })
            }
        }
        // The TV's version code is the phone's plus a million: the build number shown is the release's.
        compose.onNodeWithText("Доступно обновление (1.0.0 · 93)").assertIsDisplayed()
        compose.onNodeWithText("Новая версия Antresol готова к установке.").assertIsDisplayed()
        compose.onNodeWithTag(UpdateCardTags.UPDATE).requestFocus().assertIsFocused()
        shot("update-card-tv")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(UpdateCardTags.LATER).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("update", "later"), taps)

        state = UpdateBanner.Available(1_000_093, required = false, versionName = "1.0.0", fromGitHub = true)
        compose.waitForIdle()
        compose.onNodeWithText("Новая версия Antresol готова к установке.").assertIsDisplayed()

        state = UpdateBanner.Hidden
        compose.waitForIdle()
        compose.onNodeWithTag(UpdateCardTags.CARD).assertDoesNotExist()
    }

    /** `tv/build/screenshots/update-card-tv.png`. */
    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }
}
