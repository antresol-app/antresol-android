package app.antresol.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.update.UpdateBanner
import app.antresol.ui.update.updateDetail
import app.antresol.ui.update.updateTitle

/** Test tags and focus keys of [UpdateCard]. */
object UpdateCardTags {
    const val CARD = "update-card"
    const val UPDATE = "update/now"
    const val LATER = "update/later"
    const val TEXTS = "update-texts"

    /** The keys of the card's buttons in [state] (a focus on one that is gone moves back to the hero). */
    fun buttons(state: UpdateBanner): Set<String> =
        if (state is UpdateBanner.Available) setOf(UPDATE, LATER) else emptySet()
}

/**
 * «Доступно обновление (1.0.0 · 93)» on the TV's Home, under the hero: a glass card in the style of the «Продолжить на TV»
 * banner, its pills reached with the D-pad (Down from the hero). «Обновить» opens the Play page (or the GitHub release);
 * the TV has no in-app download. [buttonModifier] gives each pill its focus memory key.
 */
@Composable
fun UpdateCard(
    state: UpdateBanner,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
    buttonModifier: (key: String) -> Modifier = { Modifier },
) {
    val offer = state as? UpdateBanner.Available ?: return
    Row(
        // The rows' width (the screen's padding on both sides); words and pills packed at its start, so Down from the hero
        // reaches «Обновить».
        modifier = modifier
            .fillMaxWidth()
            .testTag(UpdateCardTags.CARD)
            .background(AntresolColors.Glass, AntresolShapes.sheet)
            .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.sheet)
            .padding(horizontal = 26.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Column(Modifier.weight(1f, fill = false).testTag(UpdateCardTags.TEXTS), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(updateTitle(offer), style = Antresol.typography.title, color = AntresolColors.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(updateDetail(offer), style = Antresol.typography.caption, color = AntresolColors.LabelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PillButton(
                text = stringResource(R.string.update_now),
                onClick = onUpdate,
                style = PillStyle.Primary,
                modifier = buttonModifier(UpdateCardTags.UPDATE).testTag(UpdateCardTags.UPDATE),
            )
            PillButton(
                text = stringResource(R.string.update_later),
                onClick = onLater,
                style = PillStyle.Glass,
                modifier = buttonModifier(UpdateCardTags.LATER).testTag(UpdateCardTags.LATER),
            )
        }
    }
}
