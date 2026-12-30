package app.antresol.mobile.reader

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class NetworkBackTest {
    @Test
    fun everyReturnOfTheNetworkSends() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val networks = context.getSystemService(ConnectivityManager::class.java)
        val before = shadowOf(networks).networkCallbacks.toSet()
        var sent = 0
        whenNetworkIsBack(context) { sent++ }
        val callback = (shadowOf(networks).networkCallbacks - before).single()
        callback.onAvailable(networks.activeNetwork!!)
        callback.onLost(networks.activeNetwork!!)
        callback.onAvailable(networks.activeNetwork!!)
        assertEquals(2, sent)
    }
}
