package app.antresol.tv.settings

import app.antresol.core.session.AuthState
import app.antresol.core.session.SessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * «Спрашивать профиль при запуске»: whether the app opens «Who's watching?» over the profile it restored.
 * Only a start of the app asks, and the autostart (the TV or box came on, or woke); coming back to the app from
 * the background never does. With no restored profile the picker is the first screen anyway.
 */
object LaunchProfilePolicy {
    /**
     * @param setting the switch in Settings.
     * @param coldStart the activity was just created (not re-created by the system, e.g. for a new language).
     * @param autostart the launch came from «Открывать Antresol при включении».
     * @param hasProfile a profile was restored from the saved session.
     */
    fun asks(setting: Boolean, coldStart: Boolean, autostart: Boolean, hasProfile: Boolean): Boolean =
        setting && (coldStart || autostart) && hasProfile

    /** How long a start waits for the saved session to be read back (its `/api/me`) before the picker opens over it. */
    const val RESTORE_WAIT_MS = 2_000L

    /**
     * Restores the saved session (when this process has not yet), then opens the picker over it when [asks]. The wait
     * keeps Cancel on the picker from returning to a profile whose name, photo and kid flag are still unknown, and the
     * shell has not been shown yet, so nothing in it starts before the question. True when the picker was opened.
     */
    suspend fun restoreAndAsk(
        session: SessionManager,
        scope: CoroutineScope,
        setting: Boolean,
        coldStart: Boolean,
        autostart: Boolean,
        waitMs: Long = RESTORE_WAIT_MS,
    ): Boolean {
        if (session.state.value == AuthState.Starting) {
            // The restore runs on in [scope] when the wait is over (it is not cancelled with it).
            withTimeoutOrNull(waitMs) { scope.launch { session.restore() }.join() }
        }
        val asking = asks(setting, coldStart, autostart, hasProfile = session.state.value is AuthState.SignedIn)
        if (asking) session.switchProfile()
        return asking
    }
}
