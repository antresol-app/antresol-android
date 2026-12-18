package app.antresol.mobile.update

import app.antresol.ui.update.DismissedUpdate
import app.antresol.ui.update.InstallOrigin
import app.antresol.ui.update.UpdateBanner
import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.install.model.AppUpdateType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The model over Play's own [FakeAppUpdateManager], and the install-source check. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class PlayAppUpdateSourceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fake = FakeAppUpdateManager(context)

    private object Launcher : ActivityResultLauncher<IntentSenderRequest>() {
        override fun launch(input: IntentSenderRequest, options: ActivityOptionsCompat?) = Unit
        override fun unregister() = Unit
        override val contract: ActivityResultContract<IntentSenderRequest, *> = ActivityResultContracts.StartIntentSenderForResult()
    }

    private class Dismissed : DismissedUpdate {
        override var versionCode = 0
    }

    @Test
    fun flexibleUpdateFromAvailableToRestart() = runTest(UnconfinedTestDispatcher()) {
        var storeOpened = 0
        val model = AppUpdateModel(PlayAppUpdateSource(fake), Dismissed(), backgroundScope, openStore = { storeOpened++ })
        fake.setUpdateAvailable(7)
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Available(7, required = false), model.state.value)

        model.update()
        assertTrue(fake.isConfirmationDialogVisible)
        assertEquals(AppUpdateType.FLEXIBLE, fake.typeForUpdateInProgress)
        fake.userAcceptsUpdate()
        fake.downloadStarts()
        assertTrue(model.state.value is UpdateBanner.Downloading)
        fake.downloadCompletes()
        assertEquals(UpdateBanner.Downloaded, model.state.value)

        model.restart()
        assertTrue(fake.isInstallSplashScreenVisible)
        fake.installCompletes()
        assertEquals(UpdateBanner.Hidden, model.state.value)
        assertEquals(0, storeOpened)
    }

    @Test
    fun priorityFourUsesTheImmediateFlow() = runTest(UnconfinedTestDispatcher()) {
        val model = AppUpdateModel(PlayAppUpdateSource(fake), Dismissed(), backgroundScope, openStore = {})
        fake.setUpdateAvailable(7, AppUpdateType.IMMEDIATE)
        fake.setUpdatePriority(4)
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Available(7, required = true), model.state.value)
        model.update()
        assertTrue(fake.isImmediateFlowVisible)
    }

    @Test
    fun noUpdateNoBanner() = runTest(UnconfinedTestDispatcher()) {
        val model = AppUpdateModel(PlayAppUpdateSource(fake), Dismissed(), backgroundScope, openStore = {})
        fake.setUpdateNotAvailable()
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Hidden, model.state.value)
    }

    @Test
    fun onlyAnInstallFromGooglePlayCounts() {
        val pm = shadowOf(context.packageManager)
        pm.setInstallSourceInfo(context.packageName, InstallOrigin.PLAY_STORE, InstallOrigin.PLAY_STORE)
        assertTrue(InstallOrigin.isFromPlay(context))
        pm.setInstallSourceInfo(context.packageName, "com.android.shell", "com.android.shell")
        assertFalse(InstallOrigin.isFromPlay(context))
        pm.setInstallSourceInfo(context.packageName, null, null)
        assertFalse(InstallOrigin.isFromPlay(context))
    }

    @Test
    fun aSideloadedAppNeverShowsTheBanner() = runTest(UnconfinedTestDispatcher()) {
        shadowOf(context.packageManager).setInstallSourceInfo(context.packageName, null, null)
        val model = AppUpdateModel.forApp(context, backgroundScope)
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Hidden, model.state.value)
    }
}
