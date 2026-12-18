package app.antresol.mobile.ui.components

import androidx.compose.ui.unit.dp
import app.antresol.ui.components.TitleLogoBox

/**
 * The boxes a title's logo fits on the phone and tablet apps (the iPhone app's `Tokens.Card.logoWidth`,
 * `logoHeight` and `logoHeightPage`: 360 × 96 on the hero, 110 tall on a title page). A logo is scaled to the largest
 * size of its own shape inside its box, so a wide one is as wide as the box and a squarer one as tall.
 */
object TitleLogoSizes {
    /** The Home hero: a little taller than the two lines (73 dp) of the 34 sp title it stands for. */
    val hero = TitleLogoBox(maxWidth = 360.dp, maxHeight = 96.dp)

    /** The Home hero of a phone on its side: the title is one line there (and the buttons sit beside it). */
    val heroShort = TitleLogoBox(maxWidth = 280.dp, maxHeight = 56.dp)

    /** The header of a title page. */
    val page = TitleLogoBox(maxWidth = 360.dp, maxHeight = 110.dp)
}
