package app.antresol.mobile

import android.app.Application
import android.content.res.Resources
import app.antresol.ui.language.ProfileLocaleKeeper
import android.os.Build
import app.antresol.core.api.ServerLanguage
import app.antresol.core.discovery.ServerFinder
import app.antresol.core.model.DeviceInfo
import app.antresol.core.playback.PendingWrites
import app.antresol.core.reading.UnsentPlaces
import app.antresol.core.reading.sendUnsentPlaces
import app.antresol.core.session.AuthState
import app.antresol.core.session.SessionManager
import app.antresol.core.session.StoredSession
import app.antresol.core.cache.JsonCache
import app.antresol.ui.cache.JSON_CACHE_DIR
import app.antresol.core.ways.WaysCatalog
import app.antresol.mobile.playback.PlaybackConnection
import app.antresol.mobile.reader.StoredPlaces
import app.antresol.mobile.reader.whenNetworkIsBack
import app.antresol.mobile.settings.AppSettings
import app.antresol.mobile.together.TogetherFollower
import app.antresol.ui.together.TogetherInvites
import app.antresol.mobile.update.AppUpdateModel
import app.antresol.mobile.update.PhoneUpdates
import app.antresol.ui.update.ServerUpdateModel
import app.antresol.ui.data.DataStoreSessionStore
import app.antresol.ui.discovery.LanDiscovery
import app.antresol.ui.image.AntresolImageLoader
import coil.ImageLoader
import coil.ImageLoaderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** Process-wide objects: the session (API client) and Coil's image loader with the Bearer header. */
open class AntresolMobileApp : Application(), ImageLoaderFactory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var session: SessionManager
        private set

    lateinit var settings: AppSettings
        private set

    /** Final progress writes of closed players and readers, awaited by screens that show progress. */
    val pendingWrites = PendingWrites()

    /** The readers' places the server does not have yet, one store per profile. */
    private val readerPlaces = HashMap<String, UnsentPlaces>()

    fun readerPlaces(session: StoredSession): UnsentPlaces = "${session.serverId}/${session.userId}".let { owner ->
        readerPlaces.getOrPut(owner) { StoredPlaces(this, owner) }
    }

    /** What the addons of the signed-in profile offer (ways to watch, searches); asked once per sign-in. */
    val ways = WaysCatalog { session.client }

    /** What each title plays with «Play»: the way or offer the viewer picked, kept on this device. */
    val wayDefaults: app.antresol.core.ways.WayDefaults by lazy { app.antresol.ui.ways.DeviceWayDefaults(this) }

    /** The view of each series' episode guide («Как в релизах» or «Как в TMDB»), kept on this device. */
    val episodeViews: app.antresol.core.library.EpisodeViewMemory by lazy { app.antresol.ui.format.DeviceEpisodeViewMemory(this) }

    /** Antresol servers on the home network for the server screen (UDP probe + mDNS). */
    var serverFinder: ServerFinder = ServerFinder.None

    /** The invitations to watch together, kept up to date while the app is on screen (see [TogetherFollower]). */
    val togetherInvites = TogetherInvites(appScope)

    /**
     * «Доступно обновление»: Google Play's in-app updates while Play offers one, otherwise the apps' latest release as the
     * server knows it (Play's page, or the GitHub release for an install not from Play).
     */
    val updates by lazy {
        PhoneUpdates(
            play = AppUpdateModel.forApp(this, appScope),
            server = ServerUpdateModel.forApp(this, appScope, BuildConfig.VERSION_CODE, isTv = false) { session.client?.about() },
            scope = appScope,
        )
    }

    /** Music and audiobook playback (the Media3 service behind a controller). */
    lateinit var playback: PlaybackConnection
        private set

    // Text resolved through the application context (the players' view models, the playback
    // notification) follows the profile's language like the activities do.
    private val locale = ProfileLocaleKeeper()

    override fun getResources(): Resources {
        val base = super.getResources()
        if (!::settings.isInitialized) return base
        locale.language = settings.profileLanguage
        return locale.resources(this, base)
    }

    override fun onCreate() {
        super.onCreate()
        // Every call to the server says this app's client protocol level (a server above it answers «Обновите Antresol»).
        app.antresol.core.api.ClientProtocol.identify(DeviceInfo.ANDROID, BuildConfig.VERSION_NAME)
        settings = AppSettings(this)
        serverFinder = LanDiscovery(this, unicastHosts = ::lastServerHost)
        session = SessionManager(
            store = DataStoreSessionStore(this),
            deviceInfo = { id ->
                DeviceInfo(
                    id = id,
                    name = deviceName(),
                    model = Build.MODEL,
                    version = BuildConfig.VERSION_NAME,
                    platform = DeviceInfo.ANDROID,
                )
            },
            language = ::serverLanguage,
            scope = appScope,
            // «Экономия трафика» of this phone, read by the client at every video request.
            dataSaver = { settings.dataSaver },
            // The main screens open with what they showed last time, also without the server.
            cache = JsonCache(cacheDir.resolve(JSON_CACHE_DIR)),
        )
        TogetherFollower(session, appScope, togetherInvites).attach(this)
        playback = PlaybackConnection(this, appScope, settings) { session.client }
        // The last audiobook position must be written before sign-out revokes the token.
        session.beforeSignOut = { playback.stopAndFlush() }
        // Places a reader could not send (no connection) go at the next start, at the next sign-in of their profile, and
        // when a network is back.
        appScope.launch {
            session.state
                .map { (it as? AuthState.SignedIn)?.session }
                .distinctUntilChanged { a, b -> a?.serverId == b?.serverId && a?.userId == b?.userId }
                .collect { sendReaderPlaces(it) }
        }
        whenNetworkIsBack(this) { appScope.launch { sendReaderPlaces((session.state.value as? AuthState.SignedIn)?.session) } }
        // Whatever was playing belongs to the profile that played it.
        appScope.launch {
            session.state
                .map { (it as? AuthState.SignedIn)?.session?.let { s -> s.serverUrl to s.userId } }
                .distinctUntilChanged()
                .drop(1)
                .collect { playback.stop() }
        }
    }

    private fun sendReaderPlaces(signedIn: StoredSession?) {
        val client = session.client?.pinned() ?: return
        val places = signedIn?.let(::readerPlaces) ?: return
        // Tracked only with something to send: the pages showing progress are read again after it.
        if (places.books().isNotEmpty()) pendingWrites.track(appScope.launch { sendUnsentPlaces(client, places) })
    }

    override fun newImageLoader(): ImageLoader = AntresolImageLoader.create(
        context = this,
        baseUrl = { session.client?.baseUrl },
        token = { session.client?.token },
        language = ::serverLanguage,
    )

    /** The last server is also probed directly (when it is a private address). */
    private suspend fun lastServerHost(): List<String> = listOfNotNull(session.lastServerUrl()?.toHttpUrlOrNull()?.host)

    private fun serverLanguage(): String = ServerLanguage.from(settings.effectiveLocale().toLanguageTag())

    companion object {
        /** The phone's marketing-ish name, "Google Pixel 8" or "Samsung SM-S918B", shown in the server's device list. */
        fun deviceName(): String {
            val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.titlecase(Locale.ROOT) }
            val model = Build.MODEL.orEmpty()
            return when {
                model.isBlank() -> manufacturer.ifBlank { "Android" }
                manufacturer.isBlank() || model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "$manufacturer $model"
            }
        }
    }
}
