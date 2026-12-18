package app.antresol.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.ui.R
import app.antresol.ui.components.ProgressBar
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.update.UpdateBanner

/** Test tags and focus keys of [UpdateCard]. */
object UpdateCardTags {
    const val CARD = "update-card"
    const val UPDATE = "update/now"
    const val LATER = "update/later"
    const val RESTART = "update/restart"
    const val PROGRESS = "update-progress"

    /** The keys of the card's buttons in [state] (a focus on one that is gone moves back to the hero). */
    fun buttons(state: UpdateBanner): Set<String> = when (state) {
        is UpdateBanner.Available -> if (state.required) setOf(UPDATE) else setOf(UPDATE, LATER)
        UpdateBanner.Downloaded -> setOf(RESTART)
        else -> emptySet()
    }
}

/**
 * «Доступно обновление» on the TV's Home, under the hero: a glass card in the style of the «Продолжить на TV» banner, its
 * pills reached with the D-pad (Down from the hero). [buttonModifier] gives each pill its focus memory key.
 */
@Composable
fun UpdateCard(
    state: UpdateBanner,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
    buttonModifier: (key: String) -> Modifier = { Modifier },
) {
    if (state == UpdateBanner.Hidden) return
    Row(
        modifier = modifier
            .widthIn(max = 860.dp)
            .background(AntresolColors.Glass, AntresolShapes.sheet)
            .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.sheet)
            .padding(horizontal = 26.dp, vertical = 16.dp)
            .testTag(UpdateCardTags.CARD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        val (title, detail) = when (state) {
            is UpdateBanner.Available -> stringResource(R.string.update_available) to
                stringResource(if (state.required) R.string.update_required_detail else R.string.update_available_detail)
            is UpdateBanner.Downloading -> {
                val percent = state.fraction?.let { (it * 100).toInt() }
                (if (percent != null) stringResource(R.string.update_downloading_percent, percent) else stringResource(R.string.update_downloading)) to null
            }
            else -> stringResource(R.string.update_downloaded) to stringResource(R.string.update_downloaded_detail)
        }
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Antresol.typography.title, color = AntresolColors.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, style = Antresol.typography.caption, color = AntresolColors.LabelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (state is UpdateBanner.Downloading) {
                ProgressBar(state.fraction ?: 0f, Modifier.padding(top = 6.dp).width(360.dp).testTag(UpdateCardTags.PROGRESS))
            }
        }
        val buttons = UpdateCardTags.buttons(state)
        if (buttons.isNotEmpty()) {
            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (UpdateCardTags.UPDATE in buttons) {
                    PillButton(
                        text = stringResource(R.string.update_now),
                        onClick = onUpdate,
                        style = PillStyle.Primary,
                        modifier = buttonModifier(UpdateCardTags.UPDATE).testTag(UpdateCardTags.UPDATE),
                    )
                }
                if (UpdateCardTags.LATER in buttons) {
                    PillButton(
                        text = stringResource(R.string.update_later),
                        onClick = onLater,
                        style = PillStyle.Glass,
                        modifier = buttonModifier(UpdateCardTags.LATER).testTag(UpdateCardTags.LATER),
                    )
                }
                if (UpdateCardTags.RESTART in buttons) {
                    PillButton(
                        text = stringResource(R.string.update_restart),
                        onClick = onRestart,
                        style = PillStyle.Primary,
                        modifier = buttonModifier(UpdateCardTags.RESTART).testTag(UpdateCardTags.RESTART),
                    )
                }
            }
        }
    }
}
