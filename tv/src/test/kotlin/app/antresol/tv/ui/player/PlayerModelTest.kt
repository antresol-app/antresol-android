package app.antresol.tv.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayTarget
import app.antresol.fixtures.FakeServer
import app.antresol.tv.AntresolTvApp
import app.antresol.ui.playback.PlayerPhase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** A TV player's view model alone (no screen) against the fake server, signed in as its one profile. */
abstract class PlayerModelTest {
    protected val fake = FakeServer()
    protected val app: AntresolTvApp get() = ApplicationProvider.getApplicationContext()
    private val stores = mutableListOf<ViewModelStore>()

    protected val movie = FakeServer.MOVIE_ID
    protected val episodes = FakeServer.EPISODE_IDS
    protected val min = 60_000L

    /** The way of the fake addon to watch the series of the fake server, for one episode. */
    protected fun way(episode: Int, startSec: Double? = null) = WayCall(
        AddonWay(id = "watch", label = "Watch from a source", kinds = listOf("movie", "series"), episodes = true, addonId = "alpha"),
        WayTarget("series", FakeServer.SERIES_TMDB, inLibrary = false, title = "The Test Show"),
        season = 1,
        episode = episode,
        startSec = startSec,
    )

    protected fun signIn() {
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
    }

    /** The player [make] builds, in a store of its own. */
    protected fun open(make: () -> PlayerViewModel): PlayerViewModel = ViewModelProvider(
        ViewModelStore().also(stores::add),
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = make() as T
        },
    )["player", PlayerViewModel::class.java]

    /** Every player so far is gone. */
    protected fun closeAll() {
        stores.forEach(ViewModelStore::clear)
        stores.clear()
    }

    @After
    fun tearDown() {
        closeAll()
        fake.shutdown()
    }

    /** The `x/app/run` bodies the addon got. */
    protected val runs: List<String> get() = fake.addonCalls.filter { it.startsWith("POST app/run") }

    /** The library file ids that were asked to play. */
    protected val playedFiles: List<Long> get() = fake.plays.map { it.substringBefore(' ').toLong() }

    protected fun fileOf(itemId: Long) = itemId + 1000

    protected fun waitPlaying(player: PlayerViewModel) = waitUntil("playing, is ${player.phase}") { player.phase == PlayerPhase.Playing }

    protected fun waitFailed(player: PlayerViewModel) = waitUntil("failed, is ${player.phase}") { player.phase is PlayerPhase.Failed }

    protected fun idle(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }

    protected fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting: $what; requests ${fake.requests.takeLast(14)}, addon ${fake.addonCalls}" }
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }
}
