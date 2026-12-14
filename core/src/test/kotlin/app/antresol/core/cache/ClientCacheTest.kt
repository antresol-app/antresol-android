package app.antresol.core.cache

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.model.ProgressUpdate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The client with a [JsonCache]: what it keeps, for whom, and what this device's writes make stale. */
class ClientCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var cache: JsonCache
    private lateinit var client: AntresolClient
    private var language = "en"

    /** The profiles of the tokens, as the session manager knows them. */
    private val owners = mapOf("tok-admin" to "srv/1", "tok-kid" to "srv/2")

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        cache = JsonCache(folder.root)
        client = AntresolClient(
            baseUrl = server.url("/").toString(),
            language = { language },
            token = "tok-admin",
            cache = cache,
            cacheOwner = { owners[it] },
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String = "", code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun home(title: String) = """{"shelves":[{"id":"recent","title":"$title","cards":[{"id":7,"kind":"movie","title":"Film"}]}]}"""

    private fun item(id: Long, title: String) = """{"id":$id,"kind":"movie","title":"$title"}"""

    @Test
    fun aScreenIsReadFromTheCacheWithoutTheNetworkAfterItWasLoaded() = runTest {
        assertNull(client.cached { client.home() })
        assertEquals(0, server.requestCount)
        enqueue(home("Недавно"))
        client.home()
        val kept = client.cached { client.home() }
        assertEquals("Недавно", kept?.shelves?.single()?.title)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cachedThenFresh() = runTest {
        enqueue(home("old"))
        client.home()
        enqueue(home("new"))
        // What a screen does: the kept page at once, then the server's.
        val shown = flow {
            client.cached { client.home() }?.let { emit(it) }
            emit(client.home())
        }.toList().map { it.shelves.single().title }
        assertEquals(listOf("old", "new"), shown)
        // The fresh answer is what is kept now.
        assertEquals("new", client.cached { client.home() }?.shelves?.single()?.title)
    }

    @Test
    fun theQueryIsPartOfTheKey() = runTest {
        enqueue("""{"items":[{"id":1,"kind":"movie","title":"A"}],"total":1}""")
        client.items(kind = "movie", sort = "title")
        assertNotNull(client.cached { client.items(kind = "movie", sort = "title") })
        assertNull(client.cached { client.items(kind = "movie", sort = "year") })
        assertNull(client.cached { client.items(kind = "series", sort = "title") })
    }

    @Test
    fun anotherProfileOnTheSameClientReadsNothingOfTheFirst() = runTest {
        enqueue(home("admin's"))
        client.home()
        client.token = "tok-kid"
        assertNull(client.cached { client.home() })
        enqueue(home("kid's"))
        client.home()
        assertEquals("kid's", client.cached { client.home() }?.shelves?.single()?.title)
        client.token = "tok-admin"
        assertEquals("admin's", client.cached { client.home() }?.shelves?.single()?.title)
    }

    @Test
    fun aTokenWithoutAKnownProfileKeepsNothing() = runTest {
        client.token = "tok-unknown"
        enqueue(home("x"))
        client.home()
        assertNull(client.cached { client.home() })
        assertEquals(0L, cache.sizeBytes())
    }

    @Test
    fun anotherLanguageIsAnotherAnswer() = runTest {
        enqueue(home("Недавно"))
        client.home()
        language = "ru-x"
        assertNull(client.cached { client.home() })
    }

    @Test
    fun callsOutsideTheMainScreensAreNeverKept() = runTest {
        enqueue("""{"id":1,"name":"Admin"}""")
        client.me()
        enqueue("""{"items":[],"total":0}""")
        client.search("film")
        enqueue("""{"key":"secret-media-key","expiresAt":"2030-01-01T00:00:00Z"}""")
        client.mediaKey()
        assertEquals(0L, cache.sizeBytes())
        assertNull(client.cached { client.me() })
        assertNull(client.cached { client.search("film") })
    }

    @Test
    fun aWriteInsideCachedNeverReachesTheServer() = runTest {
        assertNull(client.cached { client.setWatched(5, true) })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun anErrorIsNotKept() = runTest {
        enqueue("""{"error":"boom"}""", code = 500)
        try {
            client.home()
            fail("expected an error")
        } catch (_: ApiException) {
        }
        assertNull(client.cached { client.home() })
    }

    @Test
    fun aWatchedMarkMakesVideoPagesStaleAndKeepsMusic() = runTest {
        enqueue(item(5, "Film"))
        client.item(5)
        enqueue(item(9, "Series"))
        client.item(9)
        enqueue(home("h"))
        client.home()
        enqueue("""{"shelves":[]}""")
        client.musicHome()
        enqueue("", code = 204)
        client.setWatched(5, true)
        assertNull(client.cached { client.item(5) })
        // A series' page holds its episodes' marks: every video page is read again.
        assertNull(client.cached { client.item(9) })
        assertNull(client.cached { client.home() })
        assertNotNull(client.cached { client.musicHome() })
    }

    @Test
    fun aProgressWriteThroughAPinnedClientMakesThePageStaleToo() = runTest {
        enqueue(item(5, "Film"))
        client.item(5)
        enqueue("", code = 204)
        client.pinned().saveProgress(5, ProgressUpdate(positionMs = 10_000))
        assertNull(client.cached { client.item(5) })
    }

    @Test
    fun aFailedWriteChangesNothing() = runTest {
        enqueue(item(5, "Film"))
        client.item(5)
        enqueue("""{"error":"no"}""", code = 500)
        try {
            client.setWatched(5, true)
        } catch (_: ApiException) {
        }
        assertNotNull(client.cached { client.item(5) })
    }

    @Test
    fun theInterfaceLanguageWipesTheProfilesAnswersOnly() = runTest {
        enqueue(home("admin's"))
        client.home()
        client.token = "tok-kid"
        enqueue(home("kid's"))
        client.home()
        client.token = "tok-admin"
        enqueue("""{"language":"ru"}""")
        client.setUiLanguage("ru")
        assertNull(client.cached { client.home() })
        client.token = "tok-kid"
        assertNotNull(client.cached { client.home() })
    }

    @Test
    fun aStarMakesMusicStale() = runTest {
        enqueue("""{"shelves":[]}""")
        client.musicHome()
        enqueue("", code = 204)
        client.star(3)
        assertNull(client.cached { client.musicHome() })
    }
}
