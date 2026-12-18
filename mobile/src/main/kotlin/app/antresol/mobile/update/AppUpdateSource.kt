package app.antresol.mobile.update

import app.antresol.ui.update.InstallOrigin
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import kotlinx.coroutines.flow.Flow

/**
 * Google Play's in-app updates as [AppUpdateModel] sees them: [PlayAppUpdateSource] on a device, a fake in tests.
 * Only made for an app installed from Google Play ([InstallOrigin.isFromPlay]).
 */
interface AppUpdateSource {
    /** What Play knows now: is there a newer version, and how far is its download. Throws when Play cannot answer. */
    suspend fun check(): UpdateCheck

    /** The download and install of a flexible update, as it goes. */
    fun progress(): Flow<InstallProgress>

    /**
     * Opens Play's own update screen ([immediate]: the full-screen one; otherwise the flexible one, which downloads in the
     * background). False when Play cannot show it now; its answer comes back through [launcher]'s result.
     */
    suspend fun start(immediate: Boolean, launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean

    /** Installs a downloaded flexible update; Play restarts the app. */
    suspend fun complete()
}

/** One answer of Play's. */
data class UpdateCheck(
    val availability: UpdateAvailability,
    /** The version code of the update on offer (0 when there is none). */
    val versionCode: Int,
    /** The release's in-app update priority (0..5), set when it is uploaded. */
    val priority: Int,
    val flexibleAllowed: Boolean,
    val immediateAllowed: Boolean,
    val install: InstallProgress,
)

enum class UpdateAvailability {
    None,
    Available,

    /** An update this app started (flexible or full-screen) is under way. */
    InProgress,
}

data class InstallProgress(val phase: InstallPhase, val downloadedBytes: Long = 0, val totalBytes: Long = 0) {
    /** 0..1, or null while the size is not known yet. */
    val fraction: Float? get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null

    companion object {
        val Idle = InstallProgress(InstallPhase.None)
    }
}

enum class InstallPhase { None, Pending, Downloading, Downloaded, Installing, Installed, Failed, Canceled }
