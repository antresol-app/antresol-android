package app.antresol.tv.ui.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.settings.TvPreferences
import app.antresol.ui.playback.ResumeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A kid is told once, over the video, that the day's time is running out; nobody else is asked about. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en")
class ScreenTimeWarningTest : PlayerModelTest() {
    private fun play(kid: Boolean): PlayerViewModel {
        fake.playable = true
        signIn()
        val player = open {
            PlayerViewModel(app, app.session.requireClient(), app.appScope, movie, ResumeMode.FromStart, TvPreferences(), app.pendingWrites, isKid = kid)
        }
        waitPlaying(player)
        return player
    }

    private fun left(sec: Int) = """{"limited":true,"day":"2026-12-29","hours":null,"video":{"limitMin":60,"usedSec":1,"remainingSec":$sec,"allowed":true},"audio":null}"""

    private val asked get() = fake.requests.count { it == "GET /api/me/screen-time" }

    @Test
    fun aKidIsToldOnce() {
        fake.screenTimeJson = left(230)
        val player = play(kid = true)
        waitUntil("the words") { player.noticeText != null }
        assertEquals("4 minutes left. Time to finish up soon", player.noticeText)
        player.noticeText = null
        val before = asked
        idle(1_500)
        assertNull(player.noticeText)
        assertEquals(before, asked)
    }

    @Test
    fun aKidWithTimeLeftIsNotToldAnything() {
        fake.screenTimeJson = left(3_000)
        val player = play(kid = true)
        waitUntil("the question") { asked == 1 }
        idle(500)
        assertNull(player.noticeText)
    }

    @Test
    fun anotherProfileIsNotAskedAbout() {
        fake.screenTimeJson = left(60)
        val player = play(kid = false)
        idle(1_500)
        assertEquals(0, asked)
        assertNull(player.noticeText)
    }
}
