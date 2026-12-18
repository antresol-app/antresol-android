package app.antresol.tv.ui.components

import androidx.compose.ui.unit.dp
import app.antresol.ui.components.TitleLogoBox

/**
 * The boxes a title's logo fits on the 960 × 540 dp TV canvas, where the title is 46 sp and the page's text column
 * 620 dp wide. A logo is scaled to the largest size of its own shape inside its box, so a wide one is as wide as the
 * box and a squarer one as tall.
 */
object TitleLogoSizes {
    /** The Home hero: a little taller than the two lines of the title it stands for (97 dp). */
    val hero = TitleLogoBox(maxWidth = 420.dp, maxHeight = 110.dp)

    /** The header of a title page. */
    val page = TitleLogoBox(maxWidth = 420.dp, maxHeight = 120.dp)
}
