package app.antresol.ui.channels

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.antresol.core.channels.Epg
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import java.text.DateFormat

/**
 * The guide's time ruler: the ticks with their times (those around the view, see [Epg.composedWindow]), [tickHeight]
 * high, and the now mark, [nowHeight] high.
 */
@Composable
fun GuideRuler(
    fromMs: Long,
    toMs: Long,
    composed: LongRange,
    nowMs: Long,
    width: Dp,
    stepMs: Long,
    clock: DateFormat,
    tickHeight: Dp,
    nowHeight: Dp,
    scrolledPx: () -> Int,
) {
    Box(Modifier.width(width).fillMaxHeight()) {
        Ticks(fromMs, minOf(toMs, composed.last), maxOf(fromMs, composed.first), stepMs, clock, tickHeight, scrolledPx)
        if (nowMs in fromMs until toMs) {
            Box(Modifier.offset(x = (nowMs - fromMs).minutesToDp() - 1.dp).align(Alignment.BottomStart).width(2.dp).height(nowHeight).background(AntresolColors.Red))
        }
    }
}

/**
 * The ticks from [firstMs] to [toMs]; apart from the now mark, so the clock's tick does not redraw them.
 * A time that begins left of the visible edge ([scrolledPx] of the ruler are scrolled away) would
 * be cut by the channel column («AM» of «4:30 AM»): it is not drawn ([Epg.rulerLabelShown]).
 */
@Composable
private fun BoxScope.Ticks(fromMs: Long, toMs: Long, firstMs: Long, stepMs: Long, clock: DateFormat, height: Dp, scrolledPx: () -> Int) {
    var tick = Epg.floorTo(firstMs, stepMs)
    if (tick < firstMs) tick += stepMs
    while (tick < toMs) {
        val x = (tick - fromMs).minutesToDp()
        val labelX = x + 5.dp
        Box(Modifier.offset(x = x).align(Alignment.BottomStart).width(1.dp).height(height).background(AntresolColors.LabelTertiary))
        Text(
            programClock(clock, tick),
            style = Antresol.typography.caption,
            // Read when drawn, not composed: the ruler does not recompose while the guide scrolls.
            modifier = Modifier.offset(x = labelX).align(Alignment.CenterStart).graphicsLayer {
                alpha = if (Epg.rulerLabelShown(labelX.toPx(), scrolledPx())) 1f else 0f
            },
        )
        tick += stepMs
    }
}
