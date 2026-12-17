package app.antresol.ui.together

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.antresol.core.events.ServerEvent
import app.antresol.core.events.TogetherSessionEventData
import app.antresol.core.together.TogetherAdmin
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherJoin
import app.antresol.core.together.TogetherProfile
import app.antresol.ui.playback.VideoPlayerViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How a session ended on this device. */
enum class TogetherEnd { Left, Ended }

/**
 * «Смотреть вместе» in one phone player: whether the button is there (the server has the feature), the sheet that asks
 * others, and the session this player is in (a [TogetherModel], made when a session is joined, whether this profile asked
 * the others or was asked). Used on the main thread.
 */
class TogetherController(
    private val api: TogetherApi,
    private val viewModel: VideoPlayerViewModel,
    private val me: TogetherProfile,
    private val room: RoomClient,
    /** Where the session's loop and calls run: the player's view model scope. */
    private val scope: CoroutineScope,
    /** Where leaving runs: it must outlive the player. */
    private val appScope: CoroutineScope,
    private val now: () -> Long,
    /** The microphone is allowed to the app. */
    private val micAllowed: () -> Boolean,
    /** Asks the system for the microphone; the answer. Called when a session starts, and when the viewer taps the crossed microphone. */
    private val requestMic: suspend () -> Boolean,
) {
    private val watcher = VideoTogetherPlayer(viewModel)

    /** The voice service answers: the button shows. */
    var available: Boolean by mutableStateOf(false)
        private set

    /** What an administrator needs to set the voice service up, while the server has none (null for anybody else, and when it is there). */
    var setup: TogetherAdmin? by mutableStateOf(null)
        private set

    /** The setup sheet is open. */
    var setupOpen: Boolean by mutableStateOf(false)
        private set

    /** The player's window is a picture-in-picture one: the others' voices are heard there only while the film plays. */
    var inPictureInPicture: Boolean
        get() = watcher.inPictureInPicture
        set(value) {
            watcher.inPictureInPicture = value
        }

    /** The sheet that asks others, while it is open. */
    var invite: TogetherInviteModel? by mutableStateOf(null)

    /** The session this player is in; null while it plays alone. */
    var session: TogetherModel? by mutableStateOf(null)
        private set

    /** Told when the session ends on this device (the viewer left it, or the server closed it): the screen says so. */
    var onEnded: (TogetherEnd) -> Unit = {}

    private var loaded = false

    /** The button: the feature is there, nothing is on, and the player has a library title to ask them to. */
    val canStart: Boolean get() = available && session == null && invite == null && (viewModel.item?.id ?: 0L) > 0L

    /** The button of an administrator on a server without the voice service: it opens the setup instead of the sheet that asks others. */
    val canSetup: Boolean get() = !available && setup != null && session == null

    /** Once, when the player opens: whether the server has the feature. An older server, or a failed call: no button, no error. */
    suspend fun load() {
        if (loaded) return
        loaded = true
        try {
            val config = api.config()
            available = config.available
            setup = if (config.available) null else config.admin
        } catch (e: CancellationException) {
            loaded = false
            throw e
        } catch (_: Exception) {
            available = false
            setup = null
        }
    }

    fun openSetup() {
        if (canSetup) setupOpen = true
    }

    fun closeSetup() {
        setupOpen = false
    }

    /** The button: opens the sheet for the title that plays, from the place it is at. */
    fun openInvite() {
        val itemId = viewModel.item?.id ?: return
        if (session != null || invite != null || itemId <= 0) return
        invite = TogetherInviteModel(api, itemId, viewModel.positionNowMs() / 1000.0) { users ->
            val created = api.create(itemId, users)
            // Ask the room's pass as a member of it, the way every other profile does.
            begin(api.join(created.id))
            created
        }
    }

    fun closeInvite() {
        invite = null
    }

    /** A link or an accepted invitation: joins session [id] and comes into it. Throws what the server said. */
    suspend fun join(id: Long) {
        if (session != null) return
        begin(api.join(id))
    }

    /**
     * Comes into [join]'s session: makes the session and starts it (the room and its data channel do not wait for the
     * microphone), and asks for the microphone meanwhile, once. A refusal goes on without it (the capsule shows the crossed one).
     */
    suspend fun begin(join: TogetherJoin) {
        if (session != null) return
        val model = TogetherModel(
            session = join.session,
            me = me,
            player = watcher,
            room = room,
            api = api,
            scope = scope,
            now = now,
            micAllowed = micAllowed,
        )
        model.onMicNeeded = { scope.launch { model.micPermissionAnswered(requestMic()) } }
        // the room's pass was refused as over: the session is gone, the film plays on alone
        model.onGone = {
            if (session === model) {
                finish()
                onEnded(TogetherEnd.Ended)
            }
        }
        watcher.model = model
        viewModel.watcher = watcher
        session = model
        invite = null
        model.start(join.rtc)
        if (!micAllowed()) scope.launch { model.micPermissionAnswered(requestMic()) }
    }

    /** An event of the stream for the session this player is in: its members changed, or it is over. */
    fun onEvent(event: ServerEvent) {
        val model = session ?: return
        val data = event.decoded<TogetherSessionEventData>() ?: return
        if (data.sessionId != model.sessionId) return
        when (event.type) {
            ServerEvent.TOGETHER_CHANGED -> scope.launch { model.resync() }
            ServerEvent.TOGETHER_ENDED -> {
                model.end()
                finish()
                onEnded(TogetherEnd.Ended)
            }
        }
    }

    /** The app is back on screen: the place may have moved on meanwhile. */
    fun resync() {
        val model = session ?: return
        scope.launch { model.resync() }
    }

    /** The capsule's exit, and the player's closing: leaves the session; the film plays on, alone. */
    fun leave(notify: Boolean = true) {
        val model = session ?: return
        finish()
        if (notify) onEnded(TogetherEnd.Left)
        appScope.launch {
            try {
                api.leave(model.sessionId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the server closes a session nobody is in by itself
            }
        }
    }

    /** The session is over on this device: the room, the film's speed and gain; the player is its own again. */
    private fun finish() {
        val model = session ?: return
        session = null
        viewModel.watcher = null
        watcher.model = null
        model.stop()
    }
}
