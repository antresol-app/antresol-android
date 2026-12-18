package app.antresol.ui.update

import android.app.Activity
import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.ActivityResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the «Доступно обновление» banner shows. */
sealed interface UpdateBanner {
    data object Hidden : UpdateBanner

    /** «Доступно обновление» [Обновить] [Позже]; a [required] one (Play priority ≥ 4) has no «Позже» and opens the full-screen flow. */
    data class Available(val versionCode: Int, val required: Boolean) : UpdateBanner

    /** «Загружается обновление…», [fraction] 0..1 or null while unknown. */
    data class Downloading(val fraction: Float?) : UpdateBanner

    /** «Обновление загружено» [Перезапустить]. */
    data object Downloaded : UpdateBanner
}

/** The version code whose banner the viewer put off with «Позже». */
interface DismissedUpdate {
    var versionCode: Int
}

/**
 * The in-app update banner of both apps. Asks Play on each return to the app, at most every [checkEveryMs] (always while
 * a download is under way); a FLEXIBLE update is downloaded in the background and installed with «Перезапустить», a
 * required one (priority ≥ 4) goes through Play's full-screen IMMEDIATE flow, which is started again when the app comes back
 * in the middle of it. «Позже» hides the banner until a newer version code. When Play's screen cannot be shown or fails,
 * the app's Play page opens instead ([openStore]).
 *
 * [source] null (the app did not come from Google Play): the banner stays hidden and nothing is asked.
 */
