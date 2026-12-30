package app.antresol.core.reading

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The messages of the reader page and the calls into it. */
class ReaderBridgeTest {
    private fun parse(text: String) = ReaderMessage.parse(text)

    private fun argument(script: String): String = script.substringAfter('(').removeSuffix(")")

    @Test
    fun thePagesMessagesAreRead() {
        assertEquals(ReaderMessage.Ready, parse("""{"type":"ready"}"""))
        assertEquals(
            ReaderMessage.Relocate(ReadingPosition("epubcfi(/6/4!/4/2,/1:0,/1:9)", 0.25), "Chapter 1", 3, 12),
            parse("""{"type":"relocate","cfi":"epubcfi(/6/4!/4/2,/1:0,/1:9)","fraction":0.25,"chapter":"Chapter 1","page":3,"pages":12,"chapterLeft":2,"marks":[]}"""),
        )
        assertEquals(
            ReaderMessage.Toc(listOf(TocEntry("One", "a.xhtml", 0), TocEntry("Sub", "a.xhtml#s", 1))),
            parse("""{"type":"toc","items":[{"label":"One","href":"a.xhtml","depth":0},{"label":"Sub","href":"a.xhtml#s","depth":1},{"label":"no href"}]}"""),
        )
        assertEquals(
            ReaderMessage.Search(listOf(SearchHit("epubcfi(/6/4!/4)", "the ", "lamp", " was lit")), done = true),
            parse("""{"type":"search","results":[{"cfi":"epubcfi(/6/4!/4)","excerpt":{"pre":"the ","match":"lamp","post":" was lit"}}],"done":true}"""),
        )
        assertEquals(ReaderMessage.Tap(TapZone.LEFT), parse("""{"type":"tap","zone":"left"}"""))
        assertEquals(ReaderMessage.Tap(TapZone.CENTER), parse("""{"type":"tap","zone":"center"}"""))
        assertEquals(ReaderMessage.Failed("book: HTTP 404"), parse("""{"type":"error","message":"book: HTTP 404"}"""))
    }

    @Test
    fun aPositionIsKeptAsTheWebReaderWouldSaveIt() {
        // The fraction stays inside the book; a page without a count is no page.
        assertEquals(
            ReaderMessage.Relocate(ReadingPosition("epubcfi(/6/2)", 1.0), "", null, null),
            parse("""{"type":"relocate","cfi":"epubcfi(/6/2)","fraction":1.7,"chapter":"","page":4}"""),
        )
        assertNull(parse("""{"type":"relocate","cfi":"","fraction":0.1}"""))
        assertNull(parse("""{"type":"relocate","cfi":"page:3","fraction":0.1}"""))
    }

    @Test
    fun anythingElseIsNoMessage() {
        for (text in listOf("", "ready", "[1]", """{"type":"selection","cfi":""}""", """{"type":7}""", """{"type":"tap","zone":"top"}""", "{")) {
            assertNull(text, parse(text))
        }
    }

    @Test
    fun aBookOpensAtItsSavedPlaceWithTheDevicesSettings() {
        val script = ReaderScript.open(ReaderRequests.bookUrl(7), "FB2", "epubcfi(/6/4!/4/2)", ReaderPrefs(theme = ReaderTheme.PAPER), "ru")
        assertEquals("window.vault.open", script.substringBefore('('))
        val request = Json.parseToJsonElement(argument(script)).jsonObject
        assertEquals("${ReaderRequests.ORIGIN}/book/7", request.getValue("url").jsonPrimitive.content)
        assertEquals("FB2", request.getValue("format").jsonPrimitive.content)
        assertEquals("epubcfi(/6/4!/4/2)", request.getValue("locator").jsonPrimitive.content)
        assertEquals("paper", (request.getValue("prefs") as JsonObject).getValue("theme").jsonPrimitive.content)
        assertEquals("ru", request.getValue("lang").jsonPrimitive.content)
    }

    @Test
    fun aPlaceThePageCannotReadOpensAtTheStart() {
        for (locator in listOf(null, "", "page:12")) {
            val script = ReaderScript.open(ReaderRequests.bookUrl(7), "EPUB", locator, ReaderPrefs(), "en")
            val request = Json.parseToJsonElement(argument(script)).jsonObject
            assertNull(locator, request["locator"]?.takeIf { it != JsonNull })
        }
    }

    @Test
    fun whatABookOrASearchSaysIsNeverCode() {
        val hostile = "\"); alert(1); (\"\\\n\u2028</script>"
        for (script in listOf(ReaderScript.search(hostile), ReaderScript.goTo(hostile))) {
            assertEquals(hostile, Json.parseToJsonElement(argument(script)).jsonPrimitive.content)
            assertEquals(false, script.contains('\n'))
        }
        assertEquals("window.vault.goToFraction(1.0)", ReaderScript.goToFraction(3.0))
    }
}
