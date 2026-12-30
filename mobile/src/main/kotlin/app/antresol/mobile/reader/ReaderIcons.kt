package app.antresol.mobile.reader

import androidx.compose.ui.graphics.vector.ImageVector
import app.antresol.ui.components.lineIcon

/** The book reader's own line icons. */
internal object ReaderIcons {
    val Contents: ImageVector = lineIcon("Contents") {
        for (y in listOf(6.5f, 12f, 17.5f)) {
            moveTo(9f, y)
            lineTo(19.5f, y)
            moveTo(4.5f, y)
            lineTo(5f, y)
        }
    }

    /** A large «A» and a small one. */
    val TextSize: ImageVector = lineIcon("TextSize") {
        moveTo(2.5f, 18.5f)
        lineTo(8.5f, 5.5f)
        lineTo(14.5f, 18.5f)
        moveTo(4.8f, 14f)
        lineTo(12.2f, 14f)
        moveTo(14.5f, 18.5f)
        lineTo(18f, 10.5f)
        lineTo(21.5f, 18.5f)
        moveTo(15.9f, 15.8f)
        lineTo(20.1f, 15.8f)
    }

    val ChevronRight: ImageVector = lineIcon("ChevronRight") {
        moveTo(9.5f, 5.5f)
        lineTo(16f, 12f)
        lineTo(9.5f, 18.5f)
    }
}
