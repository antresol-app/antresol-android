package app.antresol.mobile.update

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.tasks.Task
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallState
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.ktx.isFlexibleUpdateAllowed
import com.google.android.play.core.ktx.isImmediateUpdateAllowed
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import com.google.android.play.core.install.model.UpdateAvailability as PlayAvailability

/** [AppUpdateSource] over Play's [AppUpdateManager] (or its `FakeAppUpdateManager` in tests). */
class PlayAppUpdateSource(private val manager: AppUpdateManager) : AppUpdateSource {
    override suspend fun check(): UpdateCheck = manager.appUpdateInfo.await().toCheck()

    override fun progress(): Flow<InstallProgress> = callbackFlow {
        val listener = InstallStateUpdatedListener { state -> trySend(state.toProgress()) }
        manager.registerListener(listener)
        awaitClose { manager.unregisterListener(listener) }
    }

    override suspend fun start(immediate: Boolean, launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean {
        // An AppUpdateInfo starts one flow only: ask for a fresh one each time.
        val info = manager.appUpdateInfo.await()
        val options = AppUpdateOptions.newBuilder(if (immediate) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE).build()
        if (!info.isUpdateTypeAllowed(options)) return false
        return manager.startUpdateFlowForResult(info, launcher, options)
    }

    override suspend fun complete() {
        manager.completeUpdate().await()
    }
}

internal fun AppUpdateInfo.toCheck() = UpdateCheck(
    availability = when (updateAvailability()) {
        PlayAvailability.UPDATE_AVAILABLE -> UpdateAvailability.Available
        PlayAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> UpdateAvailability.InProgress
        else -> UpdateAvailability.None
    },
    versionCode = availableVersionCode(),
    priority = updatePriority(),
    flexibleAllowed = isFlexibleUpdateAllowed,
    immediateAllowed = isImmediateUpdateAllowed,
    install = InstallProgress(installStatus().toPhase(), bytesDownloaded(), totalBytesToDownload()),
)

internal fun InstallState.toProgress() = InstallProgress(installStatus().toPhase(), bytesDownloaded(), totalBytesToDownload())

private fun Int.toPhase(): InstallPhase = when (this) {
    InstallStatus.PENDING -> InstallPhase.Pending
    InstallStatus.DOWNLOADING -> InstallPhase.Downloading
    InstallStatus.DOWNLOADED -> InstallPhase.Downloaded
    InstallStatus.INSTALLING -> InstallPhase.Installing
    InstallStatus.INSTALLED -> InstallPhase.Installed
    InstallStatus.FAILED -> InstallPhase.Failed
    InstallStatus.CANCELED -> InstallPhase.Canceled
    else -> InstallPhase.None
}

/** Waits for a Play task; its listener runs where the task completes (no main-looper hop). */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener({ it.run() }) { task ->
        val error = task.exception
        if (error != null) cont.resumeWithException(error) else @Suppress("UNCHECKED_CAST") cont.resume(task.result as T)
    }
}
