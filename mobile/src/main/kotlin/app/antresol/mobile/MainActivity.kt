package app.antresol.mobile

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import app.antresol.core.session.AuthState
import app.antresol.mobile.ui.root.AntresolMobileRoot
import app.antresol.ui.theme.AntresolTheme
import app.antresol.mobile.update.AppUpdateHost
import app.antresol.mobile.ui.update.TooOldScreen
import app.antresol.core.api.ClientProtocol
import app.antresol.ui.update.InstallOrigin
import app.antresol.ui.update.ServerUpdateHost
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : MobileActivity() {
    private val app get() = application as AntresolMobileApp

    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark only: light system bar icons on transparent bars, content draws edge to edge.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            AntresolTheme {
                AppUpdateHost(app.updates.play)
                ServerUpdateHost(app.updates.server)
                val tooOld by ClientProtocol.tooOld.collectAsStateWithLifecycle()
                if (tooOld) {
                    // The server no longer serves this app: «Обновите Антресоль» in place of everything.
                    TooOldScreen(
                        fromPlay = InstallOrigin.isFromPlay(this@MainActivity),
                        onOpen = { InstallOrigin.openUpdatePage(this@MainActivity) },
                    )
                } else {
                    AntresolMobileRoot(app.session, app.serverFinder)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // The profile (its photo, name, kid flag) is read again on each return to the app, so a photo
        // changed on the web shows without a restart.
        lifecycleScope.launch { app.session.refreshUser() }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == ACTION_SHOW_NOW_PLAYING) app.playback.nowPlayingRequested = true
        // A link to a watch-together session (`antresol://together/<id>`): the invitation's banner is shown for it. Any app can
        // send such a link, so it never joins: the viewer taps «Смотреть».
        togetherSession(intent)?.let { id ->
            lifecycleScope.launch {
                // A cold start: the profile is signed in a moment later.
                withTimeoutOrNull(SIGN_IN_WAIT_MS) {
                    app.session.state.first { it is AuthState.SignedIn }
                    app.togetherInvites.offerLink(id)
                }
            }
        }
    }

    /** The session a link points to, or null when it is no such link. */
    private fun togetherSession(intent: Intent?): Long? {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return null
        if (uri.scheme != "antresol" || uri.host != "together") return null
        return uri.pathSegments.firstOrNull()?.toLongOrNull()?.takeIf { it > 0 }
    }

    companion object {
        /** The media notification's tap target: open the app on the Now Playing screen. */
        const val ACTION_SHOW_NOW_PLAYING = "app.antresol.mobile.SHOW_NOW_PLAYING"

        /** How long a link to a watch-together session waits for the profile to be signed in (milliseconds). */
        private const val SIGN_IN_WAIT_MS = 15_000L

        /** Restarts the main screen from scratch so a new language reaches every string and server answer. */
        fun restart(activity: ComponentActivity) {
            activity.startActivity(
                Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
            activity.finish()
        }
    }
}
