package app.antresol.mobile.settings

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Quality
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** «Экономия трафика» of this phone: off by default, kept across starts, and the saved quality stays beside it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en")
class DataSaverSettingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /**
     * The settings are Compose state, written here outside any composition: what the Compose runtime posted to the main looper
     * for the writes is delivered before Robolectric clears the looper for the next test. Left undelivered, the UI tests that
     * follow in the same JVM never see their own state writes applied and wait for idle until they time out.
     */
    @After
    fun deliverTheStateWrites() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun itIsOffByDefaultAndKeptAcrossStartsWithTheSavedQuality() {
        val first = AppSettings(context)
        assertFalse(first.dataSaver)

        first.updateVideoQuality(Quality.P1080)
        first.updateDataSaver(true)
        assertTrue(first.dataSaver)

        val restarted = AppSettings(context)
        assertTrue(restarted.dataSaver)
        assertEquals(Quality.P1080, restarted.videoQuality)

        restarted.updateDataSaver(false)
        assertFalse(AppSettings(context).dataSaver)
        assertEquals(Quality.P1080, AppSettings(context).videoQuality)
    }
}
