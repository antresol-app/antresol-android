package app.antresol.tv.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * D-pad scrolling that keeps the focused element inside a comfortable zone instead of flush with an
 * edge: [leading] before it (room for a shelf title) and [trailing] after it (room for captions).
 * Nothing scrolls while the focused element is already inside the zone.
 */
@OptIn(ExperimentalFoundationApi::class)
private class ZoneBringIntoViewSpec(
    private val leading: (containerSize: Float) -> Float,
    private val trailing: (containerSize: Float) -> Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val start = leading(containerSize)
        val end = containerSize - trailing(containerSize)
        val trailingEdge = offset + size
        return when {
            // Taller than the zone: align its start.
            size > end - start -> offset - start
            offset < start -> offset - start
            trailingEdge > end -> trailingEdge - end
            else -> 0f
        }
    }
}

/**
 * Under the artwork of a focused card: its caption at its longest (title, second line, badges), clear of the edge a TV may
 * cut off.
 */
val CaptionRoom = 67.dp + OverscanV

/** Under a focused button, which has no caption. */
private val ButtonRoom = 38.dp + OverscanV

/**
 * Vertical lists of shelves: the focused card keeps [leadingFraction] of the height above it and [trailing] below it. While
 * [onButtons] is true the focus is on buttons, which need less room below. It is read when the list scrolls, not composed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VerticalShelfScrolling(
    leadingFraction: Float = 0.16f,
    trailing: Dp = CaptionRoom,
    onButtons: () -> Boolean = { false },
    content: @Composable () -> Unit,
) {
    val trailingPx = with(LocalDensity.current) { trailing.toPx() }
    val buttonPx = with(LocalDensity.current) { ButtonRoom.toPx() }
    val buttons by rememberUpdatedState(onButtons)
    val spec = remember(leadingFraction, trailingPx, buttonPx) {
        ZoneBringIntoViewSpec({ it * leadingFraction }, { if (buttons()) buttonPx else trailingPx })
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Horizontal rows: the focused card stays at least [edge] away from both screen edges. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HorizontalRowScrolling(edge: Dp = ScreenPaddingH, content: @Composable () -> Unit) {
    val edgePx = with(LocalDensity.current) { edge.toPx() }
    val spec = remember(edgePx) { ZoneBringIntoViewSpec({ edgePx }, { edgePx }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
