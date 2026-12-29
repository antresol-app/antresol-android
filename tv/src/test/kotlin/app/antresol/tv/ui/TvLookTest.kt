package app.antresol.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The look of focus and the margins of a page have names (`FocusLook`, `AntresolMotion`, `ScreenPaddingH`, `PageTop`). This reads
 * the TV's sources and fails on a value typed again.
 */
class TvLookTest {
    @Test
    fun screensTakeTheLookOfFocusAndTheMarginsFromTheirNames() {
        val root = File("src/main/kotlin")
        val files = root.walk().filter { it.extension == "kt" }.toList()
        assertTrue("no sources found from ${root.absolutePath}", files.size > 50)
        val raw = mutableListOf<String>()
        for (file in files) {
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path.endsWith("/FocusLook.kt")) continue
            withoutComments(file.readText()).lines().forEachIndexed { index, line ->
                if (RULES.any { it.containsMatchIn(line) }) raw += "$path:${index + 1}: ${line.trim()}"
            }
        }
        assertEquals("typed again: use the name", "", raw.joinToString("\n"))
    }

    @Test
    fun theLookOfATileMayNotBeTyped() {
        fun caught(line: String) = RULES.any { it.containsMatchIn(line) }
        for (line in listOf("focusedEdgeWidth = 2.5.dp,", "glowRadius = 16.dp,", "glow = AntresolColors.FocusGlow.copy(alpha = 0.25f),", "focusedScale = 1.04f,", "Glow(AntresolColors.Label, 12.dp)")) {
            assertTrue(line, caught(line))
        }
        for (line in listOf("focusedEdgeWidth = FocusLook.CardRing,", "glowRadius = FocusLook.CardGlow.elevation,", "val glowRadius: Dp = 0.dp,", "drawGlow(outline)")) {
            assertFalse(line, caught(line))
        }
    }

    /** [text] with its comments blanked, line numbers kept. */
    private fun withoutComments(text: String): String =
        Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL).replace(text) { "\n".repeat(it.value.count { c -> c == '\n' }) }.replace(Regex("(?<![:\"])//.*"), "")

    private companion object {
        val RULES = listOf(
            // The light, the ring and the growth of a focused element.
            Regex("""\bFocusGlow\b"""),
            Regex("""focusedBorder = .*BorderStroke\(\s*\d"""),
            Regex("""focusedScale = (?!1f)\d"""),
            Regex("""\b(focusedEdgeWidth|glowRadius) = \d"""),
            Regex("""\bGlow\("""),
            // The page's margins.
            Regex("""\b(horizontal|start|end) = 48\.dp"""),
            Regex("""\btop = (76|84)\.dp"""),
            // A fade without the app's timing.
            Regex("""\bfade(In|Out)\(\)"""),
        )
    }
}
