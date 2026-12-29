package app.antresol.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The apps call things in Russian as the web app does: an episode is «С1, Э2» (not «S1 E2» beside it in one row of
 * buttons), the list is «Хочу посмотреть», the shelf «медиатека», a musician «артист».
 */
class RussianEpisodeCodeTest {
    private fun lines(): List<String> {
        val catalogues = listOf("ui-common", "tv", "mobile").map { File("../$it/src/main/res/values-ru/strings.xml") }
        assertTrue(catalogues.all { it.exists() })
        return catalogues.flatMap { file -> file.readLines().map { "${file.parentFile.parentFile.parentFile.parentFile.parentFile.name}: ${it.trim()}" } }
    }

    private fun none(pattern: Regex) = assertEquals("", lines().filter { pattern.containsMatchIn(it) }.joinToString("\n"))

    @Test
    fun russianTextsHaveNoLatinEpisodeCode() = none(Regex("""S%\d\\?\${'$'}d\W*E%\d\\?\${'$'}d"""))

    @Test
    fun theRussianEpisodeCodeHasItsComma() = none(Regex("""С%\d\${'$'}d(?!, Э%)"""))

    @Test
    fun russianTextsUseTheWordsOfTheWebApp() = none(Regex("буду смотреть|исполнител|библиотек", RegexOption.IGNORE_CASE))
}
