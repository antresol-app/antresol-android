package app.antresol.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.antresol.ui.theme.AntresolColors

/** Between a side panel's rows and its edge away from the screen's. */
internal val PANEL_PADDING = 20.dp

/** How wide the rows of a panel of short choices are, with [PANEL_PADDING] on both sides. */
internal val PANEL_WIDTH = 340.dp

/** The page behind an open side panel is dimmed by this much. */
internal const val PANEL_SCRIM = 0.5f

private val PanelPaddingV = 36.dp
private val PanelGap = 14.dp

/**
 * The frame every side panel shares: an opaque column over the dimmed page, on the right or ([fromStart]) on the left. [width]
 * is the column's without the overscan margin, which its side at the screen's edge keeps clear. [scrimModifier] is for the keys
 * of the whole panel, [modifier] for the column and its focus.
 */
@Composable
internal fun SidePanelFrame(
    width: Dp,
    modifier: Modifier = Modifier,
    scrimModifier: Modifier = Modifier,
    fromStart: Boolean = false,
    edgePadding: Dp = PANEL_PADDING,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        scrimModifier
            .fillMaxSize()
            .background(AntresolColors.Scrim.copy(alpha = PANEL_SCRIM)),
        contentAlignment = if (fromStart) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(width + (ScreenPaddingH - PANEL_PADDING))
                .background(AntresolColors.BackgroundElevated)
                .padding(
                    start = if (fromStart) ScreenPaddingH else edgePadding,
                    end = if (fromStart) edgePadding else ScreenPaddingH,
                    top = PanelPaddingV,
                    bottom = PanelPaddingV,
                )
                .then(modifier),
            verticalArrangement = Arrangement.spacedBy(PanelGap),
            content = content,
        )
    }
}
