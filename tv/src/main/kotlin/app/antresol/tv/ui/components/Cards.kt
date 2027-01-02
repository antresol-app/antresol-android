package app.antresol.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.antresol.core.api.MediaUrls
import app.antresol.core.model.Card
import app.antresol.core.model.Kind
import app.antresol.tv.ui.LocalMediaUrls
import app.antresol.ui.R
import app.antresol.ui.components.ArtworkTitle
import app.antresol.ui.components.BadgeStrip
import app.antresol.ui.components.ProgressBar
import app.antresol.ui.components.WatchedMarkOverlay
import app.antresol.ui.components.WatchedStyle
import app.antresol.ui.components.drawnCoverAuthor
import app.antresol.ui.components.tileImage
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolGradients
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Card geometry on the 960 dp TV canvas. */
object CardSizes {
    val posterWidth: Dp = 124.dp
    val squareWidth: Dp = 148.dp
    val wideWidth: Dp = 252.dp
}

/** How a card is drawn in a shelf, by [Card.kind]. */
enum class CardShape(/** The width of the artwork over its height. */ val aspect: Float) {
    Poster(AntresolMotion.POSTER_ASPECT),
    Square(1f),
    Round(1f),
    Wide(AntresolMotion.BACKDROP_ASPECT),
}

fun Card.defaultShape(): CardShape = when (kind) {
    Kind.ALBUM, Kind.PLAYLIST -> CardShape.Square
    Kind.ARTIST -> CardShape.Round
    else -> CardShape.Poster
}

/**
 * A focusable artwork card with the caption below it (title, subtitle or year, badges), like the
 * web shelves. Focus lifts it by 1.04 with a white edge and a soft glow. A watched card has its
 * artwork dimmed and the eye in the corner. [surfaceModifier] goes on the focusable artwork (use it
 * for focus requesters).
 */
@Composable
fun MediaCard(
    card: Card,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    surfaceModifier: Modifier = Modifier,
    shape: CardShape = card.defaultShape(),
    showBadges: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val urls = LocalMediaUrls.current
    val width = when (shape) {
        CardShape.Poster -> CardSizes.posterWidth
        CardShape.Square, CardShape.Round -> CardSizes.squareWidth
        CardShape.Wide -> CardSizes.wideWidth
    }
    val outline: Shape = if (shape == CardShape.Round) CircleShape else AntresolShapes.card
    val image = when (shape) {
        // An episode shows its own picture, not the series backdrop every episode shares.
        CardShape.Wide -> urls?.image(card.wideImage)
        else -> urls?.image(card.poster)
    }
    val focus = remember { TileFocus() }
    Column(
        modifier = modifier.width(width),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The caption is outside the focusable artwork (which is named by the title): the rest of it goes with it.
        val spoken = listOfNotNull(
            (card.viewerLine ?: card.subtitle.ifBlank { card.year?.toString().orEmpty() }).ifBlank { null },
            if (card.watched) stringResource(R.string.detail_watched) else card.progress.takeIf { it > 0.0 }?.let { stringResource(R.string.family_percent, (it * 100).roundToInt()) },
            card.badges.take(2).takeIf { showBadges && it.isNotEmpty() }?.joinToString(),
        ).joinToString()
        CardSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            outline = outline,
            focus = focus,
            label = card.title,
            modifier = surfaceModifier
                .semantics { if (spoken.isNotEmpty()) stateDescription = spoken }
                .fillMaxWidth()
                .aspectRatio(shape.aspect),
        ) {
            TileArtwork(
                url = image,
                title = card.title,
                author = card.drawnCoverAuthor,
                shape = outline,
                fallbackUrl = if (shape == CardShape.Wide) urls?.image(card.wideFallback) else null,
                fitsBox = MediaUrls.artworkFitsTile(card.kind, wideTile = shape == CardShape.Wide),
                alpha = { WatchedStyle.artworkAlpha(card.watched, focus.focused) },
            )
            // Over the dimmed artwork, at full strength.
            if (card.watched) {
                WatchedMarkOverlay()
            } else if (card.progress > 0.0) {
                ProgressBar(
                    fraction = card.progress.toFloat(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                )
            }
        }
        CardCaption(card, focus, showBadges, centered = shape == CardShape.Round)
    }
}

