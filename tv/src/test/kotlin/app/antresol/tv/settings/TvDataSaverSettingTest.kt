package app.antresol.tv.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** «Экономия трафика» of this TV: off by default, kept across starts, and the saved quality stays beside it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en")
class TvDataSaverSettingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun itIsOffByDefaultAndKeptAcrossStartsWithTheSavedQuality() {
        val first = TvSettings(context)
        assertFalse(first.current.dataSaver)

        first.update { it.copy(defaultQuality = Quality.P1080) }
        first.update { it.copy(dataSaver = true) }
        assertTrue(first.current.dataSaver)

        val restarted = TvSettings(context)
        assertTrue(restarted.current.dataSaver)
        assertEquals(Quality.P1080, restarted.current.defaultQuality)

        restarted.update { it.copy(dataSaver = false) }
        assertFalse(TvSettings(context).current.dataSaver)
        assertEquals(Quality.P1080, TvSettings(context).current.defaultQuality)
    }
}
