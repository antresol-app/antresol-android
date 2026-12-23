package app.antresol.tv.ui.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.fixtures.FakeServer
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.ResumeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch

/** «Next Episode» is the one after what plays now, however late the series answers. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class NextEpisodeTest : PlayerModelTest() {
    @Test
    fun aLateAnswerForTheEpisodeBeforeIsNotTheNextOfTheFilm() {
        fake.playable = true
        fake.seriesHold = CountDownLatch(1)
        fake.family[episodes[2]] = listOf(FakeServer.FakeFamilyMember(2, "Anna", movie, positionMs = 5_000, durationMs = 30_000))
        fake.family[movie] = listOf(FakeServer.FakeFamilyMember(2, "Anna", movie, positionMs = 5_000, durationMs = 30_000))
        signIn()
        val player = open {
            PlayerViewModel(app, app.session.requireClient(), app.appScope, episodes[2], ResumeMode.FromStart, TvPreferences(), app.pendingWrites)
        }
        waitPlaying(player)
        waitUntil("the family") { player.family.members.isNotEmpty() }
        waitUntil("the series is asked") { fake.requests.any { it == "GET /api/items/${FakeServer.SERIES_ID}" } }
        player.jumpToFamily(player.family.members.single())
        waitUntil("the film plays") { playedFiles.lastOrNull() == fileOf(movie) }
        waitPlaying(player)
        fake.seriesHold!!.countDown()
        idle(1_000)
        assertEquals(movie, player.item?.id)
        assertNull(player.nextEpisode)
    }
}
