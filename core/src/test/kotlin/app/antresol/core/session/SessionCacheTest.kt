package app.antresol.core.session

import app.antresol.core.cache.JsonCache
import app.antresol.core.model.DeviceInfo
import app.antresol.core.model.Profile
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The session manager keeps the screens' answers per profile and forgets them with the profile. */
class SessionCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private lateinit var cache: JsonCache
    private val store = InMemorySessionStore(deviceId = "test-device-0001")

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        baseUrl = server.url("/").toString().trimEnd('/')
        cache = JsonCache(folder.root)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun TestScope.manager() = SessionManager(
        store = store,
        deviceInfo = { DeviceInfo(it, "Phone", "Test", "0.1.0", "") },
        language = { "en" },
        scope = this,
        cache = cache,
    )

    private val home = """{"shelves":[{"id":"recent","title":"Recent","cards":[{"id":7,"kind":"movie","title":"Film"}]}]}"""

    private suspend fun signedIn(userId: Long, token: String): StoredSession {
        val session = StoredSession(baseUrl, "srv1", userId, token, "User $userId", "grad-1")
        store.update { it.connected(baseUrl, "srv1").signedIn(session) }
        return session
    }

    @Test
    fun theRestoredProfileReadsItsOwnAnswersAndSignOutWipesThem() = runTest {
        signedIn(1, "tok-1")
        val manager = manager()
        enqueue("""{"id":1,"name":"Admin","avatar":"grad-1"}""")
        manager.restore()
        val client = manager.requireClient()
        enqueue(home)
        client.home()
        assertNotNull(client.cached { client.home() })

        enqueue("", code = 204) // logout
        manager.signOut()
        assertEquals(0L, cache.sizeBytes())
        assertNull(client.cached { client.home() })
    }

    @Test
    fun aSwitchedToProfileDoesNotSeeTheOthersAnswers() = runTest {
        signedIn(1, "tok-1")
        val manager = manager()
        enqueue("""{"id":1,"name":"Admin","avatar":"grad-1"}""")
        manager.restore()
        val client = manager.requireClient()
        enqueue(home)
        client.home()

        manager.switchProfile()
        // The kid signs in (no password).
        enqueue("""{"token":"tok-2","user":{"id":2,"name":"Kid","avatar":"grad-4","isKid":true}}""")
        manager.signIn(Profile(2, "Kid", "grad-4", hasPassword = false), null)
        assertEquals("tok-2", client.token)
        assertNull(client.cached { client.home() })
        enqueue(home.replace("Recent", "Kid's"))
        client.home()
        assertEquals("Kid's", client.cached { client.home() }?.shelves?.single()?.title)
        // The first profile's answers stay for a switch back (only its own token reads them).
        assertNotNull(cache.read("srv1/1", "api/home #en"))
    }
}
