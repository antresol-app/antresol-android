package app.antresol.core.family

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.ServerLanguage
import app.antresol.core.model.Card
import app.antresol.core.model.CardViewer
import app.antresol.core.model.OnlineStart
import app.antresol.core.model.Shelf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Titles watched outside the library on Home, and the places the others have in them (Family & TV). */
class OnlineHomeTest {
    private lateinit var server: MockWebServer
    private lateinit var client: AntresolClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = AntresolClient(server.url("/").toString(), language = { ServerLanguage.RU }, token = "tok")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body))
    }

    private val home = """{"hero":[{"id":5,"kind":"series","title":"Show"},{"id":0,"kind":"movie","title":"Far Film","tmdbKind":"movie","tmdbId":9003}],"shelves":[
      {"id":"continue","title":"Continue","cards":[
        {"id":7,"kind":"movie","title":"Film"},
        {"id":0,"kind":"series","title":"Far Show","tmdbKind":"series","tmdbId":9001,"season":2,"episode":1,"resumeSec":600,"addonId":"online","key":"addon:online:9001"},
        {"id":0,"kind":"series","title":"Far Show","tmdbKind":"series","tmdbId":9001,"addonId":"other","key":"addon:other:9001"},
        {"id":0,"kind":"series","title":"Far Show","tmdbKind":"series","tmdbId":9001,"addonId":"other","key":"addon:other:9001"},
        {"id":0,"kind":"movie","title":"No Id","tmdbKind":"movie"}]},
      {"id":"family","title":"Family","cards":[
        {"id":0,"kind":"movie","title":"Far Film","tmdbKind":"movie","tmdbId":9003,"addonId":"online","key":"addon:online:9003","viewer":{"userId":2,"name":"Anna","positionMs":43000}}]}
    ]}"""

    @Test
    fun theLibrarysHomeStaysTheLibrarysAndAsksForNothingMore() = runTest {
        enqueue(home)
        val shelves = client.home().shelves
        assertEquals("GET /api/home", server.takeRequest().let { "${it.method} ${it.path}" })
        assertEquals(listOf(7L), shelves.single().cards.map { it.id })
    }

    @Test
    fun onlineHomeAsksForTheAddonsAndTheFamilyAndKeepsTitlesOffTheLibrary() = runTest {
        enqueue(home)
        val result = client.home(online = true)
        assertEquals("GET /api/home?addons=1&family=1", server.takeRequest().let { "${it.method} ${it.path}" })
        val cards = result.shelves.first { it.id == "continue" }.cards
        // The same title from two addons is two cards; one card held twice is one. A title with no TMDB id has no page.
        assertEquals(listOf("movie/7/0", "addon:online:9001", "addon:other:9001"), cards.map { it.rowKey })
        assertEquals(listOf("addon:online:9003"), result.shelves.first { it.id == "family" }.cards.map { it.rowKey })
        // The hero is the library's.
        assertEquals(listOf(5L), result.hero.map { it.id })
    }

    @Test
    fun onlineCardsKeepWhatTheServerSaidOfThem() = runTest {
        enqueue(home)
        val far = client.home(online = true).shelves.first().cards[1]
        assertEquals("online", far.addonId)
        assertEquals(9001L, far.tmdbId)
        assertEquals(2, far.season)
        assertEquals(1, far.episode)
        assertTrue(far.opensTitlePage)
    }

    @Test
    fun aCardOfTheFamilyMemberAdoptsTheirPlaceFirstAndOneAtTheStartDoesNot() {
        val started = Card(id = 0, kind = "movie", tmdbId = 9003, addonId = "online", viewer = CardViewer(userId = 2, name = "Anna", positionMs = 43_000))
        assertEquals(OnlineStart("online", "movie", 9003, adoptFrom = 2), started.onlineStart)
        val notStarted = started.copy(viewer = CardViewer(userId = 2, name = "Anna", positionMs = 0))
        assertEquals(OnlineStart("online", "movie", 9003, adoptFrom = null), notStarted.onlineStart)
        // Own card (no viewer), and a card no addon sent.
        assertEquals(OnlineStart("online", "movie", 9003), started.copy(viewer = null).onlineStart)
        assertNull(started.copy(addonId = "").onlineStart)
        assertNull(Card(id = 7, kind = "movie").onlineStart)
    }

    @Test
    fun theFamilysPlacesInATitleOffTheLibraryComeFromItsOwnPath() = runTest {
        enqueue("""{"members":[{"userId":2,"name":"Anna","itemId":0,"addonId":"online","positionMs":43000,"season":1,"episode":2}]}""")
        val members = client.titleFamily("series", 9001)
        assertEquals("GET /api/title/series/9001/family", server.takeRequest().let { "${it.method} ${it.path}" })
        assertEquals(listOf("online"), members.map { it.addonId })
        assertEquals(0L, members.single().itemId)
    }

    @Test
    fun anOlderCoreOrATitleOverTheLimitHasNoFamilyHere() = runTest {
        for (code in listOf(400, 404, 405)) {
            enqueue("""{"error":"x"}""", code)
            assertEquals(emptyList<Any>(), client.titleFamily("movie", 9003))
        }
        enqueue("""{"error":"boom"}""", 500)
        try {
            client.titleFamily("movie", 9003)
            fail("a server error is an error")
        } catch (e: ApiException) {
            assertEquals(500, e.status)
        }
    }

    @Test
    fun onlyAMovieOrAShowByItsTmdbIdBecomesAPath() = runTest {
        for ((kind, id) in listOf("album" to 5L, "movie" to 0L, "../x" to 5L)) {
            try {
                client.titleFamily(kind, id)
                fail("$kind $id is not a title")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun adoptingATitlePlaceNamesTheProfileAndTheAddon() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        client.adoptTitle("series", 9001, 2, "online")
        val request = server.takeRequest()
        assertEquals("POST /api/title/series/9001/adopt", "${request.method} ${request.path}")
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("2", body["userId"]!!.jsonPrimitive.content)
        assertEquals("online", body["addonId"]!!.jsonPrimitive.content)
        assertEquals(setOf("userId", "addonId"), body.keys)
    }

    @Test
    fun theAddonsRefusalComesInItsOwnWords() = runTest {
        enqueue("""{"error":"Нечего продолжить"}""", 409)
        try {
            client.adoptTitle("series", 9001, 2, "online")
            fail("expected a 409")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("Нечего продолжить", e.message)
        }
    }

    @Test
    fun takingAPlaceThatIsGoneIsNoErrorButARefusalIs() = runTest {
        val start = OnlineStart("online", "series", 9001, adoptFrom = 2)
        // Nobody to take it from: the run goes on from this profile's own record.
        server.enqueue(MockResponse().setResponseCode(404).setHeader("Content-Type", "application/json").setBody("""{"error":"Not found"}"""))
        client.takePlace(start)
        enqueue("""{"error":"Нечего продолжить"}""", 409)
        try {
            client.takePlace(start)
            fail("a refusal stops the run")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
        }
        // A card of this profile's own takes nothing: no request.
        val before = server.requestCount
        client.takePlace(OnlineStart("online", "series", 9001))
        assertEquals(before, server.requestCount)
    }

    /** A kid's profile: the server sends no addon card and no Family shelf, so none shows, none is startable, and no family is listed. */
    @Test
    fun aKidProfileGetsNoAddonOrFamilyCards() = runTest {
        enqueue(
            """{"hero":[{"id":5,"kind":"series","title":"Show"}],"shelves":[
              {"id":"continue","title":"Continue","cards":[{"id":7,"kind":"movie","title":"Film","progress":0.4}]},
              {"id":"recent-movies","title":"Movies","cards":[{"id":7,"kind":"movie","title":"Film"}]}]}""",
        )
        val result = client.home(online = true)
        assertEquals("GET /api/home?addons=1&family=1", server.takeRequest().let { "${it.method} ${it.path}" })
        assertNull(result.shelves.firstOrNull { it.id == "family" })
        val cards = result.shelves.flatMap { it.cards }
        assertEquals(listOf(7L, 7L), cards.map { it.id })
        assertTrue(cards.all { !it.opensTitlePage && it.addonId.isEmpty() && it.viewer == null && it.onlineStart == null })
        enqueue("""{"members":[]}""")
        assertEquals(emptyList<Any>(), client.titleFamily("series", 9001))
    }

    @Test
    fun aShelfKeepsKindsOfTitlesApart() {
        val shelf = Shelf("continue", "Continue", listOf(Card(id = 0, kind = "series", tmdbId = 1, key = "k"), Card(id = 0, kind = "movie", tmdbId = 1, key = "")))
        assertEquals(2, shelf.openable(online = true).cards.size)
        assertEquals(0, shelf.openable().cards.size)
        assertFalse(Card(id = 0, kind = "album", tmdbId = 1).opensTitlePage)
    }
}
