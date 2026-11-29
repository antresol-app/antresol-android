package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.SearchCard
import app.antresol.core.model.WaySearchResults
import app.antresol.core.model.WayState
import app.antresol.core.model.WayStateResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The search cards of an addon: how its answer is read, and what a card's control row shows. */
class SearchCardsTest {
    private fun decode(text: String): WaySearchResults = AntresolClient.json.decodeFromString(WaySearchResults.serializer(), text)

    private fun sample(): WaySearchResults =
        decode(requireNotNull(javaClass.classLoader.getResource("api-samples/app-search-cards.json")).readText())

    private fun card(ref: String): SearchCard = sample().cards.single { it.ref == ref }

    @Test
    fun searchKeepsValidCardsAndDropsEachBrokenOne() {
        val cards = sample().cards
        assertEquals(listOf("c-idle", "c-busy", "c-have", "c-error"), cards.map { it.ref })
        val idle = cards[0]
        assertEquals("fetch", idle.way)
        assertEquals("Download", idle.label)
        // The first card of a ref stays, the later one with the same ref is dropped.
        assertTrue(idle.title, idle.title.startsWith("A very long clip title"))
        assertEquals("Sample channel · 12:34", idle.detail)
        assertEquals("/api/images/local/41/poster", idle.poster)
        assertNull(idle.state)
        assertNull(idle.libraryItemId)
        assertEquals(WayState(active = true, fraction = 0.4, text = "Downloading 40%", cancel = true), cards[1].state)
        assertEquals(42L, cards[2].libraryItemId)
        assertNull(cards[2].poster)
        assertEquals("This clip is not available", cards[3].state?.text)
    }

    @Test
    fun aStateThatCannotBeReadLeavesTheCardWithoutOne() {
        for (broken in listOf("\"x\"", "7", "[]", "null", """{"active":"perhaps"}""", """{"active":true,"fraction":"half"}""")) {
            val cards = decode("""{"cards":[{"ref":"c","way":"fetch","label":"Download","title":"Clip","state":$broken}]}""").cards
            assertEquals(broken, listOf("c"), cards.map { it.ref })
            assertNull(broken, cards.single().state)
            assertEquals(broken, "Clip", cards.single().title)
        }
    }

    @Test
    fun aFieldOfTheWrongTypeDropsOnlyItsCard() {
        val cards = decode(
            """{"cards":[
                {"ref":"a","way":"fetch","label":"Download","title":"One","libraryItemId":"seven"},
                {"ref":"b","way":"fetch","label":"Download","title":"Two","detail":{}},
                {"ref":"c","way":"fetch","label":"Download","title":"Three","detail":null,"poster":null}]}""",
        ).cards
        assertEquals(listOf("c"), cards.map { it.ref })
    }

    @Test
    fun anAnswerWithoutCardsIsTheOldShape() {
        val old = decode("""{"titles":[{"kind":"movie","tmdbId":603,"title":"Sample Film"}]}""")
        assertEquals(1, old.titles.size)
        assertTrue(old.cards.isEmpty())
        for (cards in listOf("null", "{}", "\"x\"", "3", "[]")) {
            val answer = decode("""{"titles":[],"cards":$cards}""")
            assertTrue(cards, answer.cards.isEmpty())
        }
        val state = AntresolClient.json.decodeFromString(
            WayStateResponse.serializer(), """{"ways":{"fetch":{"active":false,"libraryItemId":43}}}""",
        )
        assertEquals(43L, state.ways.getValue("fetch").libraryItemId)
    }

    @Test
    fun theLookFollowsTheStateThenTheLibraryItem() {
        val idle = card("c-idle")
        val busy = card("c-busy")
        val have = card("c-have")
        val error = card("c-error")
        // Nothing newer than the card: its own state, then its library item, then its button.
        assertEquals(CardLook.Action(null), cardLook(idle, null))
        assertEquals(CardLook.Progress(0.4f, "Downloading 40%", cancellable = true), cardLook(busy, null))
        assertEquals(CardLook.Open(42), cardLook(have, null))
        assertEquals(CardLook.Action("This clip is not available"), cardLook(error, null))
        // The newest answer replaces the card's state; a way it does not list is idle.
        assertEquals(CardLook.Action(null), cardLook(busy, WayState()))
        assertEquals(CardLook.Action(null), cardLook(error, WayState()))
        assertEquals(CardLook.Open(42), cardLook(have, WayState()))
        assertEquals(CardLook.Open(43), cardLook(have, WayState(libraryItemId = 43)))
        assertEquals(CardLook.Open(43), cardLook(idle, WayState(libraryItemId = 43)))
        assertEquals(CardLook.Action("Try later"), cardLook(idle, WayState(text = "Try later")))
        assertEquals(CardLook.Action(null), cardLook(idle, WayState(text = "  ")))
        // Working wins over everything; without a fraction or words the ring turns, and «Cancel» only when offered.
        assertEquals(CardLook.Progress(null, null, cancellable = false), cardLook(have, WayState(active = true, libraryItemId = 43)))
        // A library item of 0 or less is none.
        assertEquals(CardLook.Action(null), cardLook(idle.copy(libraryItemId = 0), null))
        assertEquals(CardLook.Action(null), cardLook(idle.copy(libraryItemId = -1), WayState(libraryItemId = 0)))
        assertEquals(CardLook.Open(42), cardLook(have, WayState(libraryItemId = 0)))
        assertNotNull(card("c-have").libraryItemId)
    }
}
