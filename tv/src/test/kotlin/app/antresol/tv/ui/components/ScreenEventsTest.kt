package app.antresol.tv.ui.components

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Whose events may wait ([ScreenEvents]): only those of services that do nothing but show. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ScreenEventsTest {
    private val manager = ApplicationProvider.getApplicationContext<Context>().getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

    private fun with(vararg feedback: Int, touch: Boolean = false): Boolean {
        shadowOf(manager).apply {
            setEnabled(feedback.isNotEmpty())
            setTouchExplorationEnabled(touch)
            setEnabledAccessibilityServiceList(feedback.map { AccessibilityServiceInfo().apply { feedbackType = it } })
        }
        return onlyVisual(manager)
    }

    @Test
    fun onlyAServiceThatJustShowsThingsWaits() {
        assertTrue(with(AccessibilityServiceInfo.FEEDBACK_VISUAL))
        assertTrue(with(AccessibilityServiceInfo.FEEDBACK_VISUAL, AccessibilityServiceInfo.FEEDBACK_VISUAL))
        for (other in listOf(AccessibilityServiceInfo.FEEDBACK_SPOKEN, AccessibilityServiceInfo.FEEDBACK_BRAILLE, AccessibilityServiceInfo.FEEDBACK_GENERIC, 0)) {
            assertFalse(with(other))
            assertFalse("beside one that shows", with(AccessibilityServiceInfo.FEEDBACK_VISUAL, other))
            assertFalse("both in one", with(AccessibilityServiceInfo.FEEDBACK_VISUAL or other).and(other != 0))
        }
        assertFalse(with(AccessibilityServiceInfo.FEEDBACK_VISUAL, touch = true))
        assertFalse(with())
    }
}
