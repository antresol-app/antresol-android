package app.antresol.core.reading

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** The book formats the shared reader page opens (PDF and comics have readers of their own). */
val TEXT_BOOK_FORMATS: Set<String> = setOf("EPUB", "FB2", "MOBI", "AZW3")

/** A theme of the reader page ([key] is its name there). [NIGHT] is never picked: it is how a light theme draws in the dark. */
enum class ReaderTheme(val key: String) {
    ORIGINAL("original"), QUIET("quiet"), PAPER("paper"), BOLD("bold"), CALM("calm"), FOCUS("focus"), NIGHT("night");

    companion object {
        /** What can be picked, in the order of the other apps. */
        val choices: List<ReaderTheme> = entries - NIGHT
    }
}

/** The page's two fonts that differ on Android: it has no Iowan, which falls back to the same serif as Georgia. */
enum class ReaderFont(val key: String) { SYSTEM("system"), SERIF("georgia") }

enum class ReaderMargin(val key: String) { NARROW("narrow"), NORMAL("normal"), WIDE("wide") }

enum class ReaderSpacing(val key: String) { TIGHT("tight"), NORMAL("normal"), LOOSE("loose") }

/**
 * How a book is set on this device. The names and the range are the reader page's (web/src/reader/prefs.ts), which also
 * reads this back as JSON.
 */
data class ReaderPrefs(
    val fontScale: Double = 1.0,
    val theme: ReaderTheme = ReaderTheme.ORIGINAL,
    val font: ReaderFont = ReaderFont.SYSTEM,
    val margin: ReaderMargin = ReaderMargin.NORMAL,
    val lineSpacing: ReaderSpacing = ReaderSpacing.NORMAL,
    /** One column even where two fit. */
    val oneColumn: Boolean = false,
    val bold: Boolean = false,
    /** null: justified, except in a phone-width column. */
    val justify: Boolean? = null,
) {
    val canShrink: Boolean get() = fontScale > MIN_SCALE
    val canGrow: Boolean get() = fontScale < MAX_SCALE

    /** [steps] of ten percent larger (or smaller), kept in the page's range. */
    fun scaled(steps: Int): ReaderPrefs = copy(fontScale = clampScale(fontScale + steps * SCALE_STEP))

    /** What the page draws: in the dark the light «Original» and «Bold» turn into the night theme. */
    fun rendered(dark: Boolean): ReaderPrefs = when {
        dark && theme == ReaderTheme.ORIGINAL -> copy(theme = ReaderTheme.NIGHT)
        dark && theme == ReaderTheme.BOLD -> copy(theme = ReaderTheme.NIGHT, bold = true)
        else -> this
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("fontScale", fontScale)
        put("theme", theme.key)
        put("font", font.key)
        put("margin", margin.key)
        put("lineSpacing", lineSpacing.key)
        put("columns", if (oneColumn) "one" else "auto")
        put("bold", bold)
        justify?.let { put("justify", it) }
    }

    companion object {
        const val MIN_SCALE = 0.8
        const val MAX_SCALE = 2.0
        private const val SCALE_STEP = 0.1

        private fun clampScale(value: Double): Double = ((value * 10).roundToInt() / 10.0).coerceIn(MIN_SCALE, MAX_SCALE)

        /** Stored settings; anything unknown or damaged gives the default. */
        fun parse(text: String?): ReaderPrefs {
            val json = runCatching { Json.parseToJsonElement(text.orEmpty()) as? JsonObject }.getOrNull() ?: return ReaderPrefs()
            fun string(name: String) = (json[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            fun flag(name: String) = (json[name] as? JsonPrimitive)?.booleanOrNull
            val default = ReaderPrefs()
            return ReaderPrefs(
                fontScale = (json["fontScale"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }?.let(::clampScale) ?: default.fontScale,
                theme = ReaderTheme.choices.firstOrNull { it.key == string("theme") } ?: default.theme,
                font = ReaderFont.entries.firstOrNull { it.key == string("font") } ?: default.font,
                margin = ReaderMargin.entries.firstOrNull { it.key == string("margin") } ?: default.margin,
                lineSpacing = ReaderSpacing.entries.firstOrNull { it.key == string("lineSpacing") } ?: default.lineSpacing,
                oneColumn = string("columns") == "one",
                bold = flag("bold") == true,
                justify = flag("justify"),
            )
        }
    }
}
