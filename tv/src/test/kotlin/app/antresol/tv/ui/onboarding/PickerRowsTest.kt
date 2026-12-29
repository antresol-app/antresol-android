package app.antresol.tv.ui.onboarding

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.model.ProfileMember
import app.antresol.tv.AntresolTvTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** More faces than fit the screen: the focused one is whole and inside the page's margins, from the first to the last. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class PickerRowsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theProfiles() {
        val profiles = (1..8L).map { Profile(it, "Person $it", "grad-$it") }
        compose.setContent { AntresolTvTheme { ProfilePicker(profiles, "http://server", null, false, 1, {}, {}, {}, {}) } }
        walk("profile", 8)
    }

    @Test
    fun theMembersOfAFamily() {
        val members = (1..5L).map { ProfileMember(it, "Person $it", "grad-$it", hasPassword = true) }
        compose.setContent { AntresolTvTheme { MemberPicker(Profile(9, "Family"), members, {}, {}, {}) } }
        walk("member", 5)
    }

    private fun walk(tag: String, count: Int) {
        compose.waitForIdle()
        val order = (1..count).toList() + (count - 1 downTo 1)
        order.forEachIndexed { step, n ->
            if (step > 0) key(if (step < count) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
            val tile = compose.onNodeWithTag("$tag-$n")
            tile.assertIsFocused()
            val b = tile.getBoundsInRoot()
            assertTrue("$tag $n at $b", b.left >= 47.5.dp && b.right <= 912.5.dp && b.right - b.left > 90.dp)
        }
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }
}
