package app.antresol.ui.update

import app.antresol.core.api.ClientProtocol
import app.antresol.core.model.About
import app.antresol.core.model.AndroidAppRelease
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** «Доступно обновление» from the release the server knows, and «Обновите Антресоль» from its levels. */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerUpdateModelTest {
    private val page = "https://github.com/antresol-app/antresol-android/releases/tag/v1.1.0"
    private val release = AndroidAppRelease("1.1.0", 93, 1_000_093, page)
    private var about: About? = About(androidApp = release)
    private var asks = 0
    private var clock = 0L
    private val opened = mutableListOf<String?>()
    private val dismissed = object : DismissedUpdate {
        override var versionCode = 0
    }

    @Before
    fun setUp() = ClientProtocol.resetForTest()

    @After
    fun tearDown() = ClientProtocol.resetForTest()

    private fun TestScope.model(installed: Int = 90, tv: Boolean = false, fromPlay: Boolean = true) = ServerUpdateModel(
        about = { asks++; about },
        installedVersionCode = installed,
        isTv = tv,
        fromPlay = fromPlay,
        dismissed = dismissed,
        scope = backgroundScope,
        open = { opened += it },
        now = { clock },
    )

    @Test
    fun aNewerReleaseIsOffered() = runTest(UnconfinedTestDispatcher()) {
        val m = model()
        m.onForeground()
        assertEquals(UpdateBanner.Available(93, required = false, versionName = "1.1.0"), m.state.value)
    }

    @Test
    fun theTvComparesItsOwnVersionCode() = runTest(UnconfinedTestDispatcher()) {
        val older = model(installed = 1_000_090, tv = true)
        older.onForeground()
        assertEquals(1_000_093, (older.state.value as UpdateBanner.Available).versionCode)
        val same = model(installed = 1_000_093, tv = true)
        same.onForeground()
        assertEquals(UpdateBanner.Hidden, same.state.value)
    }

    @Test
    fun theSameOrAnOlderReleaseIsNot() = runTest(UnconfinedTestDispatcher()) {
        for (installed in listOf(93, 120)) {
            val m = model(installed = installed)
            m.onForeground()
            assertEquals(UpdateBanner.Hidden, m.state.value)
        }
    }

    @Test
    fun noReleaseNoServerNoOffer() = runTest(UnconfinedTestDispatcher()) {
        about = About()
        val m = model()
        m.onForeground()
        assertEquals(UpdateBanner.Hidden, m.state.value)
        about = null
        m.onForeground()
        assertEquals(UpdateBanner.Hidden, m.state.value)
    }

    @Test
    fun laterHidesItUntilANewerOne() = runTest(UnconfinedTestDispatcher()) {
        val m = model()
        m.onForeground()
        m.later()
        assertEquals(UpdateBanner.Hidden, m.state.value)
        assertEquals(93, dismissed.versionCode)
        clock += ServerUpdateModel.CHECK_EVERY_MS
        m.onForeground()
        assertEquals(UpdateBanner.Hidden, m.state.value)
        about = About(androidApp = release.copy(version = "1.2.0", versionCode = 95, tvVersionCode = 1_000_095))
        clock += ServerUpdateModel.CHECK_EVERY_MS
        m.onForeground()
        assertEquals(95, (m.state.value as UpdateBanner.Available).versionCode)
    }

    @Test
    fun askedAgainOnlyAfterAWhileUnlessNoServerAnswered() = runTest(UnconfinedTestDispatcher()) {
        val m = model()
        m.onForeground()
        m.onForeground()
        assertEquals(1, asks)
        clock += ServerUpdateModel.CHECK_EVERY_MS
        m.onForeground()
        assertEquals(2, asks)
        about = null
        clock += ServerUpdateModel.CHECK_EVERY_MS
        m.onForeground()
        m.onForeground()
        assertEquals(4, asks)
    }

    @Test
    fun updateOpensThePageOfTheInstall() = runTest(UnconfinedTestDispatcher()) {
        val play = model()
        play.onForeground()
        play.update()
        val github = model(fromPlay = false)
        github.onForeground()
        assertTrue((github.state.value as UpdateBanner.Available).fromGitHub)
        github.update()
        assertEquals(listOf(null, page), opened)
    }

    @Test
    fun aServerAboveThisLevelMakesItTooOld() = runTest(UnconfinedTestDispatcher()) {
        ClientProtocol.identify("android", "1.0.0")
        about = About(minClientProto = mapOf("android" to ClientProtocol.LEVEL))
        val m = model()
        m.onForeground()
        assertFalse(ClientProtocol.tooOld.value)
        about = About(minClientProto = mapOf("android" to ClientProtocol.LEVEL + 1))
        clock += ServerUpdateModel.CHECK_EVERY_MS
        m.onForeground()
        assertTrue(ClientProtocol.tooOld.value)
    }
}
