package app.antresol.core.api

import app.antresol.core.model.About
import app.antresol.core.model.AndroidAppRelease
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The client protocol: the app says its level, a 426 from the server makes it too old, /api/about's levels and release. */
class ClientProtocolTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        ClientProtocol.resetForTest()
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        ClientProtocol.resetForTest()
    }

    private fun http() = OkHttpClient.Builder()
        .addInterceptor(AntresolHeadersInterceptor({ server.url("/").toString() }, { null }, { "en" }))
        .build()

    @Test
    fun theAppSaysItsPlatformVersionAndLevel() {
        ClientProtocol.identify("androidtv", "1.0.0")
        server.enqueue(MockResponse())
        http().newCall(Request.Builder().url(server.url("/api/me")).build()).execute().close()
        assertEquals("androidtv/1.0.0 proto=${ClientProtocol.LEVEL}", server.takeRequest().getHeader("X-Antresol-Client"))
    }

    @Test
    fun noHeaderBeforeTheAppSaysWhatItIs() {
        server.enqueue(MockResponse())
        http().newCall(Request.Builder().url(server.url("/api/me")).build()).execute().close()
        assertNull(server.takeRequest().getHeader("X-Antresol-Client"))
    }

    @Test
    fun a426MakesTheAppTooOld() {
        ClientProtocol.identify("android", "1.0.0")
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(426).setBody("""{"error":"client_too_old","min":2}"""))
        val http = http()
        http.newCall(Request.Builder().url(server.url("/api/me")).build()).execute().close()
        assertFalse(ClientProtocol.tooOld.value)
        http.newCall(Request.Builder().url(server.url("/api/me")).build()).execute().close()
        assertTrue(ClientProtocol.tooOld.value)
    }

    @Test
    fun aboutLevelsDecideTooOld() {
        ClientProtocol.identify("androidtv", "1.0.0")
        val level = ClientProtocol.LEVEL
        assertFalse(ClientProtocol.isTooOld(About(minClientProto = mapOf("androidtv" to level))))
        assertFalse(ClientProtocol.isTooOld(About(minClientProto = mapOf("android" to level + 1))))
        assertFalse(ClientProtocol.isTooOld(About()))
        assertTrue(ClientProtocol.isTooOld(About(minClientProto = mapOf("androidtv" to level + 1))))
    }

    @Test
    fun aboutReadsTheAppRelease() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"version":"0.9.0","commit":"x","license":"AGPL-3.0-or-later","minClientProto":{"android":1,"androidtv":2},
                "androidApp":{"version":"1.0.0","versionCode":93,"tvVersionCode":1000093,"page":"https://github.com/o/r/releases/tag/v1.0.0"},
                "later":"a field this app does not know"}""",
            ),
        )
        val about = AntresolClient(server.url("/").toString()).about()
        assertEquals("/api/about", server.takeRequest().path)
        assertEquals(mapOf("android" to 1, "androidtv" to 2), about.minClientProto)
        assertEquals(AndroidAppRelease("1.0.0", 93, 1000093, "https://github.com/o/r/releases/tag/v1.0.0"), about.androidApp)
    }

    @Test
    fun anOlderServerSaysNoLevelsAndNoRelease() = runTest {
        server.enqueue(MockResponse().setBody("""{"version":"0.8.0","commit":"x","license":"AGPL-3.0-or-later"}"""))
        val about = AntresolClient(server.url("/").toString()).about()
        assertEquals(emptyMap<String, Int>(), about.minClientProto)
        assertNull(about.androidApp)
    }
}
