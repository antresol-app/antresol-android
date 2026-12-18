package app.antresol.ui.update

import android.content.Context
import app.antresol.core.api.ClientProtocol
import app.antresol.core.model.About
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * «Доступно обновление» from the Android apps' latest release as the server knows it (`/api/about`'s `androidApp`; the
 * server reads it from GitHub, the device never does), for phone and TV: offered while its version code (the TV's own for
 * the TV app) is above the installed one, and not put off with «Позже». «Обновить» opens the app's Play page, or the GitHub
 * release for an app not installed from Play ([open] gets null for Play, the release page otherwise).
 *
 * The same answer carries the lowest client protocol level of each platform: an app below it is too old
 * ([ClientProtocol.tooOld], «Обновите Антресоль»).
 *
 * Asked on each return to the app, at most every [checkEveryMs]; again on the next return while no server answered.
 */
class ServerUpdateModel(
    private val about: suspend () -> About?,
    private val installedVersionCode: Int,
    private val isTv: Boolean,
    private val fromPlay: Boolean,
    private val dismissed: DismissedUpdate,
    private val scope: CoroutineScope,
    private val open: (releasePage: String?) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val checkEveryMs: Long = CHECK_EVERY_MS,
) {
    private val _state = MutableStateFlow<UpdateBanner>(UpdateBanner.Hidden)
    val state: StateFlow<UpdateBanner> = _state.asStateFlow()

    private var lastCheckAt: Long? = null
    private var page: String? = null
    private var checking: Job? = null

    /** The app is in front: asks the server when it is time. */
    fun onForeground() {
        if (checking?.isActive == true) return
        if (lastCheckAt?.let { now() - it < checkEveryMs } == true) return
        checking = scope.launch {
            val answer = runCatching { about() }.getOrNull() ?: return@launch
            lastCheckAt = now()
            if (ClientProtocol.isTooOld(answer)) ClientProtocol.reportTooOld()
            val release = answer.androidApp
            val code = release?.let { if (isTv) it.tvVersionCode else it.versionCode } ?: 0
            page = release?.page?.takeIf { it.isNotBlank() }
            _state.value = if (release != null && code > installedVersionCode && code > dismissed.versionCode) {
                UpdateBanner.Available(code, required = false, versionName = release.version, fromGitHub = !fromPlay)
            } else {
                UpdateBanner.Hidden
            }
        }
    }

    /** «Обновить»: the Play page, or the GitHub release. */
    fun update() {
        if (_state.value !is UpdateBanner.Available) return
        open(if (fromPlay) null else page)
    }

    /** «Позже»: hidden until a newer version comes. */
    fun later() {
        val offer = _state.value as? UpdateBanner.Available ?: return
        dismissed.versionCode = offer.versionCode
        _state.value = UpdateBanner.Hidden
    }

    companion object {
        /** The server is asked again on a return to the app after this long (30 minutes; it answers from its cache). */
        const val CHECK_EVERY_MS = 30 * 60 * 1000L

        /** The app's model; [versionCode] is the installed one (BuildConfig), [about] null while no server is configured. */
        fun forApp(context: Context, scope: CoroutineScope, versionCode: Int, isTv: Boolean, about: suspend () -> About?): ServerUpdateModel {
            val app = context.applicationContext
            return ServerUpdateModel(about, versionCode, isTv, InstallOrigin.isFromPlay(app), PrefsDismissedUpdate(app), scope, open = { page ->
                InstallOrigin.openUpdatePage(app, page)
            })
        }
    }
}
