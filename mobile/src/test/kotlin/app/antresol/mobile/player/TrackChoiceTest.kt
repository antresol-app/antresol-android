package app.antresol.mobile.player

import android.content.Intent
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayNext
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.WayTicket
import app.antresol.core.ways.waysApi
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.AntresolMobileApp
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.playback.VideoPlayerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.util.concurrent.TimeUnit

/**
 * Audio and subtitle choices from one episode to the next, against [FakeServer]: what the series remembers is asked for with
 * the first `/api/play`, what is picked in the player is told to the server and holds for the next episode, and a server
 * without the call plays the file's default as before.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w780dp-h360dp-land-xxhdpi")
class TrackChoiceTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private var open: ActivityController<VideoPlayerActivity>? = null
    private val episodes = FakeServer.EPISODE_IDS

    @Before
    fun setUp() {
        fake.playable = true
        fake.audioJson = AUDIO
        fake.subtitlesJson = SUBTITLES
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
    }

    @After
    fun tearDown() {
        open?.let { it.get().finish(); it.pause().stop().destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        fake.shutdown()
    }

    @Test
    fun theSeriesChoiceIsAskedForWithTheFirstStream() {
        fake.trackPrefsJson = prefs(
            """{"audio":{"lang":"eng","title":"$ORIGINAL"},"subtitle":{"lang":"eng","title":"Full (SDH)"},"subtitlesOff":false}""",
        )
        val player = play(episodes[2])
        waitUntil("the subtitle") { player.selectedSubtitle != null }
        assertEquals(1, fake.plays.size)
        assertTrue(fake.plays.single(), fake.plays.single().contains("\"audioIndex\":3"))
        assertEquals(6, player.selectedSubtitle?.index)
    }

    /** The next episode has the voice and the subtitles picked in this one, also when the server cannot be asked again. */
    @Test
    fun whatIsPickedInAnEpisodeHoldsForTheNext() {
        fake.trackPrefsJson = prefs("null")
        val player = play(episodes[2])
        waitUntil("the next episode is known") { player.nextEpisode != null }
        waitUntil("off by default: the forced lines of the Russian voice") { player.selectedSubtitle?.index == 5 }
        player.selectAudio(player.audioTracks.single { it.index == 3 })
        waitUntil("the new voice") { player.selectedAudioIndex == 3 }
        player.selectSubtitle(player.subtitleTracks.single { it.index == 6 })
        waitUntil("both choices are sent") { fake.remembered.size == 2 }
        assertEquals("""${episodes[2]} {"audio":{"lang":"eng","title":"$ORIGINAL"}}""", fake.remembered[0])
        assertEquals("""${episodes[2]} {"subtitle":{"lang":"eng","title":"Full (SDH)"}}""", fake.remembered[1])

        fake.trackPrefsJson = null
        val before = fake.plays.size
        player.playNext()
        waitUntil("the next one plays") { fake.plays.size > before && player.phase == PlayerPhase.Playing && player.selectedSubtitle != null }
        assertEquals("one start, no second one", before + 1, fake.plays.size)
        assertTrue(fake.plays.last(), fake.plays.last().contains("\"audioIndex\":3"))
        assertEquals(6, player.selectedSubtitle?.index)
    }

    @Test
    fun subtitlesTurnedOffStayOff() {
        fake.trackPrefsJson = prefs("""{"audio":null,"subtitle":{"lang":"eng","title":"Full (SDH)"},"subtitlesOff":false}""")
        val player = play(episodes[2])
        waitUntil("the subtitle") { player.selectedSubtitle != null && player.nextEpisode != null }
        player.selectSubtitle(null)
        waitUntil("the choice is sent") { fake.remembered.isNotEmpty() }
        assertEquals("""${episodes[2]} {"subtitleOff":true}""", fake.remembered.single())
        // The server still answers with what it had (the write is lost, say): the choice made here wins.
        player.playNext()
        waitUntil("the next one plays") { fake.plays.size == 2 && player.phase == PlayerPhase.Playing }
        waitUntil("its subtitles") { player.selectedSubtitle != null }
        idle(1_000)
        assertEquals("off but for the forced lines of the Russian voice", 5, player.selectedSubtitle?.index)
    }

    @Test
    fun aServerWithoutTheCallPlaysTheFileAsItIs() {
        val player = play(episodes[2])
        idle(2_000)
        assertTrue(fake.plays.single(), !fake.plays.single().contains("audioIndex"))
        assertNull(player.selectedSubtitle)
    }

    /** After a voice change the automatic subtitles are fetched while the menu is open: a pick made meanwhile stays. */
    @Test
    fun offPickedWhileTheNewVoicesSubtitlesLoadStaysOff() {
        fake.subtitleDelayMs = 700
        fake.trackPrefsJson = """{"prefs":{"audioLangs":["ru"],"subMode":"foreign","subLangs":[],"custom":true},"series":null}"""
        val player = play(episodes[2])
        waitUntil("the forced lines") { player.selectedSubtitle?.index == 5 }
        // No screen frames from here: each one moves the clock, and the player's wait for the text would be over at once.
        ShadowChoreographer.setPaused(true)
        player.selectAudio(player.audioTracks.single { it.index == 3 })
        // The clock stands still meanwhile: the player is still waiting for that text when «Off» is picked.
        val until = System.currentTimeMillis() + 15_000
        while (fake.requests.none { "-4.vtt" in it }) {
            check(System.currentTimeMillis() < until) { "the full track of the foreign voice is never asked for" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        player.selectSubtitle(null)
        idle(2_000)
        assertNull(player.selectedSubtitle)
    }

    /** Subtitles still on their way belong to the voice they were picked for. */
    @Test
    fun lateSubtitlesOfTheOldVoiceDoNotComeAfterAChange() {
        fake.subtitleDelayMs = 3_000
        fake.trackPrefsJson = prefs("null")
        val player = play(episodes[2])
        assertNull("still being fetched", player.selectedSubtitle)
        player.selectAudio(player.audioTracks.single { it.index == 3 })
        waitUntil("the new voice") { player.selectedAudioIndex == 3 }
        idle(3_500)
        assertNull("no Russian forced lines over the original", player.selectedSubtitle)
    }

    /** An addon's stream has no library item: what was picked goes with the player to the next episode. */
    @Test
    fun anAddonStreamKeepsTheSubtitlesForTheNextEpisode() {
        fake.addons = true
        fake.wayDirect = true
        fake.animeSeasons = true
        val way = AddonWay("watch", "Watch from a source", kinds = listOf("series"), episodes = true, addonId = "alpha")
        val call = WayCall(way, WayTarget("series", FakeServer.SERIES_TMDB, inLibrary = false, title = "The Test Show"), season = 1, episode = 1)
        val token = WayTicket.put(runBlocking { WayNext.run(requireNotNull(app.session.client).waysApi(), call, null)!! })
        val player = start(Intent(app, VideoPlayerActivity::class.java).putExtra("way", token))
        waitUntil("it plays, the next one known") { player.phase == PlayerPhase.Playing && player.nextEpisode != null }
        assertNull(player.selectedSubtitle)
        player.selectSubtitle(player.subtitleTracks.single())
        waitUntil("shown") { player.selectedSubtitle != null }
        player.playNext()
        waitUntil("the next one plays") { fake.addonCalls.count { it.startsWith("POST app/run") } == 2 && player.phase == PlayerPhase.Playing }
        waitUntil("with subtitles") { player.selectedSubtitle?.lang == "en" }
        assertTrue("nothing of a library item is told", fake.remembered.isEmpty())
    }

    private fun prefs(series: String) =
        """{"prefs":{"audioLangs":["ru","en"],"subMode":"off","subLangs":[],"custom":true},"series":$series,"offsets":{}}"""

    private fun play(itemId: Long): VideoPlayerViewModel {
        val player = start(Intent(app, VideoPlayerActivity::class.java).putExtra("itemId", itemId).putExtra("resume", ResumeMode.FromStart.name))
        waitUntil("it plays") { player.phase == PlayerPhase.Playing }
        return player
    }

    private fun start(intent: Intent): VideoPlayerViewModel {
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent)
        open = controller
        return ViewModelProvider(controller.setup().get())[VideoPlayerViewModel::class.java]
    }

    private fun idle(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting: $what; requests ${fake.requests.takeLast(20)}, plays ${fake.plays}" }
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }

    private companion object {
        const val ORIGINAL = "Оригинал AC3 5.1 @ 384 kbps"
        const val AUDIO = """[
            {"index":1,"codec":"ac3","lang":"rus","title":"Многоголосый (Studio One) AC3 5.1 @ 384 kbps","default":true},
            {"index":2,"codec":"ac3","lang":"rus","title":"Многоголосый (Studio Two) AC3 5.1 @ 384 kbps"},
            {"index":3,"codec":"ac3","lang":"eng","title":"Оригинал AC3 5.1 @ 384 kbps"}]"""
        const val SUBTITLES =
            """{"index":4,"codec":"subrip","lang":"rus","title":"Полные","default":true,"url":"/api/subtitles/{id}-4.vtt"},""" +
                """{"index":5,"codec":"subrip","lang":"rus","title":"Форсированные","forced":true,"url":"/api/subtitles/{id}-5.vtt"},""" +
                """{"index":6,"codec":"subrip","lang":"eng","title":"Full (SDH)","url":"/api/subtitles/{id}-6.vtt"}"""
    }
}
