package app.antresol.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.antresol.ui.components.opticalOffset
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolSpacing
import app.antresol.ui.theme.AntresolTextSizes
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes

/** The white "Play" pill with black text. */
@Composable
fun PrimaryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    /** A second, small line under [text] (what «Play» starts). It fits the pill's own height: the pill does not grow. */
    detail: String? = null,
) = PillButton(text, onClick, modifier, icon, enabled, AntresolColors.Label, AntresolColors.LabelInverse, null, onLongClick, detail)

/** The dark glass pill ("Details", "Want to Watch"). */
@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    /** On or off, for a pill that switches something; the icon alone shows it, so a screen reader is told. */
    checked: Boolean? = null,
    /** 0…1 of the pill shaded from the left: a countdown that presses the button when it is full. */
    progress: Float? = null,
) = PillButton(text, onClick, modifier.checked(checked), icon, enabled, AntresolColors.Glass, AntresolColors.Label, AntresolColors.GlassBorder, onLongClick, progress = progress)

/** Tells a screen reader whether the button is on; null: it is not a switch. */
internal fun Modifier.checked(checked: Boolean?): Modifier =
    if (checked == null) this else semantics { toggleableState = ToggleableState(checked) }

/** The accent-blue pill with white text: the one «yes» of a sheet or a banner («Позвать (2)», «Смотреть»). */
@Composable
fun AccentPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) = PillButton(text, onClick, modifier, icon, enabled, AntresolColors.Accent, AntresolColors.Label, null)

@Composable
private fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    icon: ImageVector?,
    enabled: Boolean,
    fill: Color,
    content: Color,
    border: Color?,
    onLongClick: (() -> Unit)? = null,
    detail: String? = null,
    progress: Float? = null,
) {
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            // A layer that is always there: `alpha(1f)` is no modifier at all, and when a disabled pill
            // became enabled (the first letter of a password) the chain changed and the fill was not drawn.
            // It comes first so that the whole pill (fill, border and text) dims when it is off, not the text alone.
            .graphicsLayer {
                alpha = if (enabled) 1f else 0.5f
                clip = true
            }
            .clip(AntresolShapes.pill)
            .background(fill)
            .then(
                if (progress != null) {
                    Modifier.drawBehind { drawRect(AntresolColors.CountdownFill, size = size.copy(width = size.width * progress.coerceIn(0f, 1f))) }
                } else {
                    Modifier
                },
            )
            .then(if (border != null) Modifier.border(1.dp, border, AntresolShapes.pill) else Modifier)
            .focusClickable(AntresolShapes.pill, enabled = enabled, onLongClick = onLongClick, onClick = onClick)
            // 14 dp keeps "Перемешать" whole in a half-width pill on a 360 dp phone.
            .padding(horizontal = 14.dp, vertical = if (detail == null) AntresolSpacing.m else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.s, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        if (detail == null) {
            Text(text, style = Antresol.typography.button.copy(color = content), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            // Shrinks to the pill's width: a long voice ends in an ellipsis.
            Column(Modifier.weight(1f, fill = false)) {
                Text(text, style = Antresol.typography.button.copy(color = content, lineHeight = AntresolTextSizes.phonePillLine), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    detail,
                    style = Antresol.typography.caption.copy(color = content.copy(alpha = 0.68f), lineHeight = AntresolTextSizes.phonePillDetailLine, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A round dark glass button holding one icon (back, close). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = AntresolColors.Label,
    onLongClick: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(AntresolColors.Glass)
            .border(1.dp, AntresolColors.GlassBorder, CircleShape)
            .focusClickable(CircleShape, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp).opticalOffset(icon))
    }
}
