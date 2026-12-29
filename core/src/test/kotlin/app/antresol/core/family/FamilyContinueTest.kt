package app.antresol.core.family

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.ServerLanguage
import app.antresol.core.model.AddonOwnAnswer
import app.antresol.core.model.AddonPlace
import app.antresol.core.model.Card
import app.antresol.core.model.CardViewer
import app.antresol.core.model.FamilyRef
import app.antresol.core.model.HomeResponse
import app.antresol.core.model.OwnMark
import app.antresol.core.model.Progress
import app.antresol.core.model.ShelfId
import app.antresol.core.ways.WayTarget
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * The Family profile's «Продолжить» names whose place each card is, and a member goes back to its own mark: the library's
 * (`POST /api/progress/{id}/own`) and the addon's (`x/app/own`), with the place in the web's words («С1, Э2 0:43»).
 */
class FamilyContinueTest {
    private lateinit var server: MockWebServer
    private lateinit var client: AntresolClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = AntresolClient(server.url("/").toString(), language = { ServerLanguage.RU }, token = "tok")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun sample(name: String) = javaClass.classLoader.getResource("api-samples/$name.json")!!.readText()

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun enqueue(body: String, code: Int = 200) = server.enqueue(json(body, code))

    private fun clock(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    /** The place in Russian, as the apps' strings write it. */
    private fun ru(place: OwnPlace) = place.text(code = { s, e -> "С$s, Э$e" }, clock = ::clock, watched = "просмотрено")

    // region The Family profile's «Продолжить»

    @Test
    fun theFamilysContinueCardsNameTheirViewer() {
        val home = AntresolClient.json.decodeFromString(HomeResponse.serializer(), sample("home-family"))
        val cards = home.shelves.first { it.id == ShelfId.CONTINUE }.cards
        assertEquals(3, cards.size)
        assertEquals(CardViewer(userId = 4, name = "Anna", avatar = "grad-3", photo = "/api/profiles/4/photo?v=2", positionMs = 43_000), cards[0].viewer)
        assertNull(cards[1].viewer)
        assertEquals("", cards[2].viewer?.photo)
    }

    @Test
    fun theCardsLineIsTheViewerAndTheirPlace() {
        val cards = AntresolClient.json.decodeFromString(HomeResponse.serializer(), sample("home-family")).shelves.first().cards
        assertEquals("Anna · 0:43", cards[0].viewerLine)
        assertNull("a card of the Family's own keeps its line", cards[1].viewerLine)
        assertEquals("at the start: the name alone", "Boris", cards[2].viewerLine)
        assertEquals("Anna · 1:15:21", Card(id = 1, viewer = CardViewer(userId = 2, name = "Anna", positionMs = 4_521_000)).viewerLine)
    }

    // endregion

    // region The own mark in the progress

    @Test
    fun progressCarriesTheOwnMarkAndTheFamily() {
        val progress = AntresolClient.json.decodeFromString(Progress.serializer(), sample("progress-own"))
        assertEquals(OwnMark(itemId = 32, season = 1, episode = 2, positionMs = 43_000), progress.own)
        assertEquals(FamilyRef(9, "Family"), progress.viaFamily)
        val plain = AntresolClient.json.decodeFromString(Progress.serializer(), sample("progress-get"))
        assertNull(plain.own)
        assertNull(plain.viaFamily)
        assertNull("no mark: nothing to go back to", OwnMarkReturn.library(plain, itemId = 7))
    }

    @Test
    fun thePlaceReadsAsTheWebSaysIt() {
        assertEquals("С1, Э2 0:43", ru(OwnMark(32, season = 1, episode = 2, positionMs = 43_000).place))
        assertEquals("a movie: the clock alone", "0:43", ru(OwnMark(19, positionMs = 43_000).place))
        assertEquals("С1, Э2 просмотрено", ru(OwnMark(32, season = 1, episode = 2, positionMs = 43_000, played = true).place))
        assertEquals("С2, Э7 1:01", ru(AddonPlace(season = 2, episode = 7, positionMs = 61_000).place))
        assertEquals("1:01:40", ru(AddonPlace(positionMs = 3_700_000).place))
    }

    // endregion

    // region A series page

    /**
     * The Family watched E3–E5 on its own profile, which moved the member's series on; the member's own mark is E2 at 0:43. The
     * button names it, and choosing it is one `POST` of the series, then E2 from 0:43.
     */
    @Test
    fun theSeriesPageGoesBackToTheOwnMarkWithOnePost() = runTest {
        val series = 30L
        val progress = Progress(updatedAt = "2026-12-06T18:00:00.000Z", own = OwnMark(32, season = 1, episode = 2, positionMs = 43_000), viaFamily = FamilyRef(9, "Family"))
        val back = OwnMarkReturn.library(progress, itemId = series, seriesId = series)!!
        assertEquals("Family", back.family)
        assertEquals("Вернуться к своей отметке С1, Э2 0:43", "Вернуться к своей отметке ${ru(back.place)}")
        enqueue("""{"positionMs":43000,"durationMs":1500000,"updatedAt":"2026-12-06T18:01:00.000Z"}""")
        val start = client.returnToOwnMark(back)
        assertEquals(OwnMarkStart.Item(32, 43_000), start)
        val request = server.takeRequest()
        assertEquals("POST /api/progress/30/own", "${request.method} ${request.path}")
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertEquals("one request", 1, server.requestCount)
    }

    @Test
    fun aFinishedOwnEpisodePlaysTheSeriesOnAndAFinishedMovieFromTheStart() = runTest {
        enqueue("{}")
        val episode = OwnMarkReturn(libraryItemId = 30, library = OwnMark(32, season = 1, episode = 2, played = true), seriesId = 30)
        assertEquals(OwnMarkStart.Series(30), client.returnToOwnMark(episode))
        enqueue("{}")
        val movie = OwnMarkReturn(libraryItemId = 19, library = OwnMark(19, positionMs = 500_000, played = true))
        assertEquals(OwnMarkStart.Item(19, 0), client.returnToOwnMark(movie))
    }

    @Test
    fun aFailedPostIsTheError() = runTest {
        enqueue("""{"error":"Не найдено"}""", 404)
        try {
            client.returnToOwnMark(OwnMarkReturn(libraryItemId = 30, library = OwnMark(32, positionMs = 43_000), seriesId = 30))
            fail("a 404 is not a start")
        } catch (e: ApiException) {
            assertEquals("Не найдено", e.message)
        }
    }

    // endregion

    // region The addon's mark

    @Test
    fun theAddonsMarkIsAskedByTitle() = runTest {
        val target = WayTarget("series", 1399, inLibrary = false)
        enqueue(sample("app-own"))
        val answer = client.addonOwn("web1", target.kind, target.tmdbId)
        assertEquals("/api/addons/web1/x/app/own?kind=series&tmdbId=1399", server.takeRequest().path)
        assertEquals(AddonOwnAnswer(own = AddonPlace(1, 2, 43_000), viaFamily = null, current = AddonPlace(1, 5, 120_000)), answer)
        val back = OwnMarkReturn.addon(answer, "web1", target)!!
        assertEquals("offered by `own`, whatever `viaFamily` says", "С1, Э2 0:43", ru(back.place))
        assertNull("no `own`: no button", OwnMarkReturn.addon(AddonOwnAnswer(viaFamily = "Family"), "web1", target))

        enqueue("""{"error":"Not found"}""", 404)
        assertNull("an addon without the route keeps no marks", client.addonOwn("web1", target.kind, target.tmdbId))
    }

    @Test
    fun offTheLibraryTheAddonsMarkGoesBackThenItsWayRuns() = runTest {
        val target = WayTarget("series", 1399, inLibrary = false)
        server.enqueue(MockResponse().setResponseCode(204))
        val start = client.returnToOwnMark(OwnMarkReturn(addonId = "web1", addonMark = AddonPlace(1, 2, 43_000), target = target))
        assertEquals(OwnMarkStart.Way("web1"), start)
        val sent = server.takeRequest()
        assertEquals("POST /api/addons/web1/x/app/own", "${sent.method} ${sent.path}")
        val body = Json.parseToJsonElement(sent.body.readUtf8()).jsonObject
        assertEquals("series", body["kind"]!!.jsonPrimitive.content)
        assertEquals("1399", body["tmdbId"]!!.jsonPrimitive.content)
        assertEquals(1, server.requestCount)
    }

    /** 409: nothing to go back to (not «the way is gone»): the server's words are shown. */
    @Test
    fun theAddonsRefusalIsShownInItsWords() = runTest {
        enqueue("""{"error":"Своего места здесь нет"}""", 409)
        try {
            client.returnToOwnMark(OwnMarkReturn(addonId = "web1", addonMark = AddonPlace(positionMs = 43_000), target = WayTarget("movie", 603, inLibrary = false)))
            fail("a refusal is not a start")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("Своего места здесь нет", e.message)
        }
    }

    /** A library title the addons also play: both have rows the Family wrote, so both go back; an addon with no mark changes nothing. */
    @Test
    fun aLibraryTitleTheAddonsAlsoPlayGoesBackInBoth() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path!!.startsWith("/api/progress/") -> json("""{"positionMs":43000}""")
                request.path!!.contains("web2") -> json("""{"error":"Своего места здесь нет"}""", 409)
                else -> MockResponse().setResponseCode(204)
            }
        }
        val back = OwnMarkReturn(
            libraryItemId = 30, library = OwnMark(32, season = 1, episode = 2, positionMs = 43_000), seriesId = 30,
            addons = listOf("web1", "web2"), target = WayTarget("series", 1399, inLibrary = true),
        )
        assertEquals(OwnMarkStart.Item(32, 43_000), client.returnToOwnMark(back))
        val seen = List(3) { server.takeRequest().let { "${it.method} ${it.path}" } }
        assertEquals("the library first", "POST /api/progress/30/own", seen.first())
        assertEquals(setOf("POST /api/progress/30/own", "POST /api/addons/web1/x/app/own", "POST /api/addons/web2/x/app/own"), seen.toSet())
    }

    // endregion
}
