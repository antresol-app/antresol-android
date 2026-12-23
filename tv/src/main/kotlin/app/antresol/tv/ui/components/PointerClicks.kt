package app.antresol.tv.ui.components

import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

/**
 * Lets a mouse or a finger press what is on the screen (an air mouse, the mouse mode of a projector's remote, a remote
 * control page). The surfaces of tv-material answer to the OK key alone, so the app was deaf to a click. A click focuses
 * what lies under it and does what OK does there; a long one does what a held OK does. Scrolling by a drag or a wheel is
 * the lists' own, and what handles its touches itself keeps them.
 */
@Composable
fun PointerClicks(content: @Composable () -> Unit) {
    val view = LocalView.current
    // where the box stands in the window: the nodes are found by their place in the root
    val place = object { var at: LayoutCoordinates? = null }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { place.at = it }
            .pointerInput(view) {
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Final)
                    // null: a list took the gesture for a scroll, or something else handled it
                    val up = waitForUpOrCancellation(PointerEventPass.Final) ?: return@awaitEachGesture
                    val at = (place.at?.positionInRoot() ?: Offset.Zero) + up.position
                    val long = up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                    if (press(view, at, long)) up.consume()
                }
            },
    ) { content() }
}

/** Presses the clickable node on top at [at] (px in the root); false if there is none. */
private fun press(view: View, at: Offset, long: Boolean): Boolean {
    val root = (view as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode ?: return false
    val node = clickableAt(root, at) ?: return false
    if (node.config.contains(SemanticsProperties.Disabled)) return true
    node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
    // a surface without a long press says false to it
    if (long && node.config.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke() == true) return true
    return node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
}

/** The last one drawn wins, and a button inside a card wins over the card. */
private fun clickableAt(node: SemanticsNode, at: Offset): SemanticsNode? {
    for (child in node.children.asReversed()) clickableAt(child, at)?.let { return it }
    return node.takeIf { it.config.contains(SemanticsActions.OnClick) && it.boundsInRoot.contains(at) }
}
