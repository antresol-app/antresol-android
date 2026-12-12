package app.antresol.ui.format

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.library.GuideView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The view of each series' episode guide, kept on the device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceEpisodeViewMemoryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun aTitleIsInTheReleasesViewUntilItsViewerChoosesTmdbs() {
        val memory = DeviceEpisodeViewMemory(context)
        assertEquals(GuideView.Released, memory.get("series", 85937))
        memory.set("series", 85937, GuideView.Tmdb)
        assertEquals(GuideView.Tmdb, memory.get("series", 85937))
        // per title: another series and another kind have their own
        assertEquals(GuideView.Released, memory.get("series", 1))
        assertEquals(GuideView.Released, memory.get("movie", 85937))
        // and it outlives the instance
        assertEquals(GuideView.Tmdb, DeviceEpisodeViewMemory(context).get("series", 85937))
    }

    @Test
    fun goingBackToTheDefaultLeavesNothingStored() {
        val memory = DeviceEpisodeViewMemory(context)
        memory.set("series", 7, GuideView.Tmdb)
        memory.set("series", 7, GuideView.Released)
        assertEquals(GuideView.Released, DeviceEpisodeViewMemory(context).get("series", 7))
        assertTrue(context.getSharedPreferences("episode_views", Context.MODE_PRIVATE).all.isEmpty())
    }
}
