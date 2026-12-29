package app.antresol.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Paddings and gaps come from [AntresolSpacing], see-through colours from the theme. The apps were written before there was a
 * scale, so what is there is counted: the number may only go down. Lower it when a screen moves to the tokens.
 */
class SpacingTest {
    @Test
    fun noNewPaddingsAndGapsInNumbers() = assertAtMost(PADDINGS, "paddings and gaps in numbers: use AntresolSpacing") { literalGaps(it) }

    @Test
    fun noNewSeeThroughColoursOnTheSpot() = assertAtMost(ALPHAS, "colours with an alpha of their own: name them in AntresolColors") { text ->
        LITERAL_ALPHA.findAll(text).count()
    }

    @Test
    fun onlyTheNumbersOfPaddingsAndGapsAreCounted() {
        assertEquals(3, literalGaps("Modifier.padding(start = PageGutter, end = 4.dp, bottom = 8.dp).size(40.dp); spacedBy(12.dp)"))
        assertEquals(1, literalGaps("PaddingValues(\n    bottom = bottom.calculateBottomPadding() + 16.dp,\n)"))
        assertEquals(2, literalGaps("Spacer(Modifier.height(8.dp)); Spacer(Modifier.width(if (a) 4.dp else 0.dp))"))
        assertEquals(0, literalGaps("Modifier.padding(AntresolSpacing.s).height(4.dp).border(1.dp, x)"))
    }

    private fun assertAtMost(limits: Map<String, Int>, what: String, count: (String) -> Int) {
        val found = limits.keys.associateWith { module ->
            val files = File("../$module/src/main").walk().filter { it.extension == "kt" && "/ui/theme/" !in it.invariantSeparatorsPath }.toList()
            assertTrue("no sources of $module", files.size > 20)
            files.sumOf { count(it.readText().replace(COMMENT, "")) }
        }
        for ((module, limit) in limits) assertTrue("$module: ${found[module]} $what (at most $limit)", found.getValue(module) <= limit)
    }

    /** The `N.dp` (0 aside) among the arguments of the calls that make room. */
    private fun literalGaps(text: String): Int = CALL.findAll(text).sumOf { call ->
        var depth = 1
        var end = call.range.last + 1
        while (end < text.length && depth > 0) {
            if (text[end] == '(') depth++ else if (text[end] == ')') depth--
            end++
        }
        LITERAL_DP.findAll(text.substring(call.range.last + 1, end)).count()
    }

    private companion object {
        val PADDINGS = mapOf("mobile" to 469, "ui-common" to 16)
        val ALPHAS = mapOf("mobile" to 29, "ui-common" to 6)

        val COMMENT = Regex("/\\*.*?\\*/|(?<![:\"])//[^\\n]*", RegexOption.DOT_MATCHES_ALL)
        val CALL = Regex("""(\.padding|\bspacedBy|\bPaddingValues|\bSpacer)\(""")
        val LITERAL_DP = Regex("""(?<![\w.])(?!0\.dp)\d+(\.\d+)?\.dp\b""")
        val LITERAL_ALPHA = Regex("""\.copy\([^()]*\balpha = \d""")
    }
}
