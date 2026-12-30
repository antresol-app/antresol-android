package app.antresol.core.reading

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** A place in a book: an EPUB CFI and how far into the book it is, 0 to 1. What the server keeps for every app. */
data class ReadingPosition(val locator: String, val fraction: Double) {
    /** True for a place the reader page understands; a PDF's «page:N» is not one. */
    val isCfi: Boolean get() = locator.startsWith("epubcfi(")
}

/** A line of the book's table of contents; [depth] is how deep it is nested. */
data class TocEntry(val label: String, val href: String, val depth: Int)

/** A place a search found: the words around it and the match itself. */
data class SearchHit(val cfi: String, val before: String, val match: String, val after: String)

/** Which part of the page was tapped: the edges turn it, the middle shows the panels. */
enum class TapZone { LEFT, CENTER, RIGHT }

/** What the reader page says (web/src/reader/native/protocol.ts). */
sealed interface ReaderMessage {
    /** The page is loaded and waits for the book. */
    data object Ready : ReaderMessage

    /** The page on screen: [page] of [pages] are estimates for the whole book, absent in some layouts. */
    data class Relocate(val position: ReadingPosition, val chapter: String, val page: Int?, val pages: Int?) : ReaderMessage

    data class Toc(val entries: List<TocEntry>) : ReaderMessage

    /** A batch of search results; [done] with the last. */
    data class Search(val hits: List<SearchHit>, val done: Boolean) : ReaderMessage

    data class Tap(val zone: TapZone) : ReaderMessage

    /** The book could not be opened. */
    data class Failed(val message: String) : ReaderMessage

    companion object {
        /** null for anything this app does not use or that is not a message at all. */
        fun parse(text: String): ReaderMessage? {
            val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            return when (json.string("type")) {
                "ready" -> Ready
                "relocate" -> relocate(json)
                "toc" -> Toc(json.objects("items").mapNotNull(::tocEntry))
                "search" -> Search(json.objects("results").mapNotNull(::hit), (json["done"] as? JsonPrimitive)?.booleanOrNull == true)
                "tap" -> TapZone.entries.firstOrNull { it.name.equals(json.string("zone"), ignoreCase = true) }?.let(::Tap)
                "error" -> Failed(json.string("message").orEmpty())
                else -> null
            }
        }

        private fun relocate(json: JsonObject): Relocate? {
            val cfi = json.string("cfi")?.takeIf { it.startsWith("epubcfi(") } ?: return null
            val fraction = (json["fraction"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: 0.0
            val pages = (json["pages"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
            val page = (json["page"] as? JsonPrimitive)?.intOrNull?.takeIf { pages != null && it > 0 }
            return Relocate(ReadingPosition(cfi, fraction.coerceIn(0.0, 1.0)), json.string("chapter").orEmpty(), page, pages)
        }

        private fun tocEntry(json: JsonObject): TocEntry? {
            val href = json.string("href")?.takeIf { it.isNotEmpty() } ?: return null
            return TocEntry(json.string("label").orEmpty(), href, (json["depth"] as? JsonPrimitive)?.intOrNull?.coerceAtLeast(0) ?: 0)
        }

        private fun hit(json: JsonObject): SearchHit? {
            val cfi = json.string("cfi")?.takeIf { it.isNotEmpty() } ?: return null
            val excerpt = json["excerpt"] as? JsonObject
            return SearchHit(cfi, excerpt?.string("pre").orEmpty(), excerpt?.string("match").orEmpty(), excerpt?.string("post").orEmpty())
        }

        private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun JsonObject.objects(name: String): List<JsonObject> = (this[name] as? List<*>)?.filterIsInstance<JsonObject>().orEmpty()
    }
}

/** The calls into the reader page (`window.vault`). Arguments go in as JSON, so no text of a book or a search is ever code. */
object ReaderScript {
    const val NEXT = "window.vault.next()"
    const val PREVIOUS = "window.vault.prev()"

    /** Opens the book at [url] (the app's own, [ReaderRequests.bookUrl]) at [locator], or at the start. [lang]: «ru» or «en». */
    fun open(url: String, format: String, locator: String?, prefs: ReaderPrefs, lang: String): String = call(
        "open",
        buildJsonObject {
            put("url", url)
            put("format", format)
            locator?.takeIf { it.startsWith("epubcfi(") }?.let { put("locator", it) }
            put("prefs", prefs.toJson())
            put("lang", lang)
        },
    )

    fun setPrefs(prefs: ReaderPrefs): String = call("setPrefs", prefs.toJson())

    /** A contents entry's href or a search result's CFI. */
    fun goTo(target: String): String = call("goTo", JsonPrimitive(target))

    fun goToFraction(fraction: Double): String = call("goToFraction", JsonPrimitive(fraction.coerceIn(0.0, 1.0)))

    /** An empty query takes the marks of the last search off the pages. */
    fun search(query: String): String = call("search", JsonPrimitive(query))

    private fun call(name: String, argument: JsonElement): String = "window.vault.$name($argument)"
}
