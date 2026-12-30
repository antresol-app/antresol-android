package app.antresol.ui.theme

import androidx.compose.ui.graphics.Color
import app.antresol.core.reading.ReaderTheme

/**
 * The page and text colours of the book reader's themes: the ones the reader page draws with (web/src/reader/prefs.ts
 * in the server's repository), needed here for what is around the page and for the theme cards.
 */
data class ReaderPageColors(val background: Color, val text: Color) {
    companion object {
        fun of(theme: ReaderTheme): ReaderPageColors = when (theme) {
            ReaderTheme.ORIGINAL -> ReaderPageColors(Color(0xFFFFFFFF), Color(0xFF1C1C1E))
            ReaderTheme.QUIET -> ReaderPageColors(Color(0xFF4A4A4D), Color(0xFFD4D4D6))
            ReaderTheme.PAPER -> ReaderPageColors(Color(0xFFF8F1E3), Color(0xFF3B2F22))
            ReaderTheme.BOLD -> ReaderPageColors(Color(0xFFFFFFFF), Color(0xFF000000))
            ReaderTheme.CALM -> ReaderPageColors(Color(0xFFEDE0C8), Color(0xFF4A3A26))
            ReaderTheme.FOCUS -> ReaderPageColors(Color(0xFFFFFBF0), Color(0xFF28241E))
            ReaderTheme.NIGHT -> ReaderPageColors(Color(0xFF000000), Color(0xFFD1D1D6))
        }
    }
}
