package app.antresol.tv

import android.content.Context
import app.antresol.ui.language.LocalizedActivity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.tvprovider.media.tv.TvContractCompat
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import app.antresol.tv.autostart.AutostartController
import app.antresol.tv.autostart.AutostartLauncher
import app.antresol.tv.autostart.AutostartRequest
import app.antresol.tv.autostart.AutostartTarget
import app.antresol.core.session.AuthState
import app.antresol.tv.homechannels.DeepLinkRequest
import app.antresol.tv.settings.LaunchProfilePolicy
import app.antresol.tv.settings.TvSettings
import app.antresol.tv.ui.components.DesignCanvas
import app.antresol.tv.ui.root.AntresolTvRoot
import app.antresol.ui.components.BrandSplash
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolTheme
import app.antresol.ui.theme.AntresolTypography

class MainActivity : LocalizedActivity() {
    override fun profileLanguage(base: Context): String = TvSettings(base).current.profileLanguage

    override fun wrap(base: Context): Context = TvSettings.wrap(base)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AntresolTvApp
        val coldStart = savedInstanceState == null
        if (coldStart) handle(intent)
        // «Спрашивать профиль при запуске»: a start (not a re-creation by the system) with the setting on decides
        // before the shell shows, so nothing in it starts before the question; the splash holds the screen meanwhile.
        // The autostart's target (`handle` above) stays pending: the shell collects it once a profile is signed in, so
        // it applies to the profile picked, under that profile's own gates, if the pick comes within its 60 s.
        val askAtLaunch = app.settings.current.askProfileAtLaunch
        val deciding = mutableStateOf(coldStart && askAtLaunch)
        if (deciding.value) {
            lifecycleScope.launch {
                LaunchProfilePolicy.restoreAndAsk(
                    app.session, lifecycleScope,
                    setting = askAtLaunch,
                    coldStart = true,
                    autostart = AutostartLauncher.isAutostart(intent),
                )
                deciding.value = false
            }
        }
        // While the app is in front, asks once to let the «Antresol» channel onto the home screen (a system dialog).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.homeChannels.pendingBrowsable.filterNotNull().collect { channelId ->
                    app.homeChannels.browsableAsked()
                    try {
                        TvContractCompat.requestChannelBrowsable(this@MainActivity, channelId)
                    } catch (_: RuntimeException) {
                        // A box without the system's dialog: the channel is added from the home screen's own settings.
                    }
                }
            }
        }
        setContent {
            AntresolTvTheme {
                if (deciding.value) BrandSplash() else AntresolTvRoot(app.session, app.serverFinder, app.pairingTicket)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val app = application as AntresolTvApp
        // The autostart brought the running app forward as it was: with «Спрашивать профиль при запуске» on, «Who's
        // watching?» opens over it, and the autostart's target is not applied: the shell is composed and still collects
        // requests, so it would take the target (a channel that plays by itself) under the question, for a profile nobody
        // has confirmed. (A cold start keeps its target: no shell exists until a profile is signed in.)
        val asked = LaunchProfilePolicy.asks(
            setting = app.settings.current.askProfileAtLaunch,
            coldStart = false,
            autostart = AutostartLauncher.isAutostart(intent),
            hasProfile = app.session.state.value is AuthState.SignedIn,
        )
        if (asked) lifecycleScope.launch { app.session.switchProfile() } else handle(intent)
    }

    override fun onStart() {
        super.onStart()
        // Starts or stops the service that opens the app after a boot or a standby, to match the settings
        // (it also comes back after the system or an update stopped it).
        AutostartController.sync(this)
        // Brings Watch Next and the «Antresol» channel up to date (not more often than every few minutes).
        (application as AntresolTvApp).homeChannels.onAppStart()
        // A box stays on for days: the profile (its photo, name, kid flag) is read again on each return,
        // so a photo changed on the web shows without a restart.
        lifecycleScope.launch { (application as AntresolTvApp).session.refreshUser() }
    }

    private fun handle(intent: Intent?) {
        val app = application as AntresolTvApp
        when (intent?.action) {
            ACTION_NOW_PLAYING -> app.nowPlayingRequested.value = true
            // A tile of the TV home screen (Watch Next, the «Antresol» channel): `antresol://play/{id}?u={profile}&n={nonce}`.
            // A link without this install's nonce is not ours and is ignored (another app can start this activity).
            Intent.ACTION_VIEW -> app.homeChannels.parseLink(intent.dataString)?.let {
                app.deepLinkRequested.value = DeepLinkRequest(it, SystemClock.elapsedRealtime())
            }
            AutostartLauncher.ACTION_AUTOSTART -> app.autostartRequested.value = AutostartRequest(
                AutostartTarget.fromKey(intent.getStringExtra(AutostartLauncher.EXTRA_TARGET)),
                SystemClock.elapsedRealtime(),
            )
        }
    }

    companion object {
        /** Opens the now-playing screen (from the media session). */
        const val ACTION_NOW_PLAYING = "app.antresol.tv.action.NOW_PLAYING"
    }
}

/**
 * The Antresol theme with TV type sizes, plus the tv-material theme for TV components, on the design canvas
 * (960×540 dp whatever density the TV reports, see [DesignCanvas]).
 */
@Composable
fun AntresolTvTheme(content: @Composable () -> Unit) {
    DesignCanvas {
        AntresolTheme(typography = AntresolTypography.tv) {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AntresolColors.Label,
                    onPrimary = AntresolColors.LabelInverse,
                    secondary = AntresolColors.Accent,
                    background = AntresolColors.Background,
                    onBackground = AntresolColors.Label,
                    surface = AntresolColors.BackgroundElevated,
                    onSurface = AntresolColors.Label,
                    surfaceVariant = AntresolColors.GlassLight,
                    onSurfaceVariant = AntresolColors.LabelSecondary,
                    border = AntresolColors.Accent,
                    error = AntresolColors.Red,
                ),
                content = content,
            )
        }
    }
}
