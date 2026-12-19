package app.antresol.mobile.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.events.ServerEvent
import app.antresol.core.session.AuthState
import app.antresol.core.together.TogetherProfile
import app.antresol.core.together.togetherApi
import app.antresol.mobile.AntresolMobileApp
import app.antresol.mobile.together.LiveKitRoomClient
import app.antresol.mobile.together.TogetherBalancePrefs
import app.antresol.ui.playback.VideoPlayerViewModel
import app.antresol.ui.together.TogetherController
import app.antresol.ui.together.TogetherInvites

/**
 * The «together» of one video player, kept in the activity's view-model store beside the player's own view model: the session,
 * its voice room and its microphone live exactly as long as the player does. A change of configuration (the language, a
 * rotation, a font size) re-creates the activity and finds the same controller; the player leaving for good (closed, removed
 * from the recents, destroyed by the system) clears the store, and [onCleared] leaves the session and closes the room. Nothing
 * of it survives the process: a player restored after its death starts alone.
 *
 * Nothing in here holds the activity: what only an activity can do (asking for the microphone) goes through [mic], which the
 * activity sets while it is there.
 */
internal class PlayerTogether private constructor(
    val controller: TogetherController,
    val mic: MicAsker,
    private val invites: TogetherInvites,
) : ViewModel() {
    /** What asks the system for the microphone: the activity that is on screen now (null between two of them). */
    class MicAsker {
        var ask: (suspend () -> Boolean)? = null
    }

    /** The server's events for this session go to the controller; the invitations' source hands them on. */
    private val events: (ServerEvent) -> Unit = controller::onEvent

    /** The session this player was opened for (an invitation, a link) was asked for already: not again after a re-creation. */
    var joinAsked = false

    init {
        invites.sessionEvents = events
    }

    /** The player is gone: out of the session (the server hears it, the room closes, the microphone is let go), for any way it went. */
    fun close() {
        controller.leave(notify = false)
        // only this player's own listener: a newer player may have put its own there already
        if (invites.sessionEvents === events) invites.sessionEvents = null
    }

    override fun onCleared() = close()

    companion object {
        fun create(app: AntresolMobileApp, client: AntresolClient, viewModel: VideoPlayerViewModel): PlayerTogether {
            val signedIn = (app.session.state.value as? AuthState.SignedIn)?.session
            val mic = MicAsker()
            val controller = TogetherController(
                api = client.togetherApi(),
                viewModel = viewModel,
                me = TogetherProfile(id = signedIn?.userId ?: 0L, name = signedIn?.userName.orEmpty(), avatar = signedIn?.avatar.orEmpty()),
                room = LiveKitRoomClient(app),
                scope = viewModel.viewModelScope,
                appScope = app.appScope,
                now = SystemClock::elapsedRealtime,
                micAllowed = { micAllowed(app) },
                requestMic = { mic.ask?.invoke() ?: false },
                balanceStore = TogetherBalancePrefs(app),
            )
            return PlayerTogether(controller, mic, app.togetherInvites)
        }

        private fun micAllowed(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}
