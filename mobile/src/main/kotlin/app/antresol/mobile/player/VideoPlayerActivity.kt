package app.antresol.mobile.player

import app.antresol.mobile.MobileActivity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.graphics.Color
import android.os.Build
import android.Manifest
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaSession
import app.antresol.core.session.AuthState
import app.antresol.core.sendto.sendToApi
import app.antresol.core.ways.WayTicket
import app.antresol.mobile.AntresolMobileApp
import app.antresol.mobile.R
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.playback.VideoPlayerOptions
import app.antresol.ui.playback.VideoPlayerViewModel
import app.antresol.ui.sendto.SendToTvModel
import app.antresol.ui.together.TogetherEnd
import app.antresol.ui.userMessage
import app.antresol.ui.theme.AntresolTheme
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen landscape video playback in its own activity, so it can shrink to
 * picture-in-picture while the rest of the app stays where it was. One instance at a time:
 * starting another video closes the previous player (and its server session).
 */
class VideoPlayerActivity : MobileActivity() {
    private val app get() = application as AntresolMobileApp
    private lateinit var viewModel: VideoPlayerViewModel
    private var mediaSession: MediaSession? = null
    private var inPictureInPicture by mutableStateOf(false)

    /** «Смотреть вместе» of this player: kept with the view model, so a re-created activity finds the same session; null until made. */
    private var together: PlayerTogether? = null
    private var micAnswer: CancellableContinuation<Boolean>? = null
    private val micAsker: suspend () -> Boolean = { requestMic() }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micAnswer?.resume(granted)
        micAnswer = null
    }

    private val canPictureInPicture: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private val pipUpdater = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = updatePictureInPictureParams()
        override fun onVideoSizeChanged(videoSize: VideoSize) = updatePictureInPictureParams()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // The volume keys are the film's at all times: a session may put the phone in communication mode, where the system
        // would otherwise move the call volume (the voices' and the earpiece's) instead.
        volumeControlStream = AudioManager.STREAM_MUSIC
        val client = app.session.client
        if (client == null && savedInstanceState != null) {
            restoreInNewProcess()
            return
        }
        // A video of an addon's way comes by a token (see WayTicket); a library item by its id.
        val way = intent.getStringExtra(EXTRA_WAY)?.let { WayTicket.get(it) }
        val itemId = if (intent.hasExtra(EXTRA_WAY)) 0L else intent.getLongExtra(EXTRA_ITEM_ID, -1L)
        // (A restored player knows the way from its saved state: the token died with the process.)
        if (client == null || itemId < 0 || (intent.hasExtra(EXTRA_WAY) && way == null && savedInstanceState == null)) {
            finish()
            return
        }
        // The previous player (e.g. in picture-in-picture) closes now: its media session goes first,
        // and its final write starts before this one opens a stream.
        current?.get()?.takeIf { it !== this }?.let { previous ->
            previous.closePlayer()
            previous.finish()
        }
        if (savedInstanceState == null) {
            LivePlayerActivity.closeCurrent()
            app.playback.pause()
        }
        current = WeakReference(this)
        // The video belongs to the profile that started it: a profile switch or sign-out closes it.
        val owner = (app.session.state.value as? AuthState.SignedIn)?.session?.let { it.serverId to it.userId }
        lifecycleScope.launch {
            app.session.state.first { state ->
                (state as? AuthState.SignedIn)?.session?.let { it.serverId to it.userId } != owner
            }
            finish()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        // How a first start goes. A player restored after the process was killed goes on with what its saved state says, not
        // from the launch's «from the beginning» or its prompt again. (A rotation keeps the view model.)
        val mode = intent.getStringExtra(EXTRA_RESUME)?.let { runCatching { ResumeMode.valueOf(it) }.getOrNull() } ?: ResumeMode.Ask
        val settings = app.settings
        val togetherSession = intent.getLongExtra(EXTRA_TOGETHER_SESSION, 0L)
        viewModel = ViewModelProvider(
            this,
            viewModelFactory {
                initializer {
                    VideoPlayerViewModel(
                        context = applicationContext,
                        client = client,
                        appScope = app.appScope,
                        itemId = itemId,
                        resume = mode,
                        // A phone scales any decodable video to its screen: only the decoder limits the height.
                        options = VideoPlayerOptions(
                            defaultQuality = settings.videoQuality,
                            limitToDisplay = false,
                            autoplayNext = { settings.autoplayNext },
                        ),
                        pendingWrites = app.pendingWrites,
                        way = way,
                        waysSource = app.ways,
                        // A page that offered the own mark itself is not asked about it again.
                        asksOwnMark = intent.getBooleanExtra(EXTRA_ASKS_OWN_MARK, true),
                        // «Смотреть вместе» (an invitation, a link): starts where the others are, asking nothing.
                        firstStartAtMs = if (togetherSession > 0) intent.getLongExtra(EXTRA_START_AT_MS, 0L) else null,
                        savedState = createSavedStateHandle(),
                    )
                }
            },
        )[VideoPlayerViewModel::class.java]
        // Headset buttons, Bluetooth and the picture-in-picture window's play/pause.
        // A unique id: the previous player's session may not be released yet.
        mediaSession = MediaSession.Builder(this, viewModel.player)
            .setId("$SESSION_ID-${sessionCounter.incrementAndGet()}")
            .build()
        viewModel.player.addListener(pipUpdater)
        updatePictureInPictureParams()
        // «Продолжить на TV»: the TVs of this profile, the place the player is at; a send that is taken pauses here.
        val sendToTv = SendToTvModel(
            api = client.sendToApi(),
            payload = { key -> viewModel.sendPayload(key) },
            // The phone plays nothing saved offline: out of reach, the list fails to load and the button stays hidden.
            isOffline = { false },
            pause = { if (viewModel.player.playWhenReady) viewModel.togglePlayPause() },
            // Outlives the picker and the controls: closing them never cancels a send on a slow connection.
            scope = viewModel.viewModelScope,
        )

        together = makeTogether(client, togetherSession, savedInstanceState != null)
        setContent {
            AntresolTheme {
                VideoPlayerScreen(
                    viewModel = viewModel,
                    inPictureInPicture = inPictureInPicture,
                    canPictureInPicture = canPictureInPicture,
                    onPictureInPicture = ::enterPictureInPicture,
                    onExit = ::finish,
                    sendToTv = sendToTv,
                    together = together?.controller,
                )
            }
        }
    }

    /**
     * The process was killed and the system brings back this activity alone: the session, which the main screen loads
     * on a usual start, is loaded first, then the activity starts over with its saved state.
     */
    private fun restoreInNewProcess() {
        val session = app.session
        if (session.state.value == AuthState.Starting) app.appScope.launch { session.restore() }
        lifecycleScope.launch {
            if (session.state.first { it != AuthState.Starting } is AuthState.SignedIn) recreate() else finish()
        }
    }

    /**
     * «Смотреть вместе»: the controller of this player, which joins [sessionId] at once when the player was opened by an
     * invitation. The controller lives in the view-model store ([PlayerTogether]): a re-created activity takes it over. The
     * microphone is asked for when a session starts (and again when the viewer taps the crossed one).
     */
    private fun makeTogether(client: app.antresol.core.api.AntresolClient, sessionId: Long, restored: Boolean): PlayerTogether {
        val holder = ViewModelProvider(
            this,
            viewModelFactory { initializer { PlayerTogether.create(app, client, viewModel) } },
        )[PlayerTogether::class.java]
        holder.mic.ask = micAsker
        holder.controller.inPictureInPicture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode
        holder.controller.onEnded = { end ->
            viewModel.noticeText = getString(if (end == TogetherEnd.Ended) R.string.together_ended else R.string.together_left)
        }
        lifecycleScope.launch { holder.controller.load() }
        // A restored player (the process was killed) starts alone: the session it was in was left by then. A re-created
        // activity (a rotation, a language change) has joined already.
        if (sessionId > 0 && !restored && !holder.joinAsked) {
            holder.joinAsked = true
            // the view model's scope: a re-creation in the middle of the join does not drop it
            viewModel.viewModelScope.launch {
                try {
                    holder.controller.join(sessionId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    viewModel.noticeText = getString(R.string.together_join_failed, e.userMessage(resources))
                }
            }
        }
        return holder
    }

    /** The system's question for the microphone; false when it is refused (for good too: the question is not shown again). */
    private suspend fun requestMic(): Boolean = suspendCancellableCoroutine { continuation ->
        micAnswer?.cancel()
        micAnswer = continuation
        continuation.invokeOnCancellation { if (micAnswer === continuation) micAnswer = null }
        micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onStart() {
        super.onStart()
        // The place may have moved on while the app was away.
        together?.controller?.resync()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters automatically (setAutoEnterEnabled); older versions need the call.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && ::viewModel.isInitialized && viewModel.player.isPlaying) {
            enterPictureInPicture()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        together?.controller?.inPictureInPicture = isInPictureInPictureMode
    }

    override fun onPause() {
        super.onPause()
        // Start the final progress write before the previous screen resumes and refreshes.
        if (isFinishing) closePlayer()
    }

    override fun onStop() {
        super.onStop()
        // The picture-in-picture window was closed: playback ends with it.
        if (inPictureInPicture) finish()
        if (isFinishing) closePlayer()
    }

    override fun onDestroy() {
        // Normally released in onPause; the ViewModel (and its player) may be cleared before this runs.
        releaseMediaSession()
        // What only an activity can do is not left with the session, which outlives this activity on a re-creation
        together?.let { holder ->
            if (holder.mic.ask === micAsker) holder.mic.ask = null
            holder.controller.onEnded = {}
        }
        micAnswer?.cancel()
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    /** Releases the media session (never outliving the player) and starts the player's final write. */
    private fun closePlayer() {
        // Gone from the player without «Выйти»: leaves the session too (it would stand with a member who is not there).
        // Any other way out (removed from the recents, destroyed by the system) is the view model store's clearing.
        together?.close()
        releaseMediaSession()
        if (::viewModel.isInitialized) viewModel.close()
    }

    private fun releaseMediaSession() {
        if (::viewModel.isInitialized) viewModel.player.removeListener(pipUpdater)
        mediaSession?.release()
        mediaSession = null
    }

    private fun enterPictureInPicture() {
        if (!canPictureInPicture || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
    }

    private fun updatePictureInPictureParams() {
        if (!canPictureInPicture || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !::viewModel.isInitialized) return
        runCatching { setPictureInPictureParams(pictureInPictureParams()) }
    }

    private fun pictureInPictureParams(): PictureInPictureParams {
        val size = viewModel.player.videoSize
        // The system accepts ratios between 1:2.39 and 2.39:1.
        val ratio = if (size.width > 0 && size.height > 0) {
            val value = size.width * size.pixelWidthHeightRatio / size.height
            when {
                value > MAX_RATIO -> Rational(239, 100)
                value < 1 / MAX_RATIO -> Rational(100, 239)
                else -> Rational((size.width * size.pixelWidthHeightRatio).toInt(), size.height)
            }
        } else {
            Rational(16, 9)
        }
        return PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(viewModel.player.isPlaying)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    companion object {
        private const val EXTRA_ITEM_ID = "itemId"
        private const val EXTRA_RESUME = "resume"
        private const val EXTRA_WAY = "way"
        private const val EXTRA_ASKS_OWN_MARK = "asksOwnMark"
        private const val EXTRA_TOGETHER_SESSION = "togetherSession"
        private const val EXTRA_START_AT_MS = "startAtMs"
        private const val SESSION_ID = "antresol-video"
        private const val MAX_RATIO = 2.39f

        private var current: WeakReference<VideoPlayerActivity>? = null
        private val sessionCounter = AtomicInteger()

        /** Closes the open video (for example in picture-in-picture) before something else plays. */
        fun closeCurrent() {
            current?.get()?.let { previous ->
                previous.closePlayer()
                previous.finish()
            }
        }

        /**
         * «Смотреть вместе»: opens the player on [itemId] and joins session [sessionId] in it, starting at [startAtMs] (where the
         * others are).
         */
        fun startTogether(context: Context, itemId: Long, sessionId: Long, startAtMs: Long) {
            context.startActivity(
                Intent(context, VideoPlayerActivity::class.java)
                    .putExtra(EXTRA_ITEM_ID, itemId)
                    .putExtra(EXTRA_RESUME, ResumeMode.Chosen.name)
                    .putExtra(EXTRA_ASKS_OWN_MARK, false)
                    .putExtra(EXTRA_TOGETHER_SESSION, sessionId)
                    .putExtra(EXTRA_START_AT_MS, startAtMs),
            )
        }

        /** Plays what an addon's way answered with; [token] is from [WayTicket.put]. */
        fun startWay(context: Context, token: String) {
            context.startActivity(Intent(context, VideoPlayerActivity::class.java).putExtra(EXTRA_WAY, token))
        }

        /**
         * Plays a movie or episode; a series or season id plays its next episode. [asksOwnMark] false: the page that starts it
         * offered a Family member's own mark itself.
         */
        fun start(context: Context, itemId: Long, resume: ResumeMode, asksOwnMark: Boolean = true) {
            context.startActivity(
                Intent(context, VideoPlayerActivity::class.java)
                    .putExtra(EXTRA_ITEM_ID, itemId)
                    .putExtra(EXTRA_RESUME, resume.name)
                    .putExtra(EXTRA_ASKS_OWN_MARK, asksOwnMark),
            )
        }
    }
}
