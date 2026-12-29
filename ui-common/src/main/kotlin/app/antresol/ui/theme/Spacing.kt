package app.antresol.ui.theme

import androidx.compose.ui.unit.dp

/**
 * The gaps of a page: margins, paddings and the space between things. The size of an icon, a button or a picture is its own
 * and not from here. `SpacingTest` counts the gaps typed as numbers and lets no new one in.
 */
object AntresolSpacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp

    /** The margin of a phone page. */
    val l = 16.dp

    /** The margin of a bottom sheet. */
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}
