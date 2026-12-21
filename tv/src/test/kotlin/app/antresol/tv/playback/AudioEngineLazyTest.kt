package app.antresol.tv.playback

import androidx.test.core.app.ApplicationProvider
import app.antresol.tv.AntresolTvApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The first screen and a film's start use the engine without music ever playing: no player is made for that. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioEngineLazyTest {
    @Test
    fun thePlayerIsMadeOnlyWhenNeeded() {
        val engine = AudioEngine(ApplicationProvider.getApplicationContext<AntresolTvApp>(), { null }, CoroutineScope(Dispatchers.Main))
        engine.pause()
        engine.togglePlayPause()
        engine.stop()
        engine.currentTrack
        assertFalse(engine.playerCreated)
        engine.player
        assertTrue(engine.playerCreated)
    }
}
