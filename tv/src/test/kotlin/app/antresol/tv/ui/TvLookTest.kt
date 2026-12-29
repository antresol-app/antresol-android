package app.antresol.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The look of focus and the margins of a page have names (`FocusLook`, `AntresolMotion`, `ScreenPaddingH`, `PageTop`). This reads
 * the TV's sources and fails on a value typed again, unless [ALLOWED] says why it stays. The list only gets shorter.
 */
class TvLookTest {
    private class Allowed(val path: String, val line: Regex, val reason: String)

    @Test
    fun screensTakeTheLookOfFocusAndTheMarginsFromTheirNames() {
        val root = File("src/main/kotlin")
        val files = root.walk().filter { it.extension == "kt" }.toList()
        assertTrue("no sources found from ${root.absolutePath}", files.size > 50)
        val used = mutableSetOf<Allowed>()
        val raw = mutableListOf<String>()
        for (file in files) {
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path.endsWith("/FocusLook.kt")) continue
            withoutComments(file.readText()).lines().forEachIndexed { index, line ->
                if (RULES.none { it.containsMatchIn(line) }) return@forEachIndexed
                val allowed = ALLOWED.firstOrNull { path.endsWith(it.path) && it.line.containsMatchIn(line) }
                if (allowed != null) used += allowed else raw += "$path:${index + 1}: ${line.trim()}"
            }
        }
        assertEquals("typed again: use the name", "", raw.joinToString("\n"))
        val stale = ALLOWED.filterNot { it in used }.map { "${it.path}: ${it.line.pattern} (${it.reason})" }
        assertEquals("entries of the allow list that match nothing", "", stale.joinToString("\n"))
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

        val ALLOWED = listOf(
            Allowed("comics/ComicReaderScreen.kt", Regex("""horizontal = 48\.dp|fade(In|Out)\(\)"""), "the comic reader is left as it is"),
        )
    }
}
