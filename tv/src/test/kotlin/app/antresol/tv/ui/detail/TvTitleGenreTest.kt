package app.antresol.tv.ui.detail

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.model.Kind
import app.antresol.tv.AntresolTvApp
import app.antresol.tv.AntresolTvTheme
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** A movie's card carries its genres in the subtitle: the title page names them once, in its line of facts. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class TvTitleGenreTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val server = MockWebServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().substringBefore('?') != "/api/items/5") return MockResponse().setResponseCode(404)
                return MockResponse().setHeader("Content-Type", "application/json").setBody(
                    """{"id":5,"kind":"movie","title":"Фильм","subtitle":"фантастика","year":1999,"genres":["фантастика"],"files":[{"id":9}]}""",
                )
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun aMoviesGenreIsNamedOnce() {
        val viewModel = DetailViewModel(AntresolClient(server.url("/").toString()), app.audio, Kind.MOVIE, 5, app.pendingWrites)
        compose.setContent { AntresolTvTheme { DetailScreen(viewModel, app.audio, {}, { _, _, _ -> }, {}, { _, _ -> }, {}, { true }, {}, {}) } }
        compose.waitUntil(15_000) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.onAllNodes(hasText("Фильм", ignoreCase = false), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodes(hasText("фантастика", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
