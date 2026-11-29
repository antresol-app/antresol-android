package app.antresol.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.antresol.core.model.SearchCard
import app.antresol.core.ways.CardLook
import app.antresol.ui.R as UiR
import app.antresol.ui.components.ArtworkImage
import app.antresol.ui.components.WayRing
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes

/** How wide a search card grows: on a tablet it stays a card, not a banner. */
private val CardMaxWidth = 480.dp

/**
 * A card of an addon's search: the 16:9 picture, the title, its second line, then one control row by [look]: the card's
 * button (with why it did not work above it), a ring with the server's words and «Cancel», or «Open». Everything the
 * addon says is shown as it comes. The card keeps the page's gutters itself.
 */
@Composable
fun SearchCardView(
    card: SearchCard,
    /** The absolute URL of [SearchCard.poster], or null. */
    imageUrl: String?,
    look: CardLook,
    onAction: () -> Unit,
    onCancel: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = PageGutter)
            .widthIn(max = CardMaxWidth)
            .fillMaxWidth()
            .clip(AntresolShapes.card)
            .background(AntresolColors.BackgroundRaised)
            .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.card)
            .testTag("search-card")
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ArtworkImage(
            url = imageUrl,
            // The title stands under the picture: not on it too while it loads.
            title = "",
            shape = AntresolShapes.smallCard,
            modifier = Modifier.fillMaxWidth().aspectRatio(AntresolMotion.BACKDROP_ASPECT),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.title, style = Antresol.typography.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            card.detail?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Antresol.typography.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        when (look) {
            is CardLook.Action -> {
                look.message?.let { Text(it, style = Antresol.typography.caption.copy(color = AntresolColors.Red)) }
                PrimaryPillButton(card.label, onClick = onAction, modifier = Modifier.fillMaxWidth().testTag("search-card-action"))
            }

            is CardLook.Open -> PrimaryPillButton(
                stringResource(UiR.string.card_open),
                onClick = onOpen,
                modifier = Modifier.fillMaxWidth().testTag("search-card-open"),
            )

            is CardLook.Progress -> Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WayRing(fraction = look.fraction, modifier = Modifier.size(36.dp))
                Text(
                    look.text.orEmpty(),
                    style = Antresol.typography.caption,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (look.cancellable) {
                    GlassPillButton(stringResource(UiR.string.way_cancel), onClick = onCancel, modifier = Modifier.testTag("search-card-cancel"))
                }
            }
        }
    }
}
