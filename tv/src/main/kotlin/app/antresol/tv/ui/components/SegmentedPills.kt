package app.antresol.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes
import kotlin.math.roundToInt

/**
 * The segmented sort control of grid pages ("Recently Added | By Title | By Year"); the selected pill is grey, the
 * focused one white ([choicePillColors]). With
 * [selectOnFocus] a pill is selected as soon as it gets focus (season pills), not only on OK.
 *
 * Pills wider together than the room they are given scroll inside the glass: the focused one stays whole with a part of
 * its neighbour in sight, and the selected one is in view before the control has had focus.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SegmentedPills(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    selectOnFocus: Boolean = false,
) {
    val requesters = remember(options.size) { List(options.size) { FocusRequester() } }
    val scroll = rememberScrollState()
    // Where each pill is in the row, for the first look at the selected one.
    val places = remember(options.size) { mutableStateMapOf<Int, IntRange>() }
    var hasFocus by remember { mutableStateOf(false) }
    val shown by rememberUpdatedState(selectedIndex)
    LaunchedEffect(options) {
        var placed = false
        snapshotFlow { places[shown] to scroll.maxValue }.collect { (pill, max) ->
            if (max !in 1 until Int.MAX_VALUE || pill == null) return@collect
            // A control in focus scrolls with its focus, but not with one it got before it was measured.
            if (!placed || !hasFocus) scroll.scrollTo((pill.first + pill.last - scroll.viewportSize) / 2)
            placed = true
        }
    }
    HorizontalRowScrolling {
        Row(
            modifier = modifier
                // Entering the control lands on the selected pill, wherever focus comes from.
                .focusProperties { enter = { requesters.getOrNull(selectedIndex) ?: FocusRequester.Default } }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusGroup()
                .background(AntresolColors.Glass, AntresolShapes.pill)
                .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.pill)
                // Pills that scroll leave through the glass's round ends.
                .graphicsLayer {
                    shape = AntresolShapes.pill
                    clip = scroll.maxValue in 1 until Int.MAX_VALUE
                }
                .horizontalScroll(scroll)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Surface(
                    onClick = { onSelect(index) },
                    modifier = Modifier
                        .onPlaced { places[index] = it.positionInParent().x.roundToInt().let { x -> x..x + it.size.width } }
                        .focusRequester(requesters[index])
                        .height(32.dp)
                        .semantics { this.selected = selected }
                        .onFocusChanged { if (selectOnFocus && it.isFocused && !selected) onSelect(index) },
                    shape = ClickableSurfaceDefaults.shape(AntresolShapes.pill),
                    colors = choicePillColors(selected),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.SMALL_FOCUS_SCALE),
                ) {
                    Box(Modifier.align(Alignment.Center).padding(horizontal = 16.dp)) {
                        Text(
                            text = label,
                            style = Antresol.typography.body,
                            color = LocalContentColor.current,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
