package app.antresol.tv.ui.shell

import android.annotation.SuppressLint
import android.app.Activity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import app.antresol.tv.ui.components.LocalFocusMemories
import app.antresol.tv.ui.components.FocusMemory
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.State
import kotlinx.coroutines.Job
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.activity.compose.BackHandler
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.filterNotNull
import android.content.ContextWrapper
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.antresol.core.model.Card
import app.antresol.core.model.Kind
import app.antresol.core.model.ShuffleSource
import app.antresol.core.session.AuthState
import app.antresol.core.session.SessionManager
import app.antresol.tv.AntresolTvApp
import app.antresol.tv.R as TvR
import app.antresol.tv.playback.AudioContent
import app.antresol.ui.LoadState
import app.antresol.ui.cache.CacheModel
import coil.imageLoader
import app.antresol.tv.ui.LocalMediaUrls
import app.antresol.tv.ui.browse.CardGridScreen
import app.antresol.tv.ui.browse.GridCatalog
import app.antresol.tv.ui.browse.CatalogViewModel
import app.antresol.tv.ui.browse.CardGridViewModel
import app.antresol.tv.ui.browse.GridKind
import app.antresol.tv.ui.browse.GridSource
import app.antresol.tv.ui.browse.ShelvesScreen
import app.antresol.tv.ui.browse.ShelvesViewModel
import app.antresol.tv.ui.channels.ChannelsScreen
import app.antresol.tv.ui.comics.ComicReaderScreen
import app.antresol.tv.ui.comics.ComicReaderViewModel
import app.antresol.tv.ui.components.GlassNotice
import app.antresol.tv.ui.components.HeldKeyGuard
import app.antresol.tv.ui.components.LinkButton
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.TopNavHeight
import app.antresol.tv.ui.components.TvIcons
import app.antresol.tv.ui.detail.DetailScreen
import app.antresol.tv.ui.detail.DetailViewModel
import app.antresol.tv.ui.home.HomeScreen
import app.antresol.tv.ui.home.HomeViewModel
import app.antresol.core.ways.WayTicket
import app.antresol.core.ways.WayPlayback
import app.antresol.core.ways.PlaybackDisplay
import app.antresol.core.model.Offer
import app.antresol.core.ways.waysApi
import app.antresol.core.ways.catalogApi
import app.antresol.core.model.OfferCaps
import app.antresol.core.model.RunRequest
import app.antresol.ui.sendto.OfferPlayer
import kotlin.coroutines.cancellation.CancellationException
import app.antresol.ui.load
import app.antresol.tv.ui.music.SongsScreen
import app.antresol.tv.ui.music.SongsViewModel
import app.antresol.tv.ui.nowplaying.NowPlayingScreen
import app.antresol.tv.ui.nowplaying.NowPlayingViewModel
import app.antresol.tv.homechannels.HomeLink
import app.antresol.tv.ui.player.LivePlayerScreen
import app.antresol.tv.ui.player.PlayerScreen
import app.antresol.tv.ui.player.TrailerEmbedScreen
import app.antresol.tv.ui.player.TrailerPlayerScreen
import app.antresol.ui.trailers.TrailerPlayerViewModel
import app.antresol.tv.ui.player.PlayerViewModel
import app.antresol.tv.ui.search.BrowseTarget
import app.antresol.tv.ui.search.SearchScreen
import app.antresol.tv.ui.search.SearchViewModel
import app.antresol.tv.ui.settings.SettingsScreen
import app.antresol.tv.ui.requests.MyRequestsScreen
import app.antresol.tv.ui.requests.RequestsScreen
import app.antresol.ui.requests.MyRequestsViewModel
import app.antresol.ui.requests.PendingRequestsViewModel
import app.antresol.ui.requests.RequestsViewModel
import app.antresol.core.requests.requestsApi
import app.antresol.core.model.KidRequest
import app.antresol.core.model.RequestSearchKind
import app.antresol.core.model.RequestStatus
import app.antresol.ui.userMessage
import app.antresol.ui.R
import app.antresol.core.channels.ChannelFilter
import app.antresol.tv.autostart.AutostartTarget
import app.antresol.tv.autostart.ChannelAutostart
import app.antresol.tv.autostart.ChannelStart
import app.antresol.tv.autostart.LastChannel
import app.antresol.core.channels.LiveApi
import app.antresol.core.channels.liveApi
import app.antresol.core.channels.LiveTvSession
import app.antresol.ui.channels.ChannelPrefsModel
import app.antresol.ui.channels.ChannelsView
import app.antresol.ui.channels.ChannelsViewModel
import app.antresol.ui.channels.channelPrefsApi
import app.antresol.ui.channels.channelsApi
import app.antresol.ui.language.UiLanguageModel
import app.antresol.ui.history.DeviceHistoryModel
import app.antresol.ui.history.deviceHistoryApi
import app.antresol.ui.language.uiLanguageApi
import app.antresol.tv.ui.settings.restartInNewLanguage
import app.antresol.ui.playback.LivePlayerViewModel
import app.antresol.ui.playback.DeviceCaps
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The signed-in app: top pill navigation over a NavHost of tab screens and detail pages.
 * The navigation hides while a tab's content is scrolled down and comes back when it gets focus.
 */
@Composable
fun MainShell(session: SessionManager, state: AuthState.SignedIn) {
    // The shell's own ViewModel store: its back stack ViewModels (a playing video, a comic's final
    // save) are cleared when the profile changes or the session expires. It lives in an
    // Activity-retained holder, so a configuration change that recreates the Activity (a locale
    // change) keeps playback and page state. Taken first, so it is cleared after the NavHost left.
    val stores: ShellStores = viewModel()
    val profile = state.session.serverId to state.session.userId
    // «Отдельная история на этом устройстве» switched (here, or for this TV on the web): every page
    // shows another history now (Home's Continue Watching, watched marks, progress), so the screens
    // start again as after a profile switch. The first answer of `/api/me` is not a switch.
    val history = state.user?.let { it.deviceHistory?.id ?: 0L }
    var shownHistory by rememberSaveable(profile) { mutableStateOf(history) }
    var generation by rememberSaveable(profile) { mutableIntStateOf(0) }
    if (history != null && history != shownHistory) {
        if (shownHistory != null) generation++
        shownHistory = history
    }
    val key = ShellKey(profile.first, profile.second, generation)
    val viewModelStoreOwner = remember(key) {
        object : ViewModelStoreOwner {
            override val viewModelStore = stores.storeFor(key)
        }
    }
    val activity = LocalContext.current.findActivity()
    DisposableEffect(viewModelStoreOwner) {
        onDispose { if (activity?.isChangingConfigurations != true) stores.release(key) }
    }
    key(key) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides viewModelStoreOwner) {
            ShellContent(session, state)
        }
    }
}

