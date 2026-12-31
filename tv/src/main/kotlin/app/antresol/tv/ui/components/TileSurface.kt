package app.antresol.tv.ui.components

import android.os.Build
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawOutline as drawOutlineOn
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Whether a [TileSurface] has focus or OK is down on it. Read it when drawing, and focus composes nothing again. */
@Stable
class TileFocus {
    var focused by mutableStateOf(false)
        internal set
    var pressed by mutableStateOf(false)
        internal set
}

/** How a [TileSurface] looks: its fill at rest, with focus and pressed, its edges, and the glow around a focused one. */
data class TileLook(
    val shape: Shape,
    val fill: Color,
    val focusedFill: Color = fill,
    val pressedFill: Color = fill,
    val focusedScale: Float,
    val edge: Color = Color.Transparent,
    val edgeWidth: Dp = 0.dp,
    val focusedEdge: Color = Color.Transparent,
    val focusedEdgeWidth: Dp = 0.dp,
    val glow: Color = Color.Transparent,
    val glowRadius: Dp = 0.dp,
)

/**
 * A focusable surface for the tiles and rows of long lists, with the keys, the motion and the look of tv-material's
 * `Surface`, which keeps five watchers of interactions, two animations and three layers for every one, focused or not, and
 * composes its content again with focus. This one is four modifiers: at rest nothing of it runs, and focus only draws.
 * The content is not cut to [TileLook.shape].
 *
 * With a [label] the tile is one node of the semantics tree: a screen reader says the label (and what [modifier] adds, such
 * as a state) and the content adds nothing. A long list needs it: while any accessibility service is on, a button remapper
 * too, Compose walks and sorts every node on the screen several times for every step of a held key.
 */
@Composable
fun TileSurface(
    onClick: () -> Unit,
    look: TileLook,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    focus: TileFocus = remember { TileFocus() },
    label: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .then(TileKeysElement(focus, onClick, onLongClick))
            .focusable()
            .semantics(mergeDescendants = true) {
                if (label != null) contentDescription = label
                onClick { onClick(); true }
                if (onLongClick != null) onLongClick { onLongClick(); true }
            }
            .then(if (label != null) Modifier.clearAndSetSemantics {} else Modifier)
            .then(TileScaleElement(focus, look.focusedScale))
            .then(TileDrawElement(focus, look)),
        content = content,
    )
}

private data class TileKeysElement(val focus: TileFocus, val onClick: () -> Unit, val onLongClick: (() -> Unit)?) : ModifierNodeElement<TileKeysNode>() {
    override fun create() = TileKeysNode(focus, onClick, onLongClick)
    override fun update(node: TileKeysNode) {
        if (node.focus !== focus) node.focus = focus
        node.onClick = onClick
        node.onLongClick = onLongClick
    }
    override fun InspectorInfo.inspectableProperties() { name = "tileKeys" }
}

/** OK as tv-material has it: a click when it is let go, a long click on its first repeat. */
private class TileKeysNode(var focus: TileFocus, var onClick: () -> Unit, var onLongClick: (() -> Unit)?) :
    Modifier.Node(), KeyInputModifierNode, FocusEventModifierNode {
    private var long = false

    override fun onFocusEvent(focusState: FocusState) {
        focus.focused = focusState.isFocused
        if (!focusState.isFocused) focus.pressed = false
    }

    // A list keeps a tile that left the screen for another title.
    override fun onReset() {
        long = false
    }

    override fun onDetach() {
        long = false
        focus.focused = false
        focus.pressed = false
    }

    override fun onPreKeyEvent(event: KeyEvent) = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val key = event.nativeKeyEvent
        if (key.keyCode != NativeKeyEvent.KEYCODE_DPAD_CENTER && key.keyCode != NativeKeyEvent.KEYCODE_ENTER && key.keyCode != NativeKeyEvent.KEYCODE_NUMPAD_ENTER) return false
        when (key.action) {
            NativeKeyEvent.ACTION_DOWN -> when (key.repeatCount) {
                0 -> focus.pressed = true
                1 -> onLongClick?.let {
                    long = true
                    focus.pressed = false
                    it()
                }
            }
            NativeKeyEvent.ACTION_UP -> if (long) {
                long = false
            } else {
                focus.pressed = false
                onClick()
            }
        }
        return true
    }
}

