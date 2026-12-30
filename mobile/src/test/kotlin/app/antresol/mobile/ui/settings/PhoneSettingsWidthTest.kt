package app.antresol.mobile.ui.settings

import androidx.compose.runtime.remember
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Me
import app.antresol.core.model.Profile
import app.antresol.core.model.UiLanguage
import app.antresol.core.session.AuthState
import app.antresol.core.session.StoredSession
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.AntresolMobileApp
import app.antresol.ui.language.UiLanguageApi
import app.antresol.ui.language.UiLanguageModel
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tablet's settings are one column of the content width in the middle of the window; a phone's fill it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-sw360dp-w360dp-h780dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneSettingsWidthTest {
    @get:Rule
    val compose = createComposeRule()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()

    @After
    fun tearDown() = fake.shutdown()

    private fun show(onLicenses: () -> Unit = {}) {
        fake.start()
        val manager = app.session
        runBlocking {
            manager.restore()
            if (manager.state.value !is AuthState.NoServer) manager.changeServer()
            manager.connect(fake.baseUrl)
            manager.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        val session: StoredSession = (manager.state.value as AuthState.SignedIn).session
        val languages = object : UiLanguageApi {
            override suspend fun get() = UiLanguage("", "en")

            override suspend fun set(language: String) = UiLanguage(language, "en")
        }
        compose.setContent {
            AntresolTheme {
                SettingsScreen(
                    viewModel = remember { SettingsViewModel(manager.requireClient()) },
                    settings = app.settings,
                    session = session,
                    user = Me(id = 1, name = "Alex", avatar = "grad-3", isAdmin = true),
                    onBack = {},
                    onSwitchProfile = {},
                    onSignOut = {},
                    onChangeServer = {},
                    onPairTv = {},
                    onLicenses = onLicenses,
                    language = remember { UiLanguageModel(languages, app.settings) {} },
                )
            }
        }
    }

    /** The first group's rows fill it, so a row's edges are the group's; the title starts where the group does. */
    private fun assertColumn(left: Dp, width: Dp) {
        val row = compose.onNodeWithTag("settings-switch").getBoundsInRoot()
        assertEquals("the group's left edge", left.value, row.left.value, 1f)
        assertEquals("the group's width", width.value, (row.right - row.left).value, 1f)
        assertEquals("the title's left edge", left.value, compose.onNodeWithText("Settings").getBoundsInRoot().left.value, 1f)
    }

    @Test
    fun theLicencesRowIsWithTheVersionAndOpensTheNotices() {
        var opened = 0
        show(onLicenses = { opened++ })
        compose.onNodeWithTag("settings").performScrollToNode(hasTestTag("settings-licenses"))
        compose.onNodeWithText("Licences").performClick()
        assertEquals(1, opened)
    }

    @Test
    @Config(qualifiers = "en-sw800dp-w1280dp-h800dp-land-xhdpi")
    fun aTabletOnItsSideCentresTheColumn() {
        show()
        assertColumn(left = 280.dp, width = 720.dp)
    }

    @Test
    @Config(qualifiers = "en-sw800dp-w800dp-h1280dp-port-xhdpi")
    fun anUprightTabletCentresTheColumn() {
        show()
        assertColumn(left = 40.dp, width = 720.dp)
    }

    @Test
    fun anUprightPhoneIsAsItWas() {
        show()
        assertColumn(left = 16.dp, width = 328.dp)
    }

    @Test
    @Config(qualifiers = "en-sw360dp-w800dp-h360dp-land-xxhdpi")
    fun aPhoneOnItsSideIsAsItWas() {
        show()
        assertColumn(left = 16.dp, width = 720.dp)
    }
}