/** Whose screens the shell shows: a profile on a server, and how often its device's history changed since. */
data class ShellKey(val serverId: String, val userId: Long, val historyGeneration: Int)

/** Per-profile ViewModel stores of the shell, retained across Activity recreation. */
class ShellStores : ViewModel() {
    private val stores = HashMap<ShellKey, ViewModelStore>()

    fun storeFor(key: ShellKey): ViewModelStore = stores.getOrPut(key) { ViewModelStore() }

    fun release(key: ShellKey) {
        stores.remove(key)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach(ViewModelStore::clear)
        stores.clear()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ShellContent(session: SessionManager, state: AuthState.SignedIn) {
    val client = session.requireClient()
    val app = LocalContext.current.applicationContext as AntresolTvApp
    val update by app.updates.state.collectAsStateWithLifecycle()
    val audio = app.audio
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    // The shell's store, for what a tab root loads: a tab left for TAB_RESET_MS is cleared back to its root (scroll and
    // focus start over), but its data stays, so coming back shows it at once and refreshes it in place instead of
    // reloading it from the server behind a spinner.
    val tabData = checkNotNull(LocalViewModelStoreOwner.current)
    // The interface follows the profile's language: a different one restarts the screens in it.
    val hostActivity = LocalContext.current.findActivity()
    val uiLanguage: UiLanguageModel = viewModel(key = "ui-language") {
        UiLanguageModel(client.uiLanguageApi(), app.settings) { hostActivity?.let(::restartInNewLanguage) }
    }
    LaunchedEffect(uiLanguage) { uiLanguage.refresh() }
    val backStack by navController.currentBackStackEntryAsState()
    val selectedTab = NavTab.entries.firstOrNull { tab ->
        backStack?.destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
    }
    // The nearest tab below the current page in the back stack: the section a detail page belongs to.
    // Settings belongs to the gear in the nav, not to the tab it was opened from.
    @SuppressLint("RestrictedApi") // Navigation has no public way to read the whole stack; see currentTab() too when it is upgraded.
    val stack by navController.currentBackStack.collectAsStateWithLifecycle()
    val inSettings = backStack?.destination?.let { it.hasRoute(SettingsRoute::class) || it.hasRoute(MyRequestsRoute::class) || it.hasRoute(RequestsRoute::class) } == true
    val contextTab = if (inSettings) {
        null
    } else {
        stack.asReversed().firstNotNullOfOrNull { entry ->
            NavTab.entries.firstOrNull { tab -> entry.destination.hasRoute(tab.route::class) }
        }
    }
    // Full-screen experiences hide the nav; detail, grid and settings pages keep it (no tab selected).
    val fullScreen = backStack?.destination?.let { destination ->
        destination.hasRoute(PlayerRoute::class) || destination.hasRoute(ComicReaderRoute::class) ||
            destination.hasRoute(NowPlayingRoute::class) || destination.hasRoute(LiveRoute::class) ||
            destination.hasRoute(TrailerRoute::class) ||
            destination.hasRoute(ShellRootRoute::class)
    } ?: true
    var panelOpen by remember { mutableStateOf(false) }
    val navVisible = !fullScreen && !panelOpen
    var contentAtTop by remember { mutableStateOf(true) }
    LaunchedEffect(backStack?.id) {
        contentAtTop = true
        panelOpen = false
    }
    var notice by remember { mutableStateOf<String?>(null) }
    val resources = LocalContext.current.resources
    var navFocused by remember { mutableStateOf(false) }
    // The offer's banner («Продолжить на TV») has the focus: the page does not take it back meanwhile.
    var offerFocused by remember { mutableStateOf(false) }
    val showNav = navVisible && (navFocused || contentAtTop)
    val navAlphaState = animateFloatAsState(if (showNav) 1f else 0f, tween(AntresolMotion.MEDIUM_MS), label = "nav-alpha")
    val navAlpha by navAlphaState
    // Changes with the end of the fade, not with every frame of it.
    val navSeen by remember(navAlphaState) { derivedStateOf { navAlphaState.value > 0f } }

    // A title off the library (an addon's search result) opens the page made from its TMDB id; anything else its card.
    val open: (Card) -> Unit = { card ->
        if (card.opensTitlePage) navController.navigate(TitleRoute(card.kind, card.tmdbId ?: 0)) else navController.navigate(DetailRoute(card))
    }
    val play: (Long, ResumeMode) -> Unit = { id, mode ->
        // Video takes over the screen and the speakers.
        audio.pause()
        navController.navigate(PlayerRoute(id, mode.name))
    }
    // A page that shows the member's own mark itself («Вернуться к своей отметке») says so: the player does not ask again.
    val playFromPage: (Long, ResumeMode, Boolean) -> Unit = { id, mode, askOwn ->
        audio.pause()
        navController.navigate(PlayerRoute(id, mode.name, askOwn = askOwn))
    }
    // A way may pick a quality by what the TV plays: the decoder limits it (as the player does).
    val wayMaxHeight: suspend () -> Int? = {
        withContext(Dispatchers.Default) { runCatching { DeviceCaps.current(app).maxHeight }.getOrNull() }
    }
    // What the server is told this TV plays when a title's offers are asked.
    val offerCaps: suspend () -> OfferCaps = {
        withContext(Dispatchers.Default) { runCatching { DeviceCaps.offerCaps(app, client.dataSaverOn) }.getOrDefault(OfferCaps()) }
    }
    // What an addon's way answered with plays in the same player.
    val playWay: (WayPlayback) -> Unit = { playback ->
        audio.pause()
        navController.navigate(PlayerRoute(0, ResumeMode.Resume.name, WayTicket.put(playback)))
    }
    // Hero Play and Continue Watching: video cards resume in the player, anything else opens its page.
    val playCard: (Card) -> Unit = { card ->
        if (card.kind in Kind.VIDEO) play(card.id, ResumeMode.Resume) else open(card)
    }
    val nowPlaying: () -> Unit = { navController.navigate(NowPlayingRoute) { launchSingleTop = true } }
    // A request opens its title's page, or the library's own once the title has arrived.
    val openRequest: (KidRequest) -> Unit = { request ->
        val library = request.libraryItemId?.takeIf { request.status == RequestStatus.IN_LIBRARY && it > 0 }
        when {
            library != null -> navController.navigate(DetailRoute(if (request.kind == RequestSearchKind.MUSIC) Kind.ALBUM else request.kind, library))
            request.hasTitlePage -> navController.navigate(TitleRoute(request.kind, request.tmdbId))
        }
    }
    val openGrid: (GridKind, String?) -> Unit = { kind, genre -> navController.navigate(GridRoute(kind.name, genre.orEmpty())) }
    // Shelf titles with a full list behind them link to it.
    val seeAll: (String) -> (() -> Unit)? = { shelfId -> SHELF_GRIDS[shelfId]?.let { kind -> { openGrid(kind, null) } } }
    val shuffle: (ShuffleSource) -> Unit = { source ->
        scope.launch {
            when (val queue = load { client.shuffle(source).tracks }) {
                is LoadState.Ready -> if (queue.value.isEmpty()) {
                    notice = resources.getString(TvR.string.music_nothing_to_shuffle)
                } else {
                    audio.playTracks(queue.value)
                    nowPlaying()
                }
                is LoadState.Failed -> notice = queue.error.userMessage(resources)
                LoadState.Loading -> Unit
            }
        }
    }
    // Down from the nav enters the current page (see [page]).
    val contentFocus = remember { PageFocus() }
    contentFocus.currentEntry = navController.currentBackStackEntryAsState()
    // Pages take focus only while the nav does not have it, and only the current page: a page
    // that is leaving (its fade-out still composed) must never pull focus to itself.
    contentFocus.navFocused = { navFocused }

    // Tabs: a tab left for another one resets to its root after TAB_RESET_MS, unless the user
    // comes back first (an accidental switch keeps everything).
    val resets = remember { HashMap<NavTab, Job>() }
    // The live player's Guide key: the TV tab opens on its guide.
    val guideRequests = remember { kotlinx.coroutines.flow.MutableStateFlow(false) }
    val selectTab: (NavTab) -> Unit = { tab ->
        val leaving = navController.currentTab()
        resets.remove(tab)?.cancel()
        if (tab == leaving) {
            // The current tab again: back to its root.
            navController.popBackStack(tab.route, inclusive = false)
        } else {
            navController.navigateToTab(tab)
            if (leaving != null) {
                resets.remove(leaving)?.cancel()
                resets[leaving] = scope.launch {
                    delay(TAB_RESET_MS)
                    resets.remove(leaving)
                    navController.clearBackStack(leaving.route)
                }
            }
        }
    }
    // The shell opens on Home, above the root (a restored back stack is left as it was).
    LaunchedEffect(navController) {
        if (navController.currentBackStackEntry?.destination?.hasRoute(ShellRootRoute::class) == true) {
            navController.navigate(HomeRoute)
        }
    }
    // Back on a tab's root: another tab goes to Home, Home leaves the app (the root stays hidden).
    val activity = LocalContext.current.findActivity()
    contentFocus.onTabRootBack = { tab -> if (tab == NavTab.Home) activity?.moveTaskToBack(true) else selectTab(NavTab.Home) }
    // Safety net: once a page has settled, focus is on it or on the nav, never nowhere (a TV
    // without focus ignores every key and looks frozen). Back pressed during the forward
    // transition returns to a page that never left composition, so its own arrival effects do not
    // run again, while the focused element of the page that was opening goes away with it. Checked
    // a few times: that element can take focus with it as it is detached after the transition.
    val focusManager = LocalFocusManager.current
    // Only while this shell is the screen shown. «Switch Profile» puts the picker over it, and the shell stays composed
    // through the root's cross-fade: a page losing focus to the picker's tile would otherwise take it straight back,
    // then leave with it, and the picker would be left with nothing focused.
    val onScreen = {
        (session.state.value as? AuthState.SignedIn)?.session?.let {
            it.serverId == state.session.serverId && it.userId == state.session.userId
        } == true
    }
    LaunchedEffect(backStack?.id) {
        delay(AntresolMotion.FAST_MS.toLong())
        repeat(SETTLE_CHECKS) {
            delay(SETTLE_STEP_MS)
            if (onScreen() && !navFocused && !panelOpen && !offerFocused) contentFocus.ensureFocus(focusManager)
        }
    }
    // And whenever the current page loses focus later on without the nav or a panel taking it
    // (the leftovers of the page that was opening are detached when its exit settles).
    LaunchedEffect(contentFocus) {
        snapshotFlow { contentFocus.focusLost }.collect {
            delay(SETTLE_STEP_MS)
            if (onScreen() && !navFocused && !panelOpen && !offerFocused) contentFocus.ensureFocus(focusManager)
        }
    }
    val onScrolledToTop: (Boolean) -> Unit = { contentAtTop = it }

    // The system's now-playing card was opened.
    val nowPlayingRequested by app.nowPlayingRequested.collectAsStateWithLifecycle()
    LaunchedEffect(nowPlayingRequested) {
        if (nowPlayingRequested) {
            app.nowPlayingRequested.value = false
            if (audio.content != null) nowPlaying()
        }
    }

    // "Open Antresol at power on" started the app: show what the setting says, once, and only while
    // the request is fresh (an old one belongs to a start the viewer has long since taken over).
    // Collected, not keyed: clearing the request must not cancel the work it started.
    val signedIn by rememberUpdatedState(state)
    LaunchedEffect(app) {
        app.autostartRequested.filterNotNull().collect { request ->
            app.autostartRequested.value = null
            if (!request.fresh(SystemClock.elapsedRealtime())) return@collect
            // The channel this profile was watching when the app last left the front, as the device remembers it.
            val record = ChannelAutostart.recordFor(
                app.lastChannel.get(), signedIn.session.serverId, signedIn.session.userId,
                historyId = signedIn.user?.deviceHistory?.id, historyKnown = signedIn.user != null,
            )
            // The server is often not reachable yet right after the TV started: tried for a while.
            val channels = suspend { ChannelAutostart.untilAnswered { client.channels() } }
            val start = when (request.target) {
                // The task was just brought forward as it was (or a cold start opened Home), unless the viewer
                // was watching a live channel: that channel plays again.
                AutostartTarget.Last ->
                    if (navController.currentBackStackEntry?.destination?.hasRoute(LiveRoute::class) == true) {
                        ChannelStart.Stay // the player is in front again and picks the stream up itself
                    } else {
                        ChannelAutostart.resumeLast(record) { channels()?.channels }
                    }
                AutostartTarget.Tv -> ChannelStart.OpenTv
                AutostartTarget.Channel -> ChannelAutostart.lastChannel(record) { channels()?.let { it.channels to it.lastChannel } }
            }
            when (start) {
                ChannelStart.Stay -> Unit
                ChannelStart.OpenTv -> selectTab(NavTab.Tv)
                is ChannelStart.Play -> {
                    // A player or reader that is open is left first, so two never run together.
                    repeat(MEDIA_SCREENS_DEEP) {
                        val current = navController.currentBackStackEntry?.destination
                        if (current != null && MEDIA_ROUTES.any { current.hasRoute(it) }) navController.popBackStack()
                    }
                    // The TV tab stays under the player: Back from the channel lands on the list.
                    selectTab(NavTab.Tv)
                    audio.pause()
                    navController.navigate(LiveRoute(start.channelId, ChannelFilter.All.key))
                }
            }
        }
    }

    // «Где остановился» knows the viewer was watching a channel while the live player is the page on screen. Leaving
    // it in the app (Back, another page) forgets it; the app going to the background with it (standby, the Home
    // key, a power cut) keeps it.
    // Only a move off the player counts: the first page of a cold start must not forget the channel it is to resume.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var wasOnLive by remember { mutableStateOf(false) }
    LaunchedEffect(backStack?.destination) {
        val onLive = backStack?.destination?.hasRoute(LiveRoute::class) == true
        val left = wasOnLive && !onLive
        wasOnLive = onLive
        if (left && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            withContext(Dispatchers.IO) { app.lastChannel.set(null) }
        }
    }

    // A tile of the TV home screen (Watch Next, the «Antresol» channel) or a deep link opened the app: play from where
    // the profile stopped, or open the title's page. Once, while fresh, and only for the profile that is signed in.
    // Collected, not keyed: clearing the request must not cancel the work it started.
    LaunchedEffect(app) {
        app.deepLinkRequested.filterNotNull().collect { request ->
            app.deepLinkRequested.value = null
            if (!request.fresh(SystemClock.elapsedRealtime()) || request.link.userId != state.session.userId) return@collect
            // A player, trailer, live channel or reader that is open is left first, so two never run together.
            repeat(MEDIA_SCREENS_DEEP) {
                val current = navController.currentBackStackEntry?.destination
                if (current != null && MEDIA_ROUTES.any { current.hasRoute(it) }) navController.popBackStack()
            }
            when (val link = request.link) {
                is HomeLink.Play -> play(link.itemId, ResumeMode.Resume)
                is HomeLink.Open -> navController.navigate(DetailRoute(link.kind, link.itemId))
            }
        }
    }

    // «Продолжить на TV»: the offer sent to this TV (MainActivity asks for it). Its banner never takes the focus by itself:
    // Up over the video player, or an Up with nowhere to go elsewhere (from the nav), reaches it; under other full-screen
    // media (a live channel, a trailer, a comic) it waits. Nothing plays without «Смотреть».
    val offers = app.offers
    val offer by offers.current.collectAsStateWithLifecycle()
    val offerAnswering by offers.answering.collectAsStateWithLifecycle()
    val destination = backStack?.destination
    val offerOverPlayer = destination?.hasRoute(PlayerRoute::class) == true
    val offerWaits = destination == null || destination.hasRoute(LiveRoute::class) || destination.hasRoute(TrailerRoute::class) ||
        destination.hasRoute(ComicReaderRoute::class) || destination.hasRoute(ShellRootRoute::class)
    DisposableEffect(offers) {
        offers.onFailure = { error -> notice = error.userMessage(resources) }
        onDispose { offers.onFailure = {} }
    }
    val closeMedia: () -> Unit = {
        repeat(MEDIA_SCREENS_DEEP) {
            val current = navController.currentBackStackEntry?.destination
            if (current != null && MEDIA_ROUTES.any { current.hasRoute(it) }) navController.popBackStack()
        }
    }
    val offerPlayer = remember(navController, client) {
        object : OfferPlayer {
            override suspend fun playItem(id: Long, startAtMs: Long, offer: Offer) {
                closeMedia()
                audio.pause()
                navController.navigate(PlayerRoute(id, ResumeMode.Chosen.name, startAtMs = startAtMs))
            }

            override suspend fun runOnline(addon: String, request: RunRequest, offer: Offer) {
                val sent = request.copy(maxHeight = wayMaxHeight())
                val result = try {
                    client.wayRun(addon, sent)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    notice = e.userMessage(resources)
                    return
                }
                val display = PlaybackDisplay(
                    title = offer.title, kind = sent.kind, poster = offer.poster, season = sent.season, episode = sent.episode,
                )
                val input = result.input
                val play = result.play
                val playback = when {
                    input != null -> WayPlayback.Input(input, display)
                    play != null -> WayPlayback.Direct(addon, sent, play, display)
                    else -> null
                }
                if (playback == null) {
                    notice = result.done ?: resources.getString(R.string.error_generic)
                    return
                }
                closeMedia()
                playWay(playback)
            }
        }
    }

    CompositionLocalProvider(LocalMediaUrls provides client.urls) {
        OfferOverlay(
            offer = offer,
            overPlayer = offerOverPlayer,
            waits = offerWaits,
            photoUrl = offer?.let { client.urls.image(it.from.photo) },
            topInset = if (navVisible) TopNavHeight else 0.dp,
            onWatch = { scope.launch { offers.watch(offerPlayer) } },
            onNotNow = { scope.launch { offers.notNow() } },
            busy = offerAnswering,
            onAbandon = { scope.launch { offers.abandonWatch() } },
            // The banner's buttons went away (answered, «Не сейчас», expired): the page takes the focus back (a player
            // takes it back by itself, see [LocalFocusHeldOverPlayer]).
            onFocusedChange = { focused ->
                offerFocused = focused
                if (!focused && !offerOverPlayer) contentFocus.ensureFocus(focusManager)
            },
            modifier = Modifier
                .fillMaxSize()
                .background(AntresolColors.Background)
                // The rest of a held OK after a long press opened a page never presses its buttons.
                .onPreviewKeyEvent(HeldKeyGuard::consume),
        ) {
            NavHost(
                navController = navController,
                startDestination = ShellRootRoute,
                modifier = Modifier.fillMaxSize(),
                // Short fades: the default 700 ms feels slow on a TV and keeps both pages composed. A detail page
                // opens with a small zoom in and closes with the same zoom out (the Apple TV app's open and close).
                enterTransition = { if (targetState.isDetailPage()) detailZoomIn() else fadeIn(tween(AntresolMotion.FAST_MS)) },
                exitTransition = { fadeOut(tween(AntresolMotion.FAST_MS)) },
                popEnterTransition = { fadeIn(tween(AntresolMotion.FAST_MS)) },
                popExitTransition = { if (initialState.isDetailPage()) detailZoomOut() else fadeOut(tween(AntresolMotion.FAST_MS)) },
            ) {
                composable<ShellRootRoute> { Box(Modifier.fillMaxSize()) }
                page<HomeRoute>(contentFocus) {
                    HomeScreen(
                        viewModel = viewModel(tabData, key = "tab/home") {
                            HomeViewModel(client, app.pendingWrites, waysSource = app.ways, maxHeight = wayMaxHeight, wayDefaults = app.wayDefaults)
                        },
                        onOpen = open,
                        onPlay = playCard,
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        seeAll = seeAll,
                        onPlayWay = playWay,
                        onNotice = { notice = it },
                        update = update,
                        onUpdate = app.updates::update,
                        onUpdateLater = app.updates::later,
                    )
                }
                // Movies and TV Shows have the addons' catalogues beside the library.
                val catalogOf: @Composable (String) -> GridCatalog = { kind ->
                    val viewModel = viewModel(tabData, key = "catalog/$kind") {
                        CatalogViewModel(kind, app.ways, client.catalogApi(), client.waysApi(), wayMaxHeight, app.catalogChoice)
                    }
                    LifecycleResumeEffect(viewModel) {
                        viewModel.load()
                        onPauseOrDispose {
                            viewModel.cancelOpen()
                            panelOpen = false
                        }
                    }
                    GridCatalog(
                        viewModel = viewModel,
                        onOpenTitle = { tmdbId -> navController.navigate(TitleRoute(kind, tmdbId)) },
                        onPlayWay = playWay,
                        onPanelOpenChanged = { panelOpen = it },
                    )
                }
                page<MoviesRoute>(contentFocus) {
                    LibraryGrid(
                        GridSource(GridKind.Movies), stringResource(R.string.nav_movies), open, onScrolledToTop, LocalPageCanTakeFocus.current,
                        store = tabData, catalog = catalogOf(Kind.MOVIE),
                    )
                }
                page<ShowsRoute>(contentFocus) {
                    LibraryGrid(
                        GridSource(GridKind.Shows), stringResource(R.string.nav_tv_shows), open, onScrolledToTop, LocalPageCanTakeFocus.current,
                        store = tabData, catalog = catalogOf(Kind.SERIES),
                    )
                }
                page<ChannelsRoute>(contentFocus) {
                    val channelsViewModel = viewModel(tabData, key = "tab/tv") { ChannelsViewModel(client.channelsApi()) }
                    LaunchedEffect(channelsViewModel) {
                        guideRequests.collect { requested ->
                            if (requested) {
                                guideRequests.value = false
                                channelsViewModel.showView(ChannelsView.Guide)
                            }
                        }
                    }
                    ChannelsScreen(
                        viewModel = channelsViewModel,
                        onWatch = { channel, filter ->
                            // Live TV takes over the screen and the speakers, like a video.
                            audio.pause()
                            navController.navigate(LiveRoute(channel.id, filter.key))
                        },
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        onPanelOpenChanged = { panelOpen = it },
                    )
                }
                page<MusicRoute>(contentFocus) {
                    ShelvesScreen(
                        title = stringResource(R.string.nav_music),
                        viewModel = viewModel(tabData, key = "tab/music") { ShelvesViewModel({ client.musicHome().shelves }, { client.genres().genres }, cachedBy = client) },
                        onOpen = open,
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        onGenre = { genre -> openGrid(GridKind.Albums, genre.name) },
                        seeAll = seeAll,
                        actions = { link ->
                            LinkButton(stringResource(R.string.music_all_albums), { openGrid(GridKind.Albums, null) }, Modifier.link("albums"))
                            LinkButton(stringResource(R.string.music_artists), { openGrid(GridKind.Artists, null) }, Modifier.link("artists"))
                            LinkButton(stringResource(R.string.music_songs), { navController.navigate(SongsRoute) }, Modifier.link("songs"))
                            LinkButton(stringResource(R.string.music_playlists), { openGrid(GridKind.Playlists, null) }, Modifier.link("playlists"))
                            PillButton(
                                stringResource(R.string.music_shuffle_all),
                                onClick = { shuffle(ShuffleSource.All) },
                                icon = TvIcons.Shuffle,
                                modifier = Modifier.link("shuffle"),
                            )
                        },
                    )
                }
                page<SearchRoute>(contentFocus) {
                    SearchScreen(
                        viewModel = viewModel { SearchViewModel(client, audio, app.ways, canAsk = state.user?.canRequest == true) },
                        onOpen = open,
                        onNowPlaying = nowPlaying,
                        onBrowse = { target ->
                            when (target) {
                                BrowseTarget.Movies -> selectTab(NavTab.Movies)
                                BrowseTarget.Shows -> selectTab(NavTab.Shows)
                                BrowseTarget.Music -> selectTab(NavTab.Music)
                            }
                        },
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        onPanelOpenChanged = { panelOpen = it },
                    )
                }
                page<SettingsRoute>(contentFocus) {
                    SettingsScreen(
                        state = state,
                        settings = app.settings,
                        onSwitchProfile = { scope.launch { session.switchProfile() } },
                        onSignOut = { scope.launch { session.signOut() } },
                        onScrolledToTop = onScrolledToTop,
                        onMenuOpenChanged = { panelOpen = it },
                        language = uiLanguage,
                        // The «ТВ» tab reads its list again when it is shown (the server orders it by the new choice).
                        channelPrefs = viewModel(key = "channel-prefs") { ChannelPrefsModel(client.channelPrefsApi()) },
                        onMyRequests = if (state.user?.canRequest == true) ({ navController.navigate(MyRequestsRoute) }) else null,
                        onRequests = if (state.user?.requests == true) ({ navController.navigate(RequestsRoute) }) else null,
                        pendingRequests = if (state.user?.requests == true) viewModel<PendingRequestsViewModel>(key = "pending-requests") { PendingRequestsViewModel(client.requestsApi()) }.pending else null,
                        // A kid's device history is an administrator's to change (the server refuses it too).
                        deviceHistory = if (state.user?.isKid == false) {
                            viewModel(key = "device-history") { DeviceHistoryModel(client.deviceHistoryApi(), session::deviceHistoryChanged) }
                        } else {
                            null
                        },
                        diagnostics = app.diagnostics::report,
                        cache = viewModel(key = "cache") { CacheModel.of(app.session.cache) { app.imageLoader } },
                    )
                }
                page<MyRequestsRoute>(contentFocus) {
                    MyRequestsScreen(
                        viewModel = viewModel { MyRequestsViewModel(client.requestsApi()) },
                        onOpen = openRequest,
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                    )
                }
                page<RequestsRoute>(contentFocus) {
                    RequestsScreen(
                        viewModel = viewModel { RequestsViewModel(client.requestsApi()) },
                        onOpen = openRequest,
                        onScrolledToTop = onScrolledToTop,
                        onPanelOpenChanged = { panelOpen = it },
                        canTakeFocus = LocalPageCanTakeFocus.current,
                    )
                }
                page<GridRoute>(contentFocus) { entry ->
                    val route = entry.toRoute<GridRoute>()
                    val source = GridSource(GridKind.valueOf(route.kind), route.genre.ifEmpty { null })
                    LibraryGrid(
                        source = source,
                        title = source.genre ?: stringResource(gridTitle(source.kind)),
                        open = open,
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        onShuffle = source.shuffle?.let { shuffleSource -> { shuffle(shuffleSource) } },
                    )
                }
                page<SongsRoute>(contentFocus) {
                    SongsScreen(
                        viewModel = viewModel { SongsViewModel(client, audio, app.appScope) },
                        audio = audio,
                        onNowPlaying = nowPlaying,
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                    )
                }
                page<NowPlayingRoute>(contentFocus) {
                    NowPlayingScreen(viewModel = viewModel { NowPlayingViewModel(client, audio) })
                }
                page<DetailRoute>(contentFocus) { entry ->
                    val route = entry.toRoute<DetailRoute>()
                    DetailScreen(
                        viewModel = viewModel { DetailViewModel(client, audio, route.kind, route.id, app.pendingWrites, waysSource = app.ways, maxHeight = wayMaxHeight, wayDefaults = app.wayDefaults, episodeViews = app.episodeViews, offerCaps = offerCaps) },
                        audio = audio,
                        onOpen = open,
                        onOpenSeries = { seriesId ->
                            // Opened from that series' page: back to it, rather than a second copy on top.
                            val before = navController.previousBackStackEntry?.takeIf { it.destination.hasRoute(DetailRoute::class) }?.toRoute<DetailRoute>()
                            if (before?.kind == Kind.SERIES && before.id == seriesId) navController.popBackStack() else navController.navigate(DetailRoute(Kind.SERIES, seriesId))
                        },
                        onPlay = playFromPage,
                        onPlayWay = playWay,
                        onNowPlaying = nowPlaying,
                        onRead = { volumeId, fromStart -> navController.navigate(ComicReaderRoute(volumeId, fromStart)) },
                        onTrailer = { trailer, name ->
                            // A trailer takes over the screen and the speakers, like a video.
                            audio.pause()
                            navController.navigate(TrailerRoute(trailer.play, trailer.key, name))
                        },
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        onPanelOpenChanged = { panelOpen = it },
                        onClose = { navController.popBackStack() },
                    )
                }
                page<TitleRoute>(contentFocus) { entry ->
                    val route = entry.toRoute<TitleRoute>()
                    DetailScreen(
                        viewModel = viewModel {
                            DetailViewModel(client, audio, route.kind, 0, app.pendingWrites, tmdbId = route.tmdbId, waysSource = app.ways, maxHeight = wayMaxHeight, wayDefaults = app.wayDefaults, episodeViews = app.episodeViews, offerCaps = offerCaps)
                        },
                        audio = audio,
                        onOpen = open,
                        onPlay = playFromPage,
                        onPlayWay = playWay,
                        onNowPlaying = nowPlaying,
                        onRead = { _, _ -> },
                        onTrailer = { _, _ -> },
                        onScrolledToTop = onScrolledToTop,
                        canTakeFocus = LocalPageCanTakeFocus.current,
                        onPanelOpenChanged = { panelOpen = it },
                        onClose = { navController.popBackStack() },
                        // The library has it after all: its own page replaces this one.
                        onOpenLibraryItem = { card ->
                            navController.navigate(DetailRoute(card)) { popUpTo<TitleRoute> { inclusive = true } }
                        },
                    )
                }
                composable<ComicReaderRoute> { entry ->
                    val route = entry.toRoute<ComicReaderRoute>()
                    ComicReaderScreen(
                        viewModel = viewModel { ComicReaderViewModel(client, app.appScope, app.pendingWrites, route.volumeId, route.fromStart) },
                        onOpenVolume = { next ->
                            navController.navigate(ComicReaderRoute(next)) {
                                popUpTo<ComicReaderRoute> { inclusive = true }
                            }
                        },
                        onExit = { navController.popBackStack() },
                    )
                }
                composable<LiveRoute> { entry ->
                    val route = entry.toRoute<LiveRoute>()
                    val owner = LastChannel(state.session.serverId, state.session.userId, state.user?.deviceHistory?.id, route.channelId)
                    LivePlayerScreen(
                        viewModel = viewModel {
                            // The channel tuned in (zapping included) is remembered on the device too, before the server.
                            val base = client.liveApi()
                            val api = object : LiveApi by base {
                                override suspend fun setLast(channelId: Long) {
                                    withContext(Dispatchers.IO) { app.lastChannel.set(owner.copy(channelId = channelId)) }
                                    base.setLast(channelId)
                                }
                            }
                            // «Качество» is the app's default quality setting, shared with films.
                            LivePlayerViewModel(
                                app, client, route.channelId, ChannelFilter.fromKey(route.filter), api = api, platform = LiveTvSession.PLATFORM_ANDROID_TV,
                                quality = app.settings.current.defaultQuality,
                                onQualityChosen = { value -> app.settings.update { it.copy(defaultQuality = value) } },
                            )
                        },
                        onGuide = {
                            navController.popBackStack()
                            guideRequests.value = true
                            selectTab(NavTab.Tv)
                        },
                    )
                }
                composable<TrailerRoute> { entry ->
                    val route = entry.toRoute<TrailerRoute>()
                    if (route.play.isNotBlank()) {
                        TrailerPlayerScreen(
                            viewModel = viewModel { TrailerPlayerViewModel(app, client, route.play, route.name) },
                            onExit = { navController.popBackStack() },
                        )
                    } else {
                        TrailerEmbedScreen(trailerKey = route.key, name = route.name, onExit = { navController.popBackStack() })
                    }
                }
                composable<PlayerRoute> { entry ->
                    val route = entry.toRoute<PlayerRoute>()
                    PlayerScreen(
                        viewModel = viewModel {
                            PlayerViewModel(
                                app, client, app.appScope, route.itemId, ResumeMode.valueOf(route.resume), app.settings.current, app.pendingWrites,
                                way = route.way.takeIf { it.isNotEmpty() }?.let { WayTicket.get(it) }, waysSource = app.ways,
                                startAtMs = route.startAtMs.takeIf { it >= 0 }, asksOwnMark = route.askOwn, savedState = createSavedStateHandle(),
                                isKid = state.user?.isKid == true,
                            )
                        },
                        onExit = { navController.popBackStack() },
                    )
                }
            }
            if (navVisible) {
                // A soft scrim keeps the pills readable over scrolled content.
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = if (contentAtTop) 0f else navAlpha }
                        .background(Brush.verticalGradient(0f to AntresolColors.Background.copy(alpha = 0.85f), 0.16f to Color.Transparent)),
                )
                TopNav(
                    selected = selectedTab,
                    contextTab = contextTab,
                    userName = state.session.userName,
                    avatar = state.session.avatar,
                    photoUrl = client.urls.image(state.session.photo),
                    nowPlaying = audio.currentTrack?.title ?: (audio.content as? AudioContent.Audiobook)?.book?.card?.title,
                    // Faded out, the bar stays (Up goes to it) but its bars rest: moving, they would ask for frames all the time.
                    nowPlayingActive = audio.isPlaying && navSeen,
                    onSelect = selectTab,
                    onNowPlaying = nowPlaying,
                    onSwitchProfile = { scope.launch { session.switchProfile() } },
                    onSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
                    onFocusChanged = { navFocused = it },
                    onEnterContent = contentFocus::enter,
                    modifier = Modifier.graphicsLayer { alpha = navAlpha },
                )
            }
            notice?.let { message ->
                LaunchedEffect(message) {
                    delay(NOTICE_MS)
                    notice = null
                }
                GlassNotice(message, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
            }
        }
    }
}

private const val NOTICE_MS = 3_500L

/** A tab left for this long is back at its root when the user returns. */
internal const val TAB_RESET_MS = 5_000L

/** After a page's transition, how often and how many times the shell checks that something has focus. */
private const val SETTLE_STEP_MS = 120L
private const val SETTLE_CHECKS = 8

/** Full-screen media that a deep link closes before it opens something else (at most this many are stacked). */
private const val MEDIA_SCREENS_DEEP = 3
private val MEDIA_ROUTES = listOf(PlayerRoute::class, LiveRoute::class, TrailerRoute::class, ComicReaderRoute::class)

/** Whether the current page may take focus now: it is the current entry and the nav does not have focus. */
private val LocalPageCanTakeFocus = staticCompositionLocalOf<() -> Boolean> { { false } }

/**
 * One focus requester per back stack entry. During a page transition both pages are composed; the
 * nav must enter only the current one, never the page that is leaving.
 */
private class PageFocus {
    private val requesters = HashMap<String, FocusRequester>()
    private val memories = HashMap<String, MutableSet<FocusMemory>>()
    private val holders = HashMap<String, FocusHolder>()

