package app.antresol.mobile.update

import app.antresol.ui.update.DismissedUpdate
import app.antresol.ui.update.UpdateBanner
import android.app.Activity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import com.google.android.play.core.install.model.ActivityResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The banner's state machine against a scripted Play. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateModelTest {
    private class FakeSource : AppUpdateSource {
        var answer: UpdateCheck? = none()
        var checks = 0
        val starts = mutableListOf<Boolean>()
        var startResult = true
        var completes = 0
        var completeFails = false
        val events = MutableSharedFlow<InstallProgress>(extraBufferCapacity = 8)

        override suspend fun check(): UpdateCheck {
            checks++
            return answer ?: error("Play is not there")
        }

        override fun progress(): Flow<InstallProgress> = events

        override suspend fun start(immediate: Boolean, launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean {
            starts += immediate
            return startResult
        }

        override suspend fun complete() {
            completes++
            if (completeFails) error("cannot install")
        }
    }

    private class Dismissed : DismissedUpdate {
        override var versionCode = 0
    }

    private object Launcher : ActivityResultLauncher<IntentSenderRequest>() {
        override fun launch(input: IntentSenderRequest, options: ActivityOptionsCompat?) = Unit
        override fun unregister() = Unit
        override val contract: ActivityResultContract<IntentSenderRequest, *> = ActivityResultContracts.StartIntentSenderForResult()
    }

    private val source = FakeSource()
    private val dismissed = Dismissed()
    private var clock = 1_000_000L
    private var storeOpened = 0

    private fun TestScope.model(source: AppUpdateSource? = this@AppUpdateModelTest.source) = AppUpdateModel(
        source = source,
        dismissed = dismissed,
        scope = backgroundScope,
        openStore = { storeOpened++ },
        now = { clock },
    )

    private fun test(body: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { body() }

    @Test
    fun availableDownloadsInTheBackgroundThenRestarts() = test {
        source.answer = available(42)
        val model = model()
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Available(42, required = false), model.state.value)

        model.update()
        assertEquals(listOf(false), source.starts) // FLEXIBLE
        model.onFlowResult(Activity.RESULT_OK)
        source.events.emit(InstallProgress(InstallPhase.Downloading, 25, 100))
        assertEquals(UpdateBanner.Downloading(0.25f), model.state.value)
        source.events.emit(InstallProgress(InstallPhase.Downloaded, 100, 100))
        assertEquals(UpdateBanner.Downloaded, model.state.value)

        model.restart()
        assertEquals(1, source.completes)
        assertEquals(0, storeOpened)
    }

    @Test
    fun aFailedDownloadOffersTheUpdateAgain() = test {
        source.answer = available(42)
        val model = model()
        model.onForeground(Launcher)
        model.update()
        source.events.emit(InstallProgress(InstallPhase.Downloading, 1, 100))
        source.events.emit(InstallProgress(InstallPhase.Failed))
        assertEquals(UpdateBanner.Available(42, required = false), model.state.value)
    }

    @Test
    fun laterHidesTheBannerUntilTheNextVersionCode() = test {
        source.answer = available(42)
        val model = model()
        model.onForeground(Launcher)
        model.later()
        assertEquals(UpdateBanner.Hidden, model.state.value)
        assertEquals(42, dismissed.versionCode)

        clock += AppUpdateModel.CHECK_EVERY_MS
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Hidden, model.state.value)

        source.answer = available(43)
        clock += AppUpdateModel.CHECK_EVERY_MS
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Available(43, required = false), model.state.value)
    }

    @Test
    fun playIsAskedAtMostEveryFewHours() = test {
        val model = model()
        model.onForeground(Launcher)
        model.onForeground(Launcher)
        clock += AppUpdateModel.CHECK_EVERY_MS - 1
        model.onForeground(Launcher)
        assertEquals(1, source.checks)
        clock += 1
        model.onForeground(Launcher)
        assertEquals(2, source.checks)
    }

    @Test
    fun aHighPriorityUpdateIsRequiredAndGoesFullScreen() = test {
        source.answer = available(42, priority = 4)
        dismissed.versionCode = 42 // a «Позже» from before does not hide a required one
        val model = model()
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Available(42, required = true), model.state.value)
        model.later()
        assertEquals(UpdateBanner.Available(42, required = true), model.state.value)
        model.update()
        assertEquals(listOf(true), source.starts) // IMMEDIATE
    }

    @Test
    fun aFullScreenUpdateLeftHalfwayIsResumedOnReturn() = test {
        source.answer = available(42, priority = 5)
        val model = model()
        model.onForeground(Launcher)
        model.update()
        model.onBackground(Launcher)
        source.answer = available(42, priority = 5).copy(
            availability = UpdateAvailability.InProgress,
            install = InstallProgress(InstallPhase.Downloading, 10, 100),
        )
        model.onForeground(Launcher) // within the check interval: asked anyway
        assertEquals(listOf(true, true), source.starts)
    }

    @Test
    fun aDownloadStartedEarlierIsShownOnStart() = test {
        source.answer = available(42).copy(
            availability = UpdateAvailability.InProgress,
            install = InstallProgress(InstallPhase.Downloaded, 100, 100),
        )
        val model = model()
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Downloaded, model.state.value)
    }

    @Test
    fun whenPlayCannotShowItsScreenTheStorePageOpens() = test {
        source.answer = available(42)
        source.startResult = false
        val model = model()
        model.onForeground(Launcher)
        model.update()
        assertEquals(1, storeOpened)

        source.startResult = true
        model.update()
        model.onFlowResult(ActivityResult.RESULT_IN_APP_UPDATE_FAILED)
        assertEquals(2, storeOpened)

        model.onFlowResult(Activity.RESULT_CANCELED) // declined: the offer stays
        assertEquals(UpdateBanner.Available(42, required = false), model.state.value)
        assertEquals(2, storeOpened)
    }

    @Test
    fun anUpdateNeitherFlowAllowsOpensTheStorePage() = test {
        source.answer = available(42).copy(flexibleAllowed = false, immediateAllowed = false)
        val model = model()
        model.onForeground(Launcher)
        model.update()
        assertTrue(source.starts.isEmpty())
        assertEquals(1, storeOpened)
    }

    @Test
    fun aFailedInstallOpensTheStorePage() = test {
        source.answer = available(42).copy(install = InstallProgress(InstallPhase.Downloaded, 1, 1))
        source.completeFails = true
        val model = model()
        model.onForeground(Launcher)
        model.restart()
        assertEquals(1, storeOpened)
    }

    @Test
    fun noPlayNoBanner() = test {
        source.answer = null // Play Store missing or not answering
        val model = model()
        model.onForeground(Launcher)
        assertEquals(UpdateBanner.Hidden, model.state.value)
    }

    @Test
    fun notInstalledFromPlayNothingIsAsked() = test {
        val model = model(source = null)
        model.onForeground(Launcher)
        model.update()
        model.restart()
        assertEquals(UpdateBanner.Hidden, model.state.value)
        assertEquals(0, source.checks)
        assertEquals(0, storeOpened)
    }

    private companion object {
        fun none() = UpdateCheck(UpdateAvailability.None, 0, 0, flexibleAllowed = false, immediateAllowed = false, install = InstallProgress.Idle)

        fun available(versionCode: Int, priority: Int = 0) =
            UpdateCheck(UpdateAvailability.Available, versionCode, priority, flexibleAllowed = true, immediateAllowed = true, install = InstallProgress.Idle)
    }
}
