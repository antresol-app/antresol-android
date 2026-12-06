package app.antresol.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.antresol.core.model.Offer
import app.antresol.tv.R as TvR
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ProfileAvatar
import app.antresol.ui.format.Durations
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes

/** Test tags of [OfferBanner]. */
object OfferTags {
    const val BANNER = "offer-banner"
    const val WATCH = "offer-watch"
    const val NOT_NOW = "offer-not-now"
    const val HINT = "offer-hint"
}

/**
 * «Продолжить на TV»: «Continue Arrival from 0:43? · from Anna» on a glass card, with «Watch» and «Not now». Over a
 * playing video it holds no button until Up is pressed ([showsButtons] false): the video keeps the focus and the card
 * says «▲ Watch»; once the buttons are there, «Watch» takes the focus. A second press while the server answers changes
 * nothing ([app.antresol.ui.sendto.OfferCoordinator.watch]), so the button stays as it is and keeps the focus.
 */
@Composable
fun OfferBanner(
    offer: Offer,
    photoUrl: String?,
    showsButtons: Boolean,
    onWatch: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val watchFocus = remember { FocusRequester() }
    LaunchedEffect(showsButtons) {
        if (showsButtons) watchFocus.tryRequestFocus()
    }
    Row(
        modifier = modifier
            .widthIn(max = 860.dp)
            .background(AntresolColors.Glass, AntresolShapes.sheet)
            .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.sheet)
            .padding(horizontal = 26.dp, vertical = 16.dp)
            .testTag(OfferTags.BANNER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        ProfileAvatar(name = offer.from.name, avatar = offer.from.avatar, size = 44.dp, photoUrl = photoUrl)
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(TvR.string.offer_continue, offer.title, Durations.clock(offer.positionMs)),
                style = Antresol.typography.title,
                color = AntresolColors.Label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(TvR.string.offer_from, offer.from.name),
                style = Antresol.typography.caption,
                color = AntresolColors.LabelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showsButtons) {
            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillButton(
                    text = stringResource(TvR.string.offer_watch),
                    onClick = onWatch,
                    icon = AntresolIcons.Play,
                    style = PillStyle.Primary,
                    modifier = Modifier.focusRequester(watchFocus).testTag(OfferTags.WATCH),
                )
                PillButton(
                    text = stringResource(TvR.string.offer_not_now),
                    onClick = onNotNow,
                    style = PillStyle.Glass,
                    modifier = Modifier.testTag(OfferTags.NOT_NOW),
                )
            }
        } else {
            Text(
                stringResource(TvR.string.offer_hint),
                style = Antresol.typography.caption,
                color = AntresolColors.LabelSecondary,
                maxLines = 1,
                modifier = Modifier.testTag(OfferTags.HINT),
            )
        }
    }
}
