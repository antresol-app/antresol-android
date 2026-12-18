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

/** «Доступно обновление» on the TV's Home: its pills work with the D-pad. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class UpdateCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun thePillsAreReachedAndPressedWithTheDpad() {
        var state: UpdateBanner by mutableStateOf(UpdateBanner.Available(42, required = false))
        val taps = mutableListOf<String>()
        compose.setContent {
            AntresolTheme {
                UpdateCard(state, onUpdate = { taps += "update" }, onLater = { taps += "later" }, onRestart = { taps += "restart" })
            }
        }
        compose.onNodeWithText("Доступно обновление").assertIsDisplayed()
        compose.onNodeWithTag(UpdateCardTags.UPDATE).requestFocus().assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(UpdateCardTags.LATER).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("update", "later"), taps)

        state = UpdateBanner.Downloading(null)
        compose.waitForIdle()
        compose.onNodeWithText("Загружается обновление…").assertIsDisplayed()
        compose.onNodeWithTag(UpdateCardTags.UPDATE).assertDoesNotExist()

        state = UpdateBanner.Downloaded
        compose.waitForIdle()
        compose.onNodeWithTag(UpdateCardTags.RESTART).requestFocus().assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("update", "later", "restart"), taps)
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }
}
