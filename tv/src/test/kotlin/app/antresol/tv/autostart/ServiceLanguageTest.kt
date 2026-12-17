package app.antresol.tv.autostart

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.AntresolTvApp
import app.antresol.tv.R
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * A Russian profile on a TV set to English (and the other way round): the autostart service's notification, which the
 * service's own context resolves, is in the profile's language, not the TV's.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class ServiceLanguageTest {
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val savedLocale = Locale.getDefault()

    @After
    fun restore() {
        app.settings.profileLanguage = ""
        Locale.setDefault(savedLocale)
    }

    @Test
    fun theNotificationFollowsTheProfileNotTheTv() {
        app.settings.profileLanguage = "ru"
        val russian = Robolectric.buildService(AutostartService::class.java).create().get()
        // The controller attaches the base context the way the system does, through attachBaseContext.
        assertEquals("Автозапуск", russian.getString(R.string.autostart_notification_channel))
        assertEquals("Открывает Antresol при включении телевизора", russian.getString(R.string.autostart_notification_text))

        app.settings.profileLanguage = "en"
        val english = Robolectric.buildService(AutostartService::class.java).create().get()
        assertEquals("Autostart", english.getString(R.string.autostart_notification_channel))
        assertEquals("Opens Antresol when the TV turns on", english.getString(R.string.autostart_notification_text))
    }
}
