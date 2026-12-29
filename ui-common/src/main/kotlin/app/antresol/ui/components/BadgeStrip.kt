package app.antresol.ui.components

import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import app.antresol.ui.format.Badges
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import kotlin.math.roundToInt

/**
 * What [BadgeRow] shows, drawn by one element for the tiles of long lists: a row of [Badge]s is a flow layout, a row, an
 * icon with a composition of its own and a text for every badge, a good part of a tile. A library has few different
 * badges, so each is laid out once and then only drawn.
 */
@Composable
fun BadgeStrip(badges: List<String>, modifier: Modifier = Modifier, max: Int = 3) {
    if (badges.isEmpty()) return
    val style = Antresol.typography.badge
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val chips = remember(badges, max, style, density, fonts) { Badges.ordered(badges).take(max).map { chip(it, style, density, fonts) } }
    val places = remember(chips) { IntArray(chips.size * 2) }
    Spacer(
        modifier
            .semantics { contentDescription = chips.joinToString { it.text } }
            .layout { measurable, constraints ->
                // Onto a second line in a narrow card, as the flow row does.
                var x = 0
                var y = 0
                var width = 0
                var line = 0
                chips.forEachIndexed { i, chip ->
                    if (x > 0 && x + chip.width > constraints.maxWidth) {
                        x = 0
                        y += line + BadgeSizes.LineGap.roundToPx()
                        line = 0
                    }
                    places[i * 2] = x
                    places[i * 2 + 1] = y
                    width = maxOf(width, x + chip.width)
                    x += chip.width + BadgeSizes.Gap.roundToPx()
                    line = maxOf(line, chip.height)
                }
                val w = constraints.constrainWidth(width)
                val h = constraints.constrainHeight(y + line)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(w, h) { placeable.place(0, 0) }
            }
            .drawBehind { chips.forEachIndexed { i, chip -> drawChip(chip, places[i * 2].toFloat(), places[i * 2 + 1].toFloat()) } },
    )
}

private class Chip(val text: String, val icon: List<IconPath>?, val iconSize: Int, val words: TextLayoutResult?, val wordsAt: Int, val width: Int, val height: Int)

private data class ChipKey(val text: String, val style: TextStyle, val density: Float, val fontScale: Float)

private val laidOut = LruCache<ChipKey, Chip>(64)

private fun chip(text: String, style: TextStyle, density: Density, fonts: FontFamily.Resolver): Chip {
    val key = ChipKey(text, style, density.density, density.fontScale)
    laidOut[key]?.let { return it }
    return with(density) {
        val label = BadgeLabel.of(text)
        val icon = label.icon
        val iconSize = if (icon == null) 0 else (style.fontSize.toDp() * 1.1f).roundToPx()
        val words = label.shown.takeIf { it.isNotEmpty() }
            ?.let { TextMeasurer(fonts, density, LayoutDirection.Ltr, 0).measure(it, style.copy(color = AntresolColors.LabelSecondary), maxLines = 1) }
        val side = BadgeSizes.Side.roundToPx()
        val wordsAt = side + iconSize + if (icon != null && words != null) BadgeSizes.IconGap.roundToPx() else 0
        val padding = BadgeSizes.Padding.roundToPx() * 2
        Chip(
            text = text,
            icon = icon?.let(::iconPaths),
            iconSize = iconSize,
            words = words,
            wordsAt = wordsAt,
            width = wordsAt + (words?.size?.width ?: 0) + side,
            height = maxOf(style.lineHeight.toDp().roundToPx(), iconSize, words?.size?.height ?: 0) + padding,
        ).also { laidOut.put(key, it) }
    }
}

private fun DrawScope.drawChip(chip: Chip, x: Float, y: Float) {
    val size = Size(chip.width.toFloat(), chip.height.toFloat())
    val round = 6.dp.toPx()
    drawRoundRect(AntresolColors.FillTertiary, Offset(x, y), size, CornerRadius(round))
    val line = 1.dp.toPx()
    drawRoundRect(
        AntresolColors.Hairline,
        Offset(x + line / 2, y + line / 2),
        Size(size.width - line, size.height - line),
        CornerRadius(round - line / 2),
        style = Stroke(line),
    )
    chip.icon?.let { paths ->
        val side = BadgeSizes.Side.roundToPx()
        val by = chip.iconSize / ICON_VIEWPORT
        withTransform({
            translate(x + side, y + ((chip.height - chip.iconSize) / 2f).roundToInt())
            scale(by, by, Offset.Zero)
        }) {
            paths.forEach { path ->
                if (path.filled) drawPath(path.path, AntresolColors.LabelSecondary)
                path.stroke?.let { drawPath(path.path, AntresolColors.LabelSecondary, style = it) }
            }
        }
    }
    chip.words?.let { drawText(it, topLeft = Offset(x + chip.wordsAt, y + ((chip.height - it.size.height) / 2f).roundToInt())) }
}

private class IconPath(val path: Path, val filled: Boolean, val stroke: Stroke?)

/** [AntresolIcons] are drawn on a square of this side. */
private const val ICON_VIEWPORT = 24f

/** The icon's own paths: `AntresolIcons` have no groups, and only one colour. */
private fun iconPaths(icon: ImageVector): List<IconPath> = icon.root.filterIsInstance<VectorPath>().map {
    IconPath(
        path = PathParser().addPathNodes(it.pathData).toPath(),
        filled = it.fill != null,
        stroke = if (it.stroke == null) null else Stroke(it.strokeLineWidth, it.strokeLineMiter, it.strokeLineCap, it.strokeLineJoin),
    )
}
