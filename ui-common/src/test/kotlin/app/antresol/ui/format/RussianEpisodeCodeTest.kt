package app.antresol.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** An episode is «С1 Э2» in every Russian text: «S1 E2» beside it in one row of buttons reads as another thing. */
class RussianEpisodeCodeTest {
    @Test
    fun russianTextsHaveNoLatinEpisodeCode() {
        val catalogues = listOf("ui-common", "tv", "mobile").map { File("../$it/src/main/res/values-ru/strings.xml") }
        assertTrue(catalogues.all { it.exists() })
        val latin = catalogues.flatMap { file -> file.readLines().filter { LATIN_CODE.containsMatchIn(it) }.map { it.trim() } }
        assertEquals("", latin.joinToString("\n"))
    }

    private companion object {
        val LATIN_CODE = Regex("""S%\d\\?\${'$'}d\W*E%\d\\?\${'$'}d""")
    }
}
