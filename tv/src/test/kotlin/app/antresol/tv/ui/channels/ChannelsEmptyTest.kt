package app.antresol.tv.ui.channels

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.ChannelEpg
import app.antresol.core.model.ChannelList
import app.antresol.tv.AntresolTvTheme
import app.antresol.ui.channels.ChannelsApi
import app.antresol.ui.channels.ChannelsViewModel
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The «ТВ» page without channels. A kid's list is cut down by the server (`canCreate` false): it says what will appear
 * there, in the web app's words, not that the library has too few films.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class ChannelsEmptyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(canCreate: Boolean, isKid: Boolean = !canCreate) {
        val api = object : ChannelsApi {
            override suspend fun channels() = ChannelList(canCreate = canCreate)
            override suspend fun setFavorite(channelId: Long, favorite: Boolean) = Unit
            override suspend fun epg(fromIso: String, hours: Int) = ChannelEpg()
        }
        val viewModel = ChannelsViewModel(api)
        compose.setContent { AntresolTvTheme { ChannelsScreen(viewModel, onWatch = { _, _ -> }, onScrolledToTop = {}, canTakeFocus = { true }, isKid = isKid) } }
        compose.waitUntil(15_000) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.onAllNodes(hasText("No channels yet")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun hints() = compose.onAllNodes(hasText("at least six movies", substring = true)).fetchSemanticsNodes().size

    @Test
    fun aKidIsNotToldThereAreTooFewFilms() {
        show(canCreate = false)
        assertEquals(0, hints())
        assertEquals(1, compose.onAllNodes(hasText("Channels that suit your age appear here.")).fetchSemanticsNodes().size)
    }

    @Test
    fun whoMayMakeChannelsIsToldHowTheyComeToBe() {
        show(canCreate = true)
        assertEquals(1, hints())
    }
}