    /** Entries whose page holds focus now. */
    private val focused = HashSet<String>()

    /** The shell's current back stack entry; read as state, so pages see a change at once. */
    var currentEntry: State<NavBackStackEntry?> = mutableStateOf(null)

    val currentEntryId: String? get() = currentEntry.value?.id

    var navFocused: () -> Boolean = { false }

    var onTabRootBack: (NavTab) -> Unit = {}

    /**
     * Registers the page composed for [entryId]. The same entry can be composed anew while its old
     * composition is still being disposed (a transition reversed by Back), so each composition
     * registers its own objects and [release] only removes them if they are still the current ones.
     */
    fun attach(entryId: String, requester: FocusRequester, pageMemories: MutableSet<FocusMemory>, holder: FocusHolder) {
        requesters[entryId] = requester
        holders[entryId] = holder
        memories[entryId] = pageMemories
    }

    fun release(entryId: String, requester: FocusRequester) {
        if (requesters[entryId] !== requester) return
        requesters.remove(entryId)
        memories.remove(entryId)
        holders.remove(entryId)
        focused.remove(entryId)
    }

    /**
     * Down from the nav: focuses the element the current page remembers, else enters the page's
     * focus group (its first element). False when no page can take focus.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    fun enter(focusManager: FocusManager): Boolean {
        val id = currentEntryId ?: return false
        if (memories[id].orEmpty().any { it.focusRemembered() }) {
            // A remembered group (sort pills) enters its own element.
            focusManager.moveFocus(FocusDirection.Enter)
            return true
        }
        val requester = requesters[id] ?: return false
        return try {
            requester.requestFocus()
            focusManager.moveFocus(FocusDirection.Enter)
            true
        } catch (_: IllegalStateException) {
            // Not attached yet.
            false
        }
    }

    fun canTakeFocus(entryId: String): Boolean = entryId == currentEntryId && !navFocused()

    fun onFocusChanged(entryId: String, hasFocus: Boolean) {
        if (hasFocus) focused += entryId else focused -= entryId
        if (!hasFocus && entryId == currentEntryId) focusLost++
    }

    /** Counts the times the current page lost focus (to anything: the nav, a player, or nothing). */
    var focusLost by mutableIntStateOf(0)
        private set

