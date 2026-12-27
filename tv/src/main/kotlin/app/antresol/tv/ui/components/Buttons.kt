package app.antresol.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolTextSizes
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes

/** Visual styles of [PillButton]: the lighter "Play" pill and the dark glass pill. White, filled or outlined, is focus alone. */
enum class PillStyle { Primary, Glass }

/**
 * A pill button: dark glass, a lighter one for the main action of a screen ([PillStyle.Primary]); either turns white with
 * black text when focused. No outline at rest: a white one read as focus. Focus scales it by 1.07 with a soft glow.
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.Glass,
    enabled: Boolean = true,
    /** Hold OK: what else the button does (the choice of a way by hand). */
    onLongClick: (() -> Unit)? = null,
    /** Drawn in place of [icon] (a ring around it, say); 20 dp wide. */
    leading: (@Composable () -> Unit)? = null,
    /** What a screen reader says for a button of an [icon] alone (an empty [text]): the pill is then round. */
    contentDescription: String? = null,
    /** 0…1 of the pill shaded from the left: a countdown that presses the button when it is full. */
    progress: Float? = null,
    /** A second, small line under [text] (what «Play» starts). It fits the pill's own height: the pill does not grow. */
    detail: String? = null,
) {
    val iconOnly = text.isEmpty() && icon != null
    Surface(
        onClick = onClick,
        onLongClick = onLongClick?.let { longClick ->
            {
                // The held OK goes on while what it opened takes focus: its release must not click that.
                HeldKeyGuard.arm { false }
                longClick()
            }
        },
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 44.dp)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        shape = ClickableSurfaceDefaults.shape(AntresolShapes.pill),
        colors = pillColors(style),
        scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.FOCUS_SCALE),
        border = pillBorder(Border.None),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = Glow(elevationColor = AntresolColors.FocusGlow.copy(alpha = 0.35f), elevation = 12.dp),
        ),
    ) {
        if (progress != null) {
            Box(Modifier.matchParentSize().clip(AntresolShapes.pill)) {
                // The text's own colour, so it shows on the dark pill at rest and on the white one in focus.
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .background(LocalContentColor.current.copy(alpha = 0.18f)),
                )
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(
                    start = if (iconOnly) 14.dp else if (icon != null || leading != null) 20.dp else 26.dp,
                    end = if (iconOnly) 14.dp else 26.dp,
                    top = if (detail == null) 11.dp else 5.dp,
                    bottom = if (detail == null) 11.dp else 5.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (leading != null) {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { leading() }
            } else if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = LocalContentColor.current)
            }
            if (!iconOnly) {
                if (detail == null) {
                    Text(text, style = Antresol.typography.button, color = LocalContentColor.current, maxLines = 1)
                } else {
                    Column {
                        Text(text, style = Antresol.typography.button.copy(lineHeight = AntresolTextSizes.tvPillLine), color = LocalContentColor.current, maxLines = 1)
                        Text(
                            detail,
                            style = Antresol.typography.caption.copy(
                                fontSize = AntresolTextSizes.tvPillDetail,
                                lineHeight = AntresolTextSizes.tvPillDetailLine,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = LocalContentColor.current.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = DETAIL_MAX_WIDTH),
                        )
                    }
                }
            }
        }
    }
}

/** The colours of a pill: dark at rest, white with black text when focused. */
@Composable
private fun pillColors(style: PillStyle) = ClickableSurfaceDefaults.colors(
    containerColor = when (style) {
        PillStyle.Primary -> AntresolColors.FillPrimary
        PillStyle.Glass -> AntresolColors.Glass
    },
    contentColor = AntresolColors.Label,
    focusedContainerColor = AntresolColors.Label,
    focusedContentColor = AntresolColors.LabelInverse,
    pressedContainerColor = AntresolColors.LabelSecondary,
    pressedContentColor = AntresolColors.LabelInverse,
    disabledContainerColor = AntresolColors.FillTertiary,
    disabledContentColor = AntresolColors.LabelTertiary,
)

/** The outline of a pill at rest ([Border.None] for most). A focused pill has none. */
@Composable
private fun pillBorder(rest: Border) = ClickableSurfaceDefaults.border(
    border = rest,
    focusedBorder = Border.None,
    pressedBorder = Border.None,
    disabledBorder = Border.None,
)

/** A pill that opens a menu of choices and names the chosen one (a catalogue's genre and sort). */
@Composable
fun MenuPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = ClickableSurfaceDefaults.shape(AntresolShapes.pill),
        colors = pillColors(PillStyle.Glass),
        scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.SMALL_FOCUS_SCALE),
        border = pillBorder(Border.None),
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center).padding(start = 20.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, style = Antresol.typography.body, color = LocalContentColor.current, maxLines = 1)
            Icon(AntresolIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp), tint = LocalContentColor.current)
        }
    }
}

/** The widest a pill's second line is: past it, it ends in an ellipsis. */
private val DETAIL_MAX_WIDTH = 320.dp

/** Height of a [ChoiceRow]. */
val CHOICE_ROW_HEIGHT = 38.dp

/** The icon or picture at the start of a [ChoiceRow]: one width for all, so the texts of the rows line up. */
val CHOICE_ROW_LEADING = 26.dp

/**
 * One choice of a short list that fills the width it is given (the start prompt): a pill with its icon or picture
 * ([leading], [CHOICE_ROW_LEADING] wide) and its [text] at the start, in the colours of [style]. Focus scales it by 1.05 from
 * its centre and turns it white; at rest the rows of one list all stand on the same left edge and are as wide as each other.
 */
@Composable
fun ChoiceRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.Glass,
    leading: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(CHOICE_ROW_HEIGHT),
        shape = ClickableSurfaceDefaults.shape(AntresolShapes.pill),
        colors = pillColors(style),
        scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.SMALL_FOCUS_SCALE),
        border = pillBorder(Border(BorderStroke(1.dp, AntresolColors.GlassBorder), shape = AntresolShapes.pill)),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = Glow(elevationColor = AntresolColors.FocusGlow.copy(alpha = 0.35f), elevation = 12.dp),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(CHOICE_ROW_LEADING), contentAlignment = Alignment.Center) { leading() }
            Text(text, style = Antresol.typography.button, color = LocalContentColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
