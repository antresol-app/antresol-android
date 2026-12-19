package app.antresol.mobile.together

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The balance is kept in SharedPreferences under `together.balance`, on this device only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TogetherBalancePrefsTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun nothingIsKeptUntilTheSliderMoves() {
        context.getSharedPreferences("antresol_together", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        assertNull(TogetherBalancePrefs(context).load())
    }

    @Test
    fun theBalanceIsKeptBetweenSessionsUnderItsKey() {
        TogetherBalancePrefs(context).save(0.25)
        assertEquals(0.25, TogetherBalancePrefs(context).load()!!, 1e-6)
        val prefs = context.getSharedPreferences("antresol_together", android.content.Context.MODE_PRIVATE)
        assertEquals(0.25f, prefs.getFloat("together.balance", -1f), 1e-6f)
    }

    @Test
    fun aValueOutsideTheSliderIsKeptToIt() {
        TogetherBalancePrefs(context).save(4.0)
        assertEquals(1.0, TogetherBalancePrefs(context).load()!!, 0.0)
    }
}
