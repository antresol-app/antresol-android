package app.antresol.mobile.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.ui.theme.AntresolTheme
import app.antresol.ui.update.UpdateBanner
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** «Доступно обновление» on the phone's Home: each state's words and buttons. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru")
class UpdateBannerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun everyStateShowsItsWordsAndButtons() {
        var state: UpdateBanner by mutableStateOf(UpdateBanner.Available(42, required = false))
        val taps = mutableListOf<String>()
        compose.setContent {
            AntresolTheme {
                UpdateBannerCard(state, onUpdate = { taps += "update" }, onLater = { taps += "later" }, onRestart = { taps += "restart" })
            }
        }
        compose.onNodeWithText("Доступно обновление").assertIsDisplayed()
        compose.onNodeWithText("Обновить").performClick()
        compose.onNodeWithText("Позже").performClick()
        assertEquals(listOf("update", "later"), taps)

        state = UpdateBanner.Available(93, required = false, versionName = "1.0.0", fromGitHub = true)
        compose.waitForIdle()
        compose.onNodeWithText("Доступно обновление (1.0.0 · 93)").assertIsDisplayed()
        compose.onNodeWithText("Новая версия Antresol готова к установке.").assertIsDisplayed()

        state = UpdateBanner.Available(42, required = true)
        compose.waitForIdle()
        compose.onNodeWithTag(UpdateBannerTags.UPDATE).assertIsDisplayed()
        compose.onNodeWithTag(UpdateBannerTags.LATER).assertDoesNotExist()

        state = UpdateBanner.Downloading(0.4f)
        compose.waitForIdle()
        compose.onNodeWithText("Загружается обновление… 40%").assertIsDisplayed()
        compose.onNodeWithTag(UpdateBannerTags.PROGRESS).assertIsDisplayed()
        compose.onNodeWithTag(UpdateBannerTags.UPDATE).assertDoesNotExist()

        state = UpdateBanner.Downloaded
        compose.waitForIdle()
        compose.onNodeWithText("Обновление загружено").assertIsDisplayed()
        compose.onNodeWithText("Перезапустить").performClick()
        assertEquals(listOf("update", "later", "restart"), taps)

        state = UpdateBanner.Hidden
        compose.waitForIdle()
        compose.onNodeWithTag(UpdateBannerTags.BANNER).assertDoesNotExist()
    }
}