    /**
     * Puts focus on the current page (its remembered element) when nothing on it has focus. A page
     * with nothing focusable yet takes focus itself when it loads.
     */
    fun ensureFocus(focusManager: FocusManager) {
        val id = currentEntryId ?: return
        if (id in focused && holders[id]?.focused != true) return
        enter(focusManager)
        hold(id)
    }

    /** Keeps focus on the page of [entryId] while nothing on it has it (see [FocusHolder]), unless the user is in the nav. */
    fun hold(entryId: String) {
        if (canTakeFocus(entryId) && entryId !in focused) holders[entryId]?.hold()
    }
}

/**
 * Holds a page's focus while the page has nothing to focus yet (it is loading). The card that opened the page goes away
 * with the page before it, and on a TV (never in touch mode) Android then hands focus to the first element of the window:
 * the navigation. The new page, which leaves the navigation alone while it has focus, never got it back, and Right went to
 * the next tab instead of along the page's buttons. Invisible, not said by a screen reader, and out of the D-pad's way:
 * only [hold] can focus it. It stands just under the navigation, so Up from it goes there and Down into the page.
 */
private class FocusHolder {
    private val requester = FocusRequester()
    private var open = false

    var focused = false
        private set

    fun hold() {
        open = true
        try {
            requester.requestFocus()
        } catch (_: IllegalStateException) {
            // Not attached yet.
        } finally {
            open = false
        }
    }