/**
 * The card's picture over its placeholder (as `ArtworkImage`, made for grids: see [tileImage]). The placeholder's title is
 * composed only when the picture is missing or late: most come at once, and a title nobody sees costs as much as the caption.
 */
@Composable
private fun TileArtwork(url: String?, title: String, author: String?, shape: Shape, fallbackUrl: String?, fitsBox: Boolean, alpha: () -> Float) {
    var failed by remember(url) { mutableStateOf(false) }
    val model = if (failed && fallbackUrl != null) fallbackUrl else url
    var missing by remember(model) { mutableStateOf(model == null) }
    // Read when drawing only.
    val shown = remember(model) { mutableStateOf(false) }
    if (model != null) {
        LaunchedEffect(model) {
            delay(PLACEHOLDER_TITLE_MS)
            if (!shown.value) missing = true
        }
    }
    val gradient = remember(title) { AntresolGradients.placeholder(title) }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { if (!shown.value) drawOutline(shape.createOutline(size, layoutDirection, this), gradient, alpha = alpha()) }
            .tileImage(
                url = model,
                shape = shape,
                fitsBox = fitsBox,
                alpha = alpha,
                onShown = {
                    shown.value = true
                    missing = false
                },
                onFailed = {
                    if (model == url) failed = true
                    missing = true
                },
            ),
    ) {
        if (missing) ArtworkTitle(title, Modifier.matchParentSize().graphicsLayer { this.alpha = alpha() }, author)
    }
}

/** How long a tile waits for its picture before its title stands in for it. */
private const val PLACEHOLDER_TITLE_MS = 300L

/** The focusable artwork frame of every card: 1.04 lift, white edge and soft glow on focus. [label]: see [TileSurface]. */
@Composable
fun CardSurface(
    onClick: () -> Unit,
    outline: Shape,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    focus: TileFocus = remember { TileFocus() },
    label: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    TileSurface(
        onClick = onClick,
        onLongClick = onLongClick?.let { longClick ->
            {
                // Whether this card still has focus, for the held-OK guard of its long press.
                HeldKeyGuard.arm { focus.focused }
                longClick()
            }
        },
        look = if (outline === CircleShape) RoundCardLook else if (outline === AntresolShapes.card) CardLook else cardLook(outline),
        modifier = modifier,
        focus = focus,
        label = label,
        content = content,
    )
}

private fun cardLook(outline: Shape) = TileLook(
    shape = outline,
    fill = AntresolColors.BackgroundElevated,
    focusedScale = AntresolMotion.CARD_FOCUS_SCALE,
    edge = AntresolColors.Hairline,
    edgeWidth = 1.dp,
    focusedEdge = AntresolColors.Label,
    focusedEdgeWidth = FocusLook.CardRing,
    glow = FocusLook.CardGlow.elevationColor,
    glowRadius = FocusLook.CardGlow.elevation,
)

private val CardLook = cardLook(AntresolShapes.card)
private val RoundCardLook = cardLook(CircleShape)

private val CaptionTitle = AntresolColors.Label.copy(alpha = 0.88f)

@Composable
private fun CardCaption(card: Card, focus: TileFocus, showBadges: Boolean, centered: Boolean) {
    val typography = Antresol.typography
    Column(
        // The tile says all of it.
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(
            text = card.title,
            style = typography.title,
            color = { if (focus.focused) AntresolColors.Label else CaptionTitle },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // A member's place on the Family's «Продолжить» («Anna · 0:43»), else the context line, else the year.
        val secondary = card.viewerLine ?: card.subtitle.ifBlank { card.year?.toString().orEmpty() }
        if (secondary.isNotEmpty()) {
            BasicText(text = secondary, style = typography.body, color = { AntresolColors.LabelSecondary }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showBadges && card.badges.isNotEmpty()) {
            BadgeStrip(card.badges, max = 2, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
