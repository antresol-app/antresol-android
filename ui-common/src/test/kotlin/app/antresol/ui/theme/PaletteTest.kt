package app.antresol.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Colours, type sizes and corner radii are named in the theme (this package); the apps take them from there. This reads
 * the main sources of every module and fails on a raw one, unless [ALLOWED] says why it stays.
 */
class PaletteTest {
    private class Allowed(val path: String, val line: Regex, val reason: String)

    @Test
    fun sourcesTakeColoursTypeAndShapesFromTheTheme() {
        val root = File("..")
        val files = MODULES.flatMap { module -> File(root, "$module/src/main").walk().filter { it.extension == "kt" || it.extension == "xml" }.toList() }
        assertTrue("no sources found from ${root.canonicalPath}", files.size > 100)

        val used = mutableSetOf<Allowed>()
        val raw = mutableListOf<String>()
        for (file in files) {
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path.startsWith(THEME)) continue
            val xml = file.extension == "xml"
            val rules = if (xml) XML_RULES else KOTLIN_RULES
            withoutComments(file.readText(), xml).lines().forEachIndexed { index, line ->
                if (rules.none { it.containsMatchIn(line) }) return@forEachIndexed
                val allowed = ALLOWED.firstOrNull { path.endsWith(it.path) && it.line.containsMatchIn(line) }
                if (allowed != null) used += allowed else raw += "$path:${index + 1}: ${line.trim()}"
            }
        }
        assertEquals("raw colours, sizes or radii: use a token of $THEME", "", raw.joinToString("\n"))
        val stale = ALLOWED.filterNot { it in used }.map { "${it.path}: ${it.line.pattern} (${it.reason})" }
        assertEquals("entries of the allow list that match nothing", "", stale.joinToString("\n"))
    }

    /** [text] with its comments blanked, line numbers kept. */
    private fun withoutComments(text: String, xml: Boolean): String {
        val block = if (xml) Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL) else Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
        val blanked = block.replace(text) { "\n".repeat(it.value.count { c -> c == '\n' }) }
        return if (xml) blanked else blanked.replace(Regex("(?<![:\"])//.*"), "")
    }

    private companion object {
        val MODULES = listOf("core", "ui-common", "tv", "mobile")
        const val THEME = "ui-common/src/main/kotlin/app/antresol/ui/theme/"

        val KOTLIN_RULES = listOf(
            Regex("""\bColor\(\s*(0x|\d|red\s*=)"""),
            Regex("""\bColor\.(White|Black|Red|Green|Blue|Yellow|Cyan|Magenta|Gray|DarkGray|LightGray)\b"""),
            Regex("""Color\.(WHITE|BLACK|RED|GREEN|BLUE|YELLOW|CYAN|MAGENTA|GRAY|DKGRAY|LTGRAY)\b"""),
            Regex("""\b(parseColor|toColorInt)\b"""),
            Regex("""\b0x[Ff]{2}[0-9A-Fa-f]{6}\b"""),
            Regex("""#[0-9a-fA-F]{6}\b|\brgba?\(\d"""),
            Regex("""(?<![\d.])(?!0\.sp)\d+(\.\d+)?\.sp\b"""),
            Regex("""\b(RoundedCornerShape|CutCornerShape)\(\s*\d"""),
        )
        val XML_RULES = listOf(
            Regex("""(?<!&)#[0-9a-fA-F]{3,8}\b"""),
            Regex("""@android:color/(?!transparent)"""),
        )

        val ALLOWED = listOf(
            // The web page a phone opens from the TV's setup code: plain CSS, served by :core, which has no Compose.
            Allowed("core/tvsetup/TvSetupPage.kt", Regex("#[0-9a-fA-F]{3,8}|rgba"), "CSS of the setup page"),
            Allowed("components/AntresolIcons.kt", Regex("""SolidColor\(Color\.Black\)"""), "icon outline, tinted where drawn"),
            Allowed("components/WayIcons.kt", Regex("""SolidColor\(Color\.Black\)"""), "icon outline, tinted where drawn"),
            Allowed("tv/ui/components/TvIcons.kt", Regex("""SolidColor\(Color\.Black\)"""), "icon outline, tinted where drawn"),
            Allowed("mobile/ui/components/MobileIcons.kt", Regex("""SolidColor\(Color\.Black\)"""), "icon outline, tinted where drawn"),
            Allowed("components/QrCodeImage.kt", Regex("""Color\.(White|Black)"""), "a camera needs black on white"),
            Allowed("tv/ui/nowplaying/NowPlayingScreen.kt", Regex("""(topFraction|bottomFraction|top > 0\.dp).*Color\.Black"""), "alpha mask, not a colour"),
            Allowed("mobile/ui/home/Hero.kt", Regex("""BlendMode\.DstIn"""), "alpha mask, not a colour"),
            Allowed("mobile/ui/shell/BottomBar.kt", Regex("""ambientColor = Color\.Black"""), "the shadow of the floating bar"),
            Allowed("res/drawable/ic_launcher_background.xml", Regex("#FF(3A1C8C|9B2FC9)"), "brand tile of the launcher icon"),
            Allowed("res/drawable/ic_notification.xml", Regex("#FFFFFFFF"), "a notification icon is white, as Android asks"),
            Allowed("res/values/themes.xml", Regex("@android:color/black"), "the window before Compose draws"),
        )
    }
}