    val modifier: Modifier = Modifier
        .padding(top = TopNavHeight)
        .fillMaxWidth()
        .height(1.dp)
        .focusRequester(requester)
        .onFocusChanged { focused = it.isFocused }
        .focusProperties { canFocus = open }
        .focusTarget()
}

/**
 * A destination whose page can be entered from the nav with Down. The page spans the whole screen
 * behind the nav, so geometric focus search never finds it below the pills; the nav instead asks
 * [PageFocus.enter], which focuses the element the page's [FocusMemory] remembers.
 *
 * The page is a plain focus group, not a `focusRestorer()`: the restorer kept the last focused
 * child of the page and redirected later focus requests inside the page to it, even when that
 * child was gone, so a page coming back (Back from a detail) or opening a side panel ended up with
 * no element focused.
 */
@OptIn(ExperimentalComposeUiApi::class)
private inline fun <reified T : Any> NavGraphBuilder.page(
    contentFocus: PageFocus,
    noinline content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable<T> { entry ->
        val requester = remember { FocusRequester() }
        val pageMemories = remember { LinkedHashSet<FocusMemory>() }
        // Registered during composition, so the nav can enter the page from its first frame.
        val holder = remember { FocusHolder() }
        contentFocus.attach(entry.id, requester, pageMemories, holder)
        DisposableEffect(entry.id) { onDispose { contentFocus.release(entry.id, requester) } }
        val current = contentFocus.currentEntryId == entry.id
        LaunchedEffect(entry.id, current) {
            // A frame for the page's own first element, when it has one already.
            withFrameNanos { }
            if (current) contentFocus.hold(entry.id)
        }
        val gate = remember(entry.id) { { contentFocus.canTakeFocus(entry.id) } }
        // A tab's own page directly on the root: Back there is the shell's (see [PageFocus.onTabRootBack]).
        val tab = NavTab.entries.firstOrNull { entry.destination.hasRoute(it.route::class) }
        BackHandler(enabled = tab != null && contentFocus.currentEntryId == entry.id) { tab?.let(contentFocus.onTabRootBack) }
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(requester)
                // Above the group, so that it reports the group's own state: an element in the page holds focus
                // (hasFocus, not isFocused), or the group itself does. Below the group it reported its first
                // focusable child instead, and for an element straight in the page (the pills of Settings) that read
                // as «the group itself is focused»: the page had lost focus, and a moment after every move the shell
                // took focus back to the page's first element («Sign Out» could never be reached).
                .onFocusChanged {
                    // The page's group itself can end up focused with no element in it focused,
                    // which looks the same as no focus at all to the user.
                    contentFocus.onFocusChanged(entry.id, it.hasFocus && !it.isFocused)
                }
                .focusGroup(),
        ) {
            Box(holder.modifier)
            CompositionLocalProvider(
                LocalPageCanTakeFocus provides gate,
                LocalFocusMemories provides pageMemories,
            ) {
                content(entry)
            }
        }
    }
}

