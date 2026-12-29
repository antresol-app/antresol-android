package app.antresol.tv.ui.components

import androidx.compose.ui.unit.dp
import androidx.tv.material3.Glow
import app.antresol.ui.theme.AntresolColors

/**
 * How an element shows that it has focus: the width of its white ring and the light around it. (Its growth is in
 * `AntresolMotion`.) `TvLookTest` lets no screen type its own.
 */
object FocusLook {
    val CardRing = 2.5.dp
    val CardGlow = Glow(elevationColor = AntresolColors.FocusGlow.copy(alpha = 0.25f), elevation = 16.dp)

    /** The tiles of the search page. */
    val TileRing = 3.dp

    /** Pills, switches and the buttons over a video. */
    val PillGlow = Glow(elevationColor = AntresolColors.FocusGlow.copy(alpha = 0.35f), elevation = 12.dp)

    /** The round buttons of the top bar and the rows of found servers. */
    val SmallGlow = Glow(elevationColor = AntresolColors.FocusGlow.copy(alpha = 0.3f), elevation = 10.dp)
    val SmallAvatarRing = 2.dp

    /** The faces of «Who's watching?». */
    val AvatarRing = 3.dp
    val AvatarGlow = Glow(elevationColor = AntresolColors.FocusGlow.copy(alpha = 0.3f), elevation = 18.dp)
}
