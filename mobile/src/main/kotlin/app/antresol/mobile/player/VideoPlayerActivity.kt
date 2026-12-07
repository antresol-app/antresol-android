package app.antresol.mobile.player

import app.antresol.mobile.MobileActivity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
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
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.playback.VideoPlayerOptions
import app.antresol.ui.playback.VideoPlayerViewModel
import app.antresol.ui.sendto.SendToTvModel
import app.antresol.ui.theme.AntresolTheme
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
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
        val client = app.session.client
        // A video of an addon's way comes by a token (see WayTicket); a library item by its id.
        val way = intent.getStringExtra(EXTRA_WAY)?.let { WayTicket.get(it) }
        val itemId = if (way != null) 0L else intent.getLongExtra(EXTRA_ITEM_ID, -1L)
        if (client == null || itemId < 0 || (intent.hasExtra(EXTRA_WAY) && way == null)) {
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

        // Restored after the process was killed: carry on from the saved position, not from the
        // launch's «from the beginning» or its prompt again. (A rotation keeps the view model.)
        val mode = if (savedInstanceState != null) {
            ResumeMode.Resume
        } else {
            intent.getStringExtra(EXTRA_RESUME)?.let { runCatching { ResumeMode.valueOf(it) }.getOrNull() } ?: ResumeMode.Ask
        }
        val settings = app.settings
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

        setContent {
            AntresolTheme {
                VideoPlayerScreen(
                    viewModel = viewModel,
                    inPictureInPicture = inPictureInPicture,
                    canPictureInPicture = canPictureInPicture,
                    onPictureInPicture = ::enterPictureInPicture,
                    onExit = ::finish,
                    sendToTv = sendToTv,
                )
            }
        }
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
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    /** Releases the media session (never outliving the player) and starts the player's final write. */
    private fun closePlayer() {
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