@Composable
private fun LibraryGrid(
    source: GridSource,
    title: String,
    open: (Card) -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    onShuffle: (() -> Unit)? = null,
    /** A tab root's grid keeps its cards in the shell's store (see `tabData`); a pushed grid in its own entry. */
    store: ViewModelStoreOwner? = null,
    catalog: GridCatalog? = null,
) {
    val client = (LocalContext.current.applicationContext as AntresolTvApp).session.requireClient()
    val resources = LocalContext.current.resources
    val owner = store ?: checkNotNull(LocalViewModelStoreOwner.current)
    val viewModel = viewModel(owner, key = if (store != null) "tab/$source" else source.toString()) {
        CardGridViewModel(client, source) { count -> resources.getQuantityString(R.plurals.song_count, count, count) }
    }
    // Shown again (a tab come back to, Back from a page): what is older than a little while is read again in place.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshIfStale()
        onPauseOrDispose { }
    }
    CardGridScreen(
        title = title,
        viewModel = viewModel,
        onOpen = open,
        onScrolledToTop = onScrolledToTop,
        canTakeFocus = canTakeFocus,
        onShuffle = onShuffle,
        catalog = catalog,
    )
}

private fun gridTitle(kind: GridKind): Int = when (kind) {
    GridKind.Movies -> R.string.nav_movies
    GridKind.Shows -> R.string.nav_tv_shows
    GridKind.Albums -> R.string.music_all_albums
    GridKind.Artists -> R.string.music_artists
    GridKind.Playlists -> R.string.music_playlists
}

