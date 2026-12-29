package app.antresol.tv.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/**
 * For the places that show words nobody moved to (a notice), and those that move a highlight of their own instead of focus (the live player's buttons and lists, the key
 * panels): a screen reader says [text], what is highlighted, each time it changes. It goes on a line that is shown
 * anyway (the list's title); null: nothing is highlighted.
 */
fun Modifier.announces(text: String?): Modifier = if (text == null) {
    this
} else {
    semantics {
        liveRegion = LiveRegionMode.Polite
        contentDescription = text
    }
}
