package app.antresol.tv.ui.components

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityManager.AccessibilityStateChangeListener
import android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * How often Compose tells the accessibility services that things moved. Its own pace is ten times a second, an event for every
 * tile of a list that scrolls; when every service that is on only shows things ([onlyVisual]: a button remapper), twice a
 * second is enough. What a service reads from the screen is current at any time: only the events wait. A service that
 * speaks, drives a braille display or a switch, or does not say what it is for, gets Compose's pace.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ScreenEvents() {
    val view = LocalView.current
    val root = view as? RootForTest ?: return
    val manager = view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return
    fun pace() = root.setAccessibilityEventBatchIntervalMillis(if (onlyVisual(manager)) VISUAL_MS else COMPOSE_MS)
    DisposableEffect(root, manager) {
        val state = AccessibilityStateChangeListener { pace() }
        val touch = TouchExplorationStateChangeListener { pace() }
        manager.addAccessibilityStateChangeListener(state)
        manager.addTouchExplorationStateChangeListener(touch)
        pace()
        onDispose {
            manager.removeAccessibilityStateChangeListener(state)
            manager.removeTouchExplorationStateChangeListener(touch)
        }
    }
    // One more service switched on beside another changes neither state; it is done in the system's settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pace() }
}

internal fun onlyVisual(manager: AccessibilityManager): Boolean {
    if (manager.isTouchExplorationEnabled) return false
    val services = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    return services.isNotEmpty() && services.all { it.feedbackType == AccessibilityServiceInfo.FEEDBACK_VISUAL }
}

private const val VISUAL_MS = 500L

/** Compose's default. */
private const val COMPOSE_MS = 100L
