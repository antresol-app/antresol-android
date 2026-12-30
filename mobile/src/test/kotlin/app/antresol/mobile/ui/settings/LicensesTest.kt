package app.antresol.mobile.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** «Licences» shows everything the APK ships a notice of. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LicensesTest {
    @Test
    fun theNoticeAndEveryLicenceTextAreThere() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        val shown = licenseParagraphs(assets)
        val notice = assets.open("reader/NOTICE.txt").use { it.reader().readText() }
        assertTrue("the notice comes first", notice.startsWith(shown.first().take(20)))
        for (name in assets.list("reader/licenses")!!) assertTrue(name, name.removeSuffix(".txt") in shown)
        assertTrue(shown.any { "Mozilla Public License" in it })
    }

    @Test
    fun linesWrappedForAWideScreenAreJoinedAndShortOnesStay() {
        val wrapped = "means each individual or legal entity that creates, contributes to"
        assertEquals("1.1. Contributor\n$wrapped the creation.", reflow("1.1. Contributor\n    $wrapped\n    the creation."))
    }
}