/** Server shelf ids (Home, Music) and the grid that lists all of it. */
private val SHELF_GRIDS = mapOf(
    "recent-movies" to GridKind.Movies,
    "recent-series" to GridKind.Shows,
    "recent-albums" to GridKind.Albums,
    "artists" to GridKind.Artists,
    "playlists" to GridKind.Playlists,
)

/** A title's or an album's page: the pages that zoom open and shut. */
private fun NavBackStackEntry.isDetailPage(): Boolean = destination.hasRoute(DetailRoute::class) || destination.hasRoute(TitleRoute::class)

/** A detail page grows from a little smaller while it fades in. */
private fun detailZoomIn(): EnterTransition =
    fadeIn(tween(AntresolMotion.MEDIUM_MS, easing = AntresolMotion.easeOut)) +
        scaleIn(tween(AntresolMotion.MEDIUM_MS, easing = AntresolMotion.easeOut), initialScale = DETAIL_ZOOM)

/** ...and shrinks back the same way when it closes. */
private fun detailZoomOut(): ExitTransition =
    fadeOut(tween(AntresolMotion.MEDIUM_MS, easing = AntresolMotion.easeOut)) +
        scaleOut(tween(AntresolMotion.MEDIUM_MS, easing = AntresolMotion.easeOut), targetScale = DETAIL_ZOOM)

/** How much smaller than full size a detail page is when it starts to open or ends closing. */
private const val DETAIL_ZOOM = 0.9f

/** Switches tabs the TV way: one entry per tab on the root, each keeping its own scroll and focus state. */
private fun NavHostController.navigateToTab(tab: NavTab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** The tab whose stack is showing: the nearest tab page below the top of the back stack. */
@SuppressLint("RestrictedApi") // Navigation has no public way to read the whole stack.
private fun NavHostController.currentTab(): NavTab? =
    currentBackStack.value.asReversed().firstNotNullOfOrNull { entry ->
        NavTab.entries.firstOrNull { tab -> entry.destination.hasRoute(tab.route::class) }
    }
