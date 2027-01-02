package app.antresol.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.antresol.core.model.Card
import app.antresol.core.model.Kind
import app.antresol.ui.image.AntresolImageLoader
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolGradients
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.theme.AntresolSpacing
import coil.compose.AsyncImage
import coil.request.ImageRequest

/**
 * Artwork with the Antresol fallback: the title on a gradient (like the web app's title overlay) is
 * drawn under the image and stays there until the image has loaded, so a crossfade never fades in
 * from an empty box and a failed or missing image ([url] null) keeps the placeholder. Boxes narrower
 * than [COMPACT_ARTWORK] (list thumbnails, the mini player) show the title's initial instead of an
 * ellipsised title. Load [url] with the image loader from
 * [app.antresol.ui.image.AntresolImageLoader], which adds the Bearer header.
 */
@Composable
fun ArtworkImage(
    url: String?,
    title: String,
    modifier: Modifier = Modifier,
    shape: Shape = AntresolShapes.card,
    contentScale: ContentScale = ContentScale.Crop,
    /**
     * Shown when [url] fails (an episode's frame the server is busy making answers 503). The next
     * composition of this artwork (a later visit) asks for [url] again; failures are not cached.
     */
    fallbackUrl: String? = null,
    /**
     * The artwork has about the box's shape (a poster in a poster tile), so the server's copy only has
     * to be the box's larger side. False for a picture that may be much wider than the box (an
     * episode's still in a poster tile, `MediaUrls.artworkFitsTile`): it is asked for at its cut width.
     */
    fitsBox: Boolean = true,
    /** Not null for a book or an album: without a picture it is drawn as a cover, see [ArtworkTitle]. */
    author: String? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    var failed by remember(url) { mutableStateOf(false) }
    val model = if (failed && fallbackUrl != null) fallbackUrl else url
    var loaded by remember(model) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(AntresolColors.BackgroundElevated)
            .background(AntresolGradients.placeholder(title)),
    ) {
        if (!loaded) ArtworkTitle(title, Modifier.matchParentSize(), author)
        if (model != null) {
            val context = LocalContext.current
            // Tile artwork sits in a box of about its own shape, so the server's copy only has to be the box's larger side.
            val request = remember(model, context, fitsBox) {
                ImageRequest.Builder(context).data(model).setParameter(AntresolImageLoader.FITS_BOX, fitsBox, memoryCacheKey = null).build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = contentScale,
                onSuccess = { loaded = true },
                onError = {
                    loaded = false
                    if (model == url) failed = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        overlay()
    }
}

/**
 * The placeholder's text: the title's initial in the middle of a box narrower than
 * [COMPACT_ARTWORK], else the title at the bottom. Which one is decided when the box is measured,
 * and only that one is measured: no subcomposition (`BoxWithConstraints`) in every tile.
 *
 * With an [author] (a book or an album; "" when it is not known) the box is a cover instead, see [DrawnCover].
 */
@Composable
fun ArtworkTitle(title: String, modifier: Modifier, author: String? = null) {
    if (author != null) {
        DrawnCover(title.trim(), author.trim(), modifier)
        return
    }
    Layout(
        content = {
            Text(text = title.trim().take(1).uppercase(), style = Antresol.typography.title)
            Text(
                text = title,
                style = Antresol.typography.title,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
                modifier = Modifier.padding(12.dp),
            )
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val compact = constraints.maxWidth < COMPACT_ARTWORK.roundToPx()
        val text = measurables[if (compact) 0 else 1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (compact) {
                text.place((constraints.maxWidth - text.width) / 2, (constraints.maxHeight - text.height) / 2)
            } else {
                text.placeRelative(0, constraints.maxHeight - text.height)
            }
        }
    }
}

/**
 * The cover of a book or an album that has no picture, as Apple Books draws one: the title and, smaller, the author in the
 * middle of the gradient. The title takes the largest size at which it stands whole in at most [COVER_TITLE_LINES] lines
 * with no word cut in two; one too long for the smallest size ends in an ellipsis.
 */
@Composable
private fun DrawnCover(title: String, author: String, modifier: Modifier) {
    val typography = Antresol.typography
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // In pixels, as above: a box of exactly this width is measured a fraction of a dp narrower at many densities.
        if (constraints.maxWidth < with(LocalDensity.current) { COMPACT_ARTWORK.roundToPx() }) {
            Text(text = title.take(1).uppercase(), style = typography.title)
            return@BoxWithConstraints
        }
        // Less above and below than at the sides: the words are centred, and a square has little height to spare.
        val side = AntresolSpacing.s
        val edge = AntresolSpacing.xs
        val gap = AntresolSpacing.xs
        val density = LocalDensity.current
        val byStyle = typography.badge.copy(
            color = AntresolColors.LabelSecondary,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
        )
        val titleStyle = remember(title, author, constraints, typography, density) {
            with(density) {
                val width = (constraints.maxWidth - 2 * side.roundToPx()).coerceAtLeast(0)
                val words = Constraints(maxWidth = width)
                val by = if (author.isEmpty()) {
                    0
                } else {
                    measurer.measure(author, byStyle, TextOverflow.Ellipsis, maxLines = COVER_AUTHOR_LINES, constraints = words).size.height + gap.roundToPx()
                }
                val room = constraints.maxHeight - 2 * edge.roundToPx() - by
                val largest = typography.title.fontSize.value.toInt()
                val smallest = typography.badge.fontSize.value.toInt()
                fun style(size: Int) = typography.title.copy(fontSize = size.sp, lineHeight = (size * COVER_LINE_HEIGHT).sp, textAlign = TextAlign.Center)
                val whole = (largest downTo smallest).map(::style).firstOrNull { style ->
                    val laid = measurer.measure(title, style, TextOverflow.Ellipsis, maxLines = COVER_TITLE_LINES, constraints = words)
                    !laid.hasVisualOverflow && laid.size.height <= room && !laid.cutsAWord(title)
                }
                if (whole != null) {
                    whole to COVER_TITLE_LINES
                } else {
                    val small = style(smallest)
                    small to (room / small.lineHeight.roundToPx().coerceAtLeast(1)).coerceIn(1, COVER_TITLE_LINES)
                }
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = side, vertical = edge),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            // Not `Text`: it would add the theme's own text style to the one that was measured.
            BasicText(title, style = titleStyle.first, maxLines = titleStyle.second, overflow = TextOverflow.Ellipsis)
            if (author.isNotEmpty()) BasicText(author, style = byStyle, maxLines = COVER_AUTHOR_LINES, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A line of [text] ends inside a word: the word is wider than the cover at this size. */
private fun TextLayoutResult.cutsAWord(text: String): Boolean = (0 until lineCount - 1).any { line ->
    val end = getLineEnd(line)
    end in 1 until text.length && !text[end - 1].isWhitespace() && text[end - 1] != '-' && !text[end].isWhitespace()
}

private const val COVER_TITLE_LINES = 4
private const val COVER_AUTHOR_LINES = 2
private const val COVER_LINE_HEIGHT = 1.2f

/** The author a drawn cover of this card names: a book's or an album's second line; null: the card is no such cover. */
val Card.drawnCoverAuthor: String?
    get() = if (kind == Kind.BOOK || kind == Kind.AUDIOBOOK || kind == Kind.ALBUM) subtitle else null

/** Artwork narrower than this shows the title's initial rather than the title. */
private val COMPACT_ARTWORK = 96.dp

/** A thin white progress capsule on a translucent track. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(AntresolShapes.pill)
            .background(AntresolColors.FillPrimary),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(AntresolShapes.pill)
                .background(AntresolColors.Label),
        )
    }
}
