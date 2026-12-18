package app.antresol.mobile.update

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import app.antresol.core.model.About
import app.antresol.core.model.AndroidAppRelease
import app.antresol.ui.update.DismissedUpdate
import app.antresol.ui.update.ServerUpdateModel
import app.antresol.ui.update.UpdateBanner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Play's offer first, the server's release otherwise; «Обновить» goes where the offer came from. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneUpdatesTest {
    private class FakePlay(var answer: UpdateCheck?) : AppUpdateSource {
        val starts = mutableListOf<Boolean>()
        override suspend fun check(): UpdateCheck = answer ?: error("no Play")
        override fun progress(): Flow<InstallProgress> = emptyFlow()
        override suspend fun start(immediate: Boolean, launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean {
            starts += immediate
            return true
        }
        override suspend fun complete() = Unit
    }

    private val dismissed = object : DismissedUpdate {
        override var versionCode = 0
    }
    private object Launcher : ActivityResultLauncher<IntentSenderRequest>() {
        override fun launch(input: IntentSenderRequest, options: ActivityOptionsCompat?) = Unit
        override fun unregister() = Unit
        override val contract: ActivityResultContract<IntentSenderRequest, *> = ActivityResultContracts.StartIntentSenderForResult()
    }

    private fun check(code: Int) = UpdateCheck(
        if (code > 0) UpdateAvailability.Available else UpdateAvailability.None, code, 0,
        flexibleAllowed = true, immediateAllowed = true, install = InstallProgress.Idle,
    )

    private fun TestScope.setUp(playCode: Int): Triple<PhoneUpdates, FakePlay, MutableList<String>> {
        val scope = backgroundScope
        val stores = mutableListOf<String>()
        val source = FakePlay(check(playCode))
        val play = AppUpdateModel(source, dismissed, scope, openStore = { stores += "play-model" })
        val server = ServerUpdateModel(
            about = { About(androidApp = AndroidAppRelease("1.1.0", 93, 1_000_093, "https://github.com/x")) },
            installedVersionCode = 90, isTv = false, fromPlay = true, dismissed = dismissed, scope = scope,
            open = { stores += "store" },
        )
        play.onForeground(Launcher)
        server.onForeground()
        return Triple(PhoneUpdates(play, server, scope), source, stores)
    }

    @Test
    fun withoutPlaysOfferTheServersReleaseOpensTheStore() = runTest(UnconfinedTestDispatcher()) {
        val (updates, source, stores) = setUp(playCode = 0)
        assertEquals(UpdateBanner.Available(93, required = false, versionName = "1.1.0"), updates.state.value)
        updates.update()
        assertEquals(listOf("store"), stores)
        assertEquals(emptyList<Boolean>(), source.starts)
    }

    @Test
    fun playsOfferGoesThroughPlay() = runTest(UnconfinedTestDispatcher()) {
        val (updates, source, stores) = setUp(playCode = 93)
        assertEquals(UpdateBanner.Available(93, required = false), updates.state.value)
        updates.update()
        assertEquals(listOf(false), source.starts)
        assertEquals(emptyList<String>(), stores)
    }

    @Test
    fun laterHidesBoth() = runTest(UnconfinedTestDispatcher()) {
        val (updates, _, _) = setUp(playCode = 93)
        updates.later()
        assertEquals(UpdateBanner.Hidden, updates.state.value)
        assertEquals(93, dismissed.versionCode)
    }
}