private data class TileScaleElement(val focus: TileFocus, val focusedScale: Float) : ModifierNodeElement<TileScaleNode>() {
    override fun create() = TileScaleNode(focus, focusedScale)
    override fun update(node: TileScaleNode) = node.update(focus, focusedScale)
    override fun InspectorInfo.inspectableProperties() { name = "tileScale" }
}

/** The lift of a focused tile (back down while pressed), over what lies beside it. */
private class TileScaleNode(private var focus: TileFocus, private var focusedScale: Float) :
    Modifier.Node(), LayoutModifierNode, ObserverModifierNode {
    private var scale by mutableFloatStateOf(1f)
    private var focused = false
    private var pressed = false
    private var moving: Job? = null

    fun update(focus: TileFocus, focusedScale: Float) {
        this.focus = focus
        this.focusedScale = focusedScale
        watch(animated = false)
    }

    override fun onAttach() = watch(animated = false)

    override fun onReset() {
        moving?.cancel()
        focused = false
        pressed = false
        scale = 1f
    }

    override fun onObservedReadsChanged() = watch(animated = true)

    private fun watch(animated: Boolean) {
        var nowFocused = false
        var nowPressed = false
        observeReads {
            nowFocused = focus.focused
            nowPressed = focus.pressed
        }
        if (nowFocused == focused && nowPressed == pressed) return
        val ms = when {
            nowPressed && !pressed -> PRESS_MS
            nowFocused || !focused -> FOCUS_MS
            else -> LEAVE_MS
        }
        focused = nowFocused
        pressed = nowPressed
        val target = if (focused && !pressed) focusedScale else 1f
        moving?.cancel()
        invalidatePlacement()
        if (!animated) {
            scale = target
            return
        }
        moving = coroutineScope.launch { animate(scale, target, animationSpec = tween(ms, easing = Ease)) { value, _ -> scale = value } }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0, zIndex = if (focused) FOCUSED_Z else 0f) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

// The motion of tv-material's `Surface`: a tile moves as the buttons beside it.
private const val PRESS_MS = 120
private const val FOCUS_MS = 300
private const val LEAVE_MS = 500
private const val FOCUSED_Z = 0.5f
private val Ease = CubicBezierEasing(0f, 0f, 0.2f, 1f)

private data class TileDrawElement(val focus: TileFocus, val look: TileLook) : ModifierNodeElement<TileDrawNode>() {
    override fun create() = TileDrawNode(focus, look)
    override fun update(node: TileDrawNode) {
        node.focus = focus
        node.look = look
        node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() { name = "tileDraw" }
}

private class TileDrawNode(var focus: TileFocus, var look: TileLook) : Modifier.Node(), DrawModifierNode {
    private var glow: Paint? = null

    override fun ContentDrawScope.draw() {
        val outline = look.shape.createOutline(size, layoutDirection, this)
        val focused = focus.focused
        val pressed = focus.pressed
        if (focused && !pressed && look.glow.alpha > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) drawGlow(outline)
        val fill = if (pressed) look.pressedFill else if (focused) look.focusedFill else look.fill
        if (fill.alpha > 0f) drawOutline(outline, fill)
        drawContent()
        val lit = focused || pressed
        val edge = if (lit) look.focusedEdge else look.edge
        val width = if (lit) look.focusedEdgeWidth else look.edgeWidth
        if (edge.alpha > 0f) drawOutline(outline, edge, style = Stroke(width.toPx()))
    }

    private fun ContentDrawScope.drawGlow(outline: Outline) {
        val paint = glow ?: Paint().also {
            it.asFrameworkPaint().apply {
                color = look.glow.copy(alpha = 0f).toArgb()
                setShadowLayer(look.glowRadius.toPx(), 0f, 0f, look.glow.toArgb())
            }
            glow = it
        }
        drawIntoCanvas { it.drawOutlineOn(outline, paint) }
    }
}
