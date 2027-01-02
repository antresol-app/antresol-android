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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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

/** How wide a cover stands beside the card's words (a book's, an album's). */
private val CoverWidth = 96.dp

/**
 * The aspect ratio of a card's cover by its `art`, when the cover stands beside the words: a book's 2:3, an album's
 * 1:1. Null: the 16:9 picture across the card.
 */
internal fun coverAspect(art: String?): Float? = when (art) {
    "portrait" -> AntresolMotion.POSTER_ASPECT
    "square" -> 1f
    else -> null
}

/** The author a drawn cover names: the card's second line («author · year») without its year. */
internal fun coverAuthor(detail: String?): String =
    detail.orEmpty().split(" · ").map { it.trim() }.filterNot { it.isEmpty() || YEAR.matches(it) }.joinToString(" · ")

private val YEAR = Regex("""\d{4}""")

/**
 * A card of an addon's search: the 16:9 picture (a book's or an album's cover beside the words instead), the title, its
 * second line, then one control row by [look]: the card's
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
        val cover = coverAspect(card.art)
        if (cover == null) {
            ArtworkImage(
                url = imageUrl,
                // The title stands under the picture: not on it too while it loads.
                title = "",
                shape = AntresolShapes.smallCard,
                modifier = Modifier.fillMaxWidth().aspectRatio(AntresolMotion.BACKDROP_ASPECT),
            )
            CardWords(card)
        } else {
            // A cover is drawn whole in its own frame, the words beside it: a book's cover cut to 16:9 shows no book.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Without a picture the cover is drawn with the title and the author on it, as a book's is.
                ArtworkImage(
                    url = imageUrl,
                    title = card.title,
                    author = coverAuthor(card.detail),
                    shape = AntresolShapes.smallCard,
                    // The words beside it say it: a screen reader hears them once. What is drawn inside is cleared too.
                    modifier = Modifier.width(CoverWidth).aspectRatio(cover).testTag("search-card-cover").clearAndSetSemantics {},
                )
                CardWords(card, Modifier.weight(1f), lines = 3)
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

/** The card's title and its second line. */
@Composable
private fun CardWords(card: SearchCard, modifier: Modifier = Modifier, lines: Int = 2) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(card.title, style = Antresol.typography.title, maxLines = lines, overflow = TextOverflow.Ellipsis)
        card.detail?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = Antresol.typography.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