class AppUpdateModel(
    private val source: AppUpdateSource?,
    private val dismissed: DismissedUpdate,
    private val scope: CoroutineScope,
    private val openStore: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val checkEveryMs: Long = CHECK_EVERY_MS,
) {
    private val _state = MutableStateFlow<UpdateBanner>(UpdateBanner.Hidden)
    val state: StateFlow<UpdateBanner> = _state.asStateFlow()

    private var launcher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var lastCheckAt: Long? = null
    private var lastCheck: UpdateCheck? = null
    private var immediateStarted = false
    private var checking: Job? = null
    private var following: Job? = null

    /** The app is in front ([launcher] shows Play's screens): asks Play when it is time. */
    fun onForeground(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        source ?: return
        this.launcher = launcher
        val busy = immediateStarted || _state.value is UpdateBanner.Downloading || _state.value is UpdateBanner.Downloaded
        val due = lastCheckAt?.let { now() - it >= checkEveryMs } ?: true
        if (busy || due) check()
    }

    fun onBackground(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        if (this.launcher === launcher) this.launcher = null
    }

    /** «Обновить». */
    fun update() {
        val source = source ?: return
        val offer = _state.value as? UpdateBanner.Available ?: return
        val check = lastCheck
        val immediate = offer.required
        val allowed = check != null && (if (immediate) check.immediateAllowed else check.flexibleAllowed)
        val launcher = launcher
        if (!allowed || launcher == null) {
            openStore()
            return
        }
        scope.launch {
            val started = runCatching { source.start(immediate, launcher) }.getOrDefault(false)
            if (!started) {
                openStore()
                return@launch
            }
            if (immediate) immediateStarted = true else follow()
        }
    }

    /** «Позже»: hidden until a newer version comes. */
    fun later() {
        val offer = _state.value as? UpdateBanner.Available ?: return
        if (offer.required) return
        dismissed.versionCode = offer.versionCode
        _state.value = UpdateBanner.Hidden
    }

    /** «Перезапустить»: Play installs the downloaded update and starts the app again. */
    fun restart() {
        val source = source ?: return
        if (_state.value != UpdateBanner.Downloaded) return
        scope.launch { runCatching { source.complete() }.onFailure { openStore() } }
    }

    /** The result of Play's update screen. */
    fun onFlowResult(resultCode: Int) {
        when (resultCode) {
            Activity.RESULT_OK -> Unit // the download's progress drives the banner
            ActivityResult.RESULT_IN_APP_UPDATE_FAILED -> {
                immediateStarted = false
                openStore()
            }
            else -> immediateStarted = false // declined: the offer stays
        }
    }

    private fun check() {
        val source = source ?: return
        if (checking?.isActive == true) return
        checking = scope.launch {
            val check = runCatching { source.check() }.getOrNull()
            lastCheckAt = now()
            lastCheck = check
            if (check == null) {
                // Play is missing or cannot answer: no banner.
                if (_state.value is UpdateBanner.Available) _state.value = UpdateBanner.Hidden
                return@launch
            }
            apply(check)
        }
    }

    private fun apply(check: UpdateCheck) {
        when (check.install.phase) {
            InstallPhase.Downloaded -> {
                _state.value = UpdateBanner.Downloaded
                return
            }
            InstallPhase.Pending, InstallPhase.Downloading -> if (!immediateStarted) {
                _state.value = UpdateBanner.Downloading(check.install.fraction)
                follow()
                return
            }
            else -> Unit
        }
        when (check.availability) {
            UpdateAvailability.InProgress -> {
                // Back in the middle of the full-screen update: Play's screen comes back.
                val launcher = launcher
                if (immediateStarted && launcher != null) {
                    scope.launch { if (runCatching { source?.start(true, launcher) }.getOrNull() != true) immediateStarted = false }
                }
            }
            UpdateAvailability.Available -> {
                immediateStarted = false
                val required = check.priority >= REQUIRED_PRIORITY && check.immediateAllowed
                _state.value = if (!required && check.versionCode <= dismissed.versionCode) {
                    UpdateBanner.Hidden
                } else {
                    UpdateBanner.Available(check.versionCode, required)
                }
            }
            UpdateAvailability.None -> {
                immediateStarted = false
                _state.value = UpdateBanner.Hidden
            }
        }
    }

    /** Follows a flexible download until it is installed, fails or is canceled. */
    private fun follow() {
        val source = source ?: return
        if (following?.isActive == true) return
        following = scope.launch {
            source.progress().collect { progress ->
                when (progress.phase) {
                    InstallPhase.Pending, InstallPhase.Downloading -> _state.value = UpdateBanner.Downloading(progress.fraction)
                    InstallPhase.Downloaded -> _state.value = UpdateBanner.Downloaded
                    InstallPhase.Installed -> _state.value = UpdateBanner.Hidden
                    // The offer comes back as it was.
                    InstallPhase.Failed, InstallPhase.Canceled -> lastCheck?.let { last ->
                        _state.value = if (last.versionCode > 0) {
                            UpdateBanner.Available(last.versionCode, last.priority >= REQUIRED_PRIORITY && last.immediateAllowed)
                        } else {
                            UpdateBanner.Hidden
                        }
                    }
                    InstallPhase.Installing, InstallPhase.None -> Unit
                }
            }
        }
    }

    companion object {
        /** Play is asked again on a return to the app after this long (4 hours). */
        const val CHECK_EVERY_MS = 4 * 60 * 60 * 1000L

        /** In-app update priority from which an update is required (Play's full-screen flow). */
        const val REQUIRED_PRIORITY = 4

        /** The app's model: Play's updates when Google Play installed it, nothing otherwise. */
        fun forApp(context: Context, scope: CoroutineScope): AppUpdateModel {
            val app = context.applicationContext
            val source = if (InstallOrigin.isFromPlay(app)) PlayAppUpdateSource(AppUpdateManagerFactory.create(app)) else null
            return AppUpdateModel(source, PrefsDismissedUpdate(app), scope, openStore = { InstallOrigin.openStorePage(app) })
        }
    }
}

/** [DismissedUpdate] in the app's private preferences. */
class PrefsDismissedUpdate(context: Context) : DismissedUpdate {
    private val prefs = context.getSharedPreferences("antresol_app_update", Context.MODE_PRIVATE)
    override var versionCode: Int
        get() = prefs.getInt(KEY, 0)
        set(value) = prefs.edit().putInt(KEY, value).apply()

    private companion object {
        const val KEY = "dismissed_version_code"
    }
}
