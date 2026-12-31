package app.antresol.tv

import android.content.Context
import app.antresol.ui.language.LocalizedActivity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import app.antresol.ui.update.InstallOrigin
import app.antresol.ui.update.ServerUpdateHost
import app.antresol.core.api.ClientProtocol
import app.antresol.tv.ui.update.TooOldScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.tvprovider.media.tv.TvContractCompat
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import app.antresol.core.events.EventStream
import app.antresol.core.events.ServerEvent
import app.antresol.core.events.Reconnect
import java.util.concurrent.atomic.AtomicInteger
import app.antresol.core.sendto.sendToApi
import app.antresol.ui.sendto.OfferCheckReason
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
import app.antresol.tv.ui.components.PointerClicks
import app.antresol.tv.ui.components.ScreenEvents
import app.antresol.tv.ui.root.AntresolTvRoot
import app.antresol.ui.components.BrandSplash
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolTheme
import app.antresol.ui.theme.AntresolTypography

class MainActivity : LocalizedActivity() {
    /** Why the next start asks for the offer: set by the intent that started the app; a plain return is RESUME. */
    private var offerReason: OfferCheckReason? = null

    override fun profileLanguage(base: Context): String = TvSettings(base).current.profileLanguage

    override fun wrap(base: Context): Context = TvSettings.wrap(base)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AntresolTvApp
        val coldStart = savedInstanceState == null
        if (coldStart) handle(intent)
        offerReason = if (coldStart) AutostartLauncher.offerCheckReason(intent) else OfferCheckReason.LAUNCH
        // «Продолжить на TV»: while the app is on screen, the offer is asked for and the server's events are heard.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val reason = offerReason ?: OfferCheckReason.RESUME
                offerReason = null
                followOffers(app, reason)
            }
        }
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
                ServerUpdateHost(app.updates)
                val tooOld by ClientProtocol.tooOld.collectAsStateWithLifecycle()
                when {
                    // The server no longer serves this app: «Обновите Antresol» in place of everything.
                    tooOld -> TooOldScreen(
                        fromPlay = InstallOrigin.isFromPlay(this@MainActivity),
                        onOpen = { InstallOrigin.openUpdatePage(this@MainActivity) },
                        onBack = { finish() },
                    )
                    deciding.value -> BrandSplash()
                    else -> AntresolTvRoot(app.session, app.serverFinder, app.pairingTicket)
                }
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
        // The autostart brought the app forward: it asks for the offer as such (the next start does, or now if that was it).
        if (AutostartLauncher.isAutostart(intent)) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                lifecycleScope.launch { app.offers.check(OfferCheckReason.AUTOSTART) }
            } else {
                offerReason = OfferCheckReason.AUTOSTART
            }
        }
    }

    /**
     * The offer follows the session while the app is on screen: «Кто смотрит?» hides it and asks nothing; a signed-in
     * profile asks for it ([reason] first, [OfferCheckReason.PROFILE_CHOSEN] after the picker) and hears the server's
     * events on a stream of its own token, which a profile switch or a sign-out cancels (and the app leaving the
     * screen, with the caller). Every (re)connection of the stream asks again: an offer sent while it was down.
     * What the addons offer follows the same stream: one that starts after the app did shows its buttons then.
     */
    private suspend fun followOffers(app: AntresolTvApp, reason: OfferCheckReason) {
        val offers = app.offers
        var next = reason
        var picked = false
        app.session.state
            .map { state ->
                OfferSession(
                    token = (state as? AuthState.SignedIn)?.session?.token,
                    picking = state is AuthState.ChooseProfile,
                )
            }
            .distinctUntilChanged()
            .collectLatest { session ->
                offers.picking = session.picking
                if (session.picking) {
                    picked = true
                    return@collectLatest
                }
                val client = app.session.client
                if (session.token == null || client == null) {
                    offers.setApi(null, null)
                    return@collectLatest
                }
                offers.setApi(client.sendToApi(), session.token)
                val first = if (picked) OfferCheckReason.PROFILE_CHOSEN else next
                picked = false
                next = OfferCheckReason.RESUME
                coroutineScope {
                    launch { offers.check(first) }
                    // Streams that ended on a 401 since the last connection: the session decides about the profile; one
                    // that stays gets a new stream after the stream's usual wait (1, 2, 4 … 60 s).
                    val refused = AtomicInteger(0)
                    while (true) {
                        // Comes from the stream's own thread: the check runs on the main one, and the stream reads on.
                        EventStream.start(client, onConnected = {
                            refused.set(0)
                            launch { offers.check(OfferCheckReason.EVENT) }
                            launch { app.ways.refresh() }
                        }).collect { event ->
                            if (event.type == ServerEvent.ADDONS_CHANGED) launch { app.ways.refresh() }
                            offers.onEvent(event)
                        }
                        delay(Reconnect.delay(refused.getAndIncrement(), null))
                    }
                }
            }
    }

    /** What the offer follows of the session. */
    private data class OfferSession(val token: String?, val picking: Boolean)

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
 * (960×540 dp whatever density the TV reports, see [DesignCanvas]), where a mouse click works too ([PointerClicks]).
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
            ) {
                ScreenEvents()
                PointerClicks(content)
            }
        }
    }
}
