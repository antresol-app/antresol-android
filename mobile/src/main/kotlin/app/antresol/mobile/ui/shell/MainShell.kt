package app.antresol.mobile.ui.shell

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.antresol.core.model.Card
import app.antresol.core.model.KidRequest
import app.antresol.core.model.RequestSearchKind
import app.antresol.core.model.RequestStatus
import app.antresol.core.requests.requestsApi
import app.antresol.ui.requests.MyRequestsViewModel
import app.antresol.ui.requests.PendingRequestsViewModel
import app.antresol.ui.requests.RequestsViewModel
import app.antresol.core.model.Channel
import app.antresol.core.model.Kind
import app.antresol.core.model.TitleRef
import app.antresol.core.ways.WayTicket
import app.antresol.core.ways.WayPlayback
import app.antresol.core.playback.Resume
import app.antresol.core.session.AuthState
import app.antresol.core.session.SessionManager
import app.antresol.mobile.AntresolMobileApp
import app.antresol.mobile.MainActivity
import app.antresol.mobile.R as MobileR
import app.antresol.mobile.player.LivePlayerActivity
import app.antresol.mobile.player.VideoPlayerActivity
import app.antresol.mobile.reader.BookReaderScreen
import app.antresol.mobile.reader.BookReaderViewModel
import app.antresol.mobile.reader.ComicReaderScreen
import app.antresol.mobile.reader.ComicReaderViewModel
import app.antresol.mobile.reader.PdfReaderScreen
import app.antresol.mobile.reader.PdfReaderViewModel
import app.antresol.mobile.reader.ReaderSettings
import app.antresol.mobile.settings.AppSettings
import app.antresol.ui.LoadViewModel
import app.antresol.ui.cache.CacheModel
import coil.imageLoader
import app.antresol.mobile.player.TogetherBanner
import app.antresol.mobile.ui.LocalBottomBarPadding
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.mobile.ui.browse.BooksScreen
import app.antresol.mobile.ui.browse.CardGridScreen
import app.antresol.mobile.ui.browse.CardGridViewModel
import app.antresol.mobile.ui.browse.GridSource
import app.antresol.mobile.ui.browse.MusicHome
import app.antresol.mobile.ui.browse.MusicScreen
import app.antresol.mobile.ui.browse.OpenGrid
import app.antresol.mobile.ui.browse.ShelfPage
import app.antresol.mobile.ui.channels.ChannelsScreen
import app.antresol.mobile.ui.channels.OnAirShelf
import app.antresol.mobile.ui.components.HeaderProfile
import app.antresol.mobile.ui.components.POSTER_ZOOM_MS
import app.antresol.mobile.ui.components.PosterZoomHost
import app.antresol.mobile.ui.components.ProvidePosterTransition
import app.antresol.mobile.ui.components.LocalHeaderProfile
import app.antresol.mobile.ui.detail.BookAction
import app.antresol.mobile.ui.detail.ItemDetailViewModel
import app.antresol.mobile.ui.detail.MediaDetailScreen
import app.antresol.mobile.ui.detail.MediaDetailViewModel
import app.antresol.mobile.ui.detail.NoticeSnackbars
import app.antresol.mobile.ui.detail.VideoDetailScreen
import app.antresol.mobile.ui.home.HomeScreen
import app.antresol.mobile.ui.home.HomeViewModel
import app.antresol.mobile.ui.music.ShuffleAllViewModel
import app.antresol.mobile.ui.music.SongsScreen
import app.antresol.mobile.ui.music.SongsViewModel
import app.antresol.mobile.ui.nowplaying.MiniPlayer
import app.antresol.mobile.ui.components.PageSideInsets
import app.antresol.mobile.ui.nowplaying.MiniPlayerSpace
import app.antresol.mobile.ui.nowplaying.NowPlayingScreen
import app.antresol.mobile.ui.requests.MyRequestsScreen
import app.antresol.mobile.ui.requests.RequestsScreen
import app.antresol.mobile.ui.search.SearchScreen
import app.antresol.mobile.ui.search.SearchViewModel
import app.antresol.mobile.ui.pairing.PairTvScreen
import app.antresol.mobile.ui.pairing.PairTvViewModel
import app.antresol.mobile.ui.pairing.pairApprover
import app.antresol.mobile.ui.settings.LicensesScreen
import app.antresol.mobile.ui.settings.SettingsScreen
import app.antresol.mobile.ui.settings.SettingsViewModel
import app.antresol.ui.R
import app.antresol.core.channels.ChannelFilter
import app.antresol.ui.channels.ChannelPrefsModel
import app.antresol.ui.channels.ChannelsViewModel
import app.antresol.ui.channels.channelPrefsApi
import app.antresol.ui.channels.channelsApi
import app.antresol.ui.language.UiLanguageModel
import app.antresol.ui.language.uiLanguageApi
import app.antresol.ui.playback.DeviceCaps
import app.antresol.core.model.OfferCaps
import app.antresol.ui.playback.ResumeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.antresol.ui.theme.AntresolColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import app.antresol.ui.update.UpdateBanner
import app.antresol.mobile.ui.home.UpdateBannerCard
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The signed-in app: a NavHost of tab roots and pushed pages under the floating tab bar. Each tab
 * keeps its own back stack (save/restore state); tapping the current tab pops back to its root.
 * The tab header's avatar opens the account sheet.
 */
@Composable
fun MainShell(session: SessionManager, state: AuthState.SignedIn) {
    // The shell's own ViewModel store: its back stack ViewModels (a reader's final save, an open
    // PDF) are cleared when the profile changes or the session ends. It lives in an Activity-retained
    // holder, so a configuration change that recreates the Activity keeps page state.
    val stores: ShellStores = viewModel()
    val key = state.session.serverId to state.session.userId
    val owner = remember(key) {
        object : ViewModelStoreOwner {
            override val viewModelStore = stores.storeFor(key)
        }
    }
    val activity = LocalContext.current.findActivity()
    DisposableEffect(owner) {
        onDispose { if (activity?.isChangingConfigurations != true) stores.release(key) }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        ShellContent(session, state)
    }
}

/** Per-profile ViewModel stores of the shell, retained across Activity recreation. */
class ShellStores : ViewModel() {
    private val stores = HashMap<Pair<String, Long>, ViewModelStore>()

    fun storeFor(key: Pair<String, Long>): ViewModelStore = stores.getOrPut(key) { ViewModelStore() }

    fun release(key: Pair<String, Long>) {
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
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showAccount by rememberSaveable { mutableStateOf(false) }
    // Signing out asks first (a mis-tap must not revoke the token); changing the server does not: saved sign-ins stay.
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var currentTab by rememberSaveable { mutableStateOf(NavTab.Home) }
    // What Home says about a start that failed shows over the title's page that opens with it (Home is gone by then).
    val shellSnackbar = remember { SnackbarHostState() }
    val shellNotices = remember(scope, shellSnackbar) { NoticeSnackbars(scope, shellSnackbar) }

    val backStack by navController.currentBackStackEntryAsState()
    LaunchedEffect(backStack) {
        val destination = backStack?.destination ?: return@LaunchedEffect
        NavTab.entries.firstOrNull { destination.hasRoute(it.route::class) }?.let { currentTab = it }
    }

    val app = context.applicationContext as AntresolMobileApp
    val playback = app.playback
    val update by app.updates.state.collectAsStateWithLifecycle()
    // Session changes run in the app scope: a rotation must not cancel a sign-out halfway.
    val switchProfile: () -> Unit = { app.appScope.launch { session.switchProfile() } }
    val signOut: () -> Unit = { app.appScope.launch { session.signOut() } }
    val changeServer: () -> Unit = { app.appScope.launch { session.changeServer() } }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(playback.nowPlayingRequested) {
        if (playback.nowPlayingRequested) {
            playback.nowPlayingRequested = false
            if (playback.current != null) showNowPlaying = true
        }
    }
    NotificationPermission(app.settings, asked = playback.current != null)
    // The interface follows the profile's language: a different one restarts the screens in it.
    val hostActivity = context.findActivity() as? ComponentActivity
    val uiLanguage: UiLanguageModel = viewModel(key = "ui-language") {
        UiLanguageModel(client.uiLanguageApi(), app.settings) { hostActivity?.let(MainActivity::restart) }
    }
    LaunchedEffect(uiLanguage) { uiLanguage.refresh() }
    // An administrator's badge: how many requests wait (read again when the account sheet opens).
    val pending = if (state.user?.requests == true) viewModel<PendingRequestsViewModel>(key = "pending-requests") { PendingRequestsViewModel(client.requestsApi()) }.pending else null
    LaunchedEffect(showAccount) { if (showAccount) pending?.refresh() }
    // One channel list for Home's «On Air Now» and the «ТВ» tab (in the shell's store, not a page's): one refresh, not two.
    val channels: ChannelsViewModel = viewModel(key = "channels") { ChannelsViewModel(client.channelsApi()) }

    // A title off the library (an addon's search result) opens the page made from its TMDB id; anything else its card.
    val open: (Card) -> Unit = { card ->
        if (card.opensTitlePage) navController.navigate(TitleRoute(card.kind, card.tmdbId ?: 0)) else navController.navigate(DetailRoute(card))
    }
    // A request opens its title's page, or the library's own once the title has arrived.
    val openRequest: (KidRequest) -> Unit = { request ->
        val library = request.libraryItemId?.takeIf { request.status == RequestStatus.IN_LIBRARY && it > 0 }
        when {
            library != null -> navController.navigate(DetailRoute(if (request.kind == RequestSearchKind.MUSIC) Kind.ALBUM else request.kind, library))
            request.hasTitlePage -> navController.navigate(TitleRoute(request.kind, request.tmdbId))
        }
    }
    val playVideo: (Long, ResumeMode) -> Unit = { id, mode -> VideoPlayerActivity.start(context, id, mode) }
    // From a page that shows a Family member's own mark: the player does not offer it again.
    val playVideoMarkShown: (Long, ResumeMode) -> Unit = { id, mode -> VideoPlayerActivity.start(context, id, mode, asksOwnMark = false) }
    // What the server is told this device plays when a title's offers are asked.
    val offerCaps: suspend () -> OfferCaps = {
        withContext(Dispatchers.Default) { runCatching { DeviceCaps.offerCaps(context.applicationContext, client.dataSaverOn) }.getOrDefault(OfferCaps()) }
    }
    // A way may pick a quality by what the phone shows: only its decoder limits it (as the player does).
    val wayMaxHeight: suspend () -> Int? = {
        withContext(Dispatchers.Default) { runCatching { DeviceCaps.current(context.applicationContext).maxHeight }.getOrNull() }
    }
    val playWay: (WayPlayback) -> Unit = { playback -> VideoPlayerActivity.startWay(context, WayTicket.put(playback)) }
    val watchChannel: (Channel, ChannelFilter) -> Unit = { channel, filter -> LivePlayerActivity.start(context, channel.id, filter) }
    val read: (BookAction) -> Unit = { action ->
        when (action) {
            is BookAction.ReadComic -> navController.navigate(ComicReaderRoute(action.volumeId, action.fromStart))
            is BookAction.ReadPdf -> navController.navigate(PdfReaderRoute(action.bookId, action.fromStart))
            is BookAction.ReadBook -> navController.navigate(BookReaderRoute(action.bookId, action.fromStart))
            else -> Unit
        }
    }
    // Continue Watching: a tap carries on (video, audiobook, reader); a long press opens the page.
    val continueCard: (Card) -> Unit = { card ->
        when (card.kind) {
            in Kind.VIDEO -> playVideo(card.id, ResumeMode.Resume)
            Kind.AUDIOBOOK, Kind.BOOK, Kind.COMIC, Kind.COMIC_VOLUME -> scope.launch {
                val book = try {
                    client.book(card.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                when (val action = book?.let { BookAction.of(it) }) {
                    is BookAction.Listen -> {
                        playback.resumeAudiobook(book, Resume.audiobookStartMs(book.progress, book.durationMs))
                        showNowPlaying = true
                    }
                    is BookAction.ReadComic, is BookAction.ReadPdf, is BookAction.ReadBook -> read(action)
                    is BookAction.Unsupported, null -> open(card)
                }
            }
            else -> open(card)
        }
    }
    val openGrid: OpenGrid = { source, title -> navController.navigate(GridRoute(source.encode(), title)) }
    val selectTab: (NavTab) -> Unit = { tab -> navController.selectTab(tab, reselect = tab == currentTab) }
    val back: () -> Unit = { navController.popBackStack() }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val fullScreen = backStack?.destination?.let { it.hasRoute(ComicReaderRoute::class) || it.hasRoute(PdfReaderRoute::class) || it.hasRoute(BookReaderRoute::class) } == true
    val miniPlayerSpace = if (playback.current != null) MiniPlayerSpace else 0.dp
    val user = state.user
    CompositionLocalProvider(
        LocalMediaUrls provides client.urls,
        LocalBottomBarPadding provides PaddingValues(bottom = navBottom + BottomBarSpace + miniPlayerSpace),
        LocalHeaderProfile provides HeaderProfile(
            name = user?.name ?: state.session.userName,
            avatar = user?.avatar ?: state.session.avatar,
            photoUrl = client.urls.image(user?.photo ?: state.session.photo),
            onClick = { showAccount = true },
        ),
    ) {
        Box(Modifier.fillMaxSize().background(AntresolColors.Background)) {
            // The poster of a tile zooms into its page and back (Apple TV's open and close): the pages share it.
            PosterZoomHost(Modifier.fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = { fadeIn(tween(pageFadeMs())) },
                    exitTransition = { fadeOut(tween(pageFadeMs())) },
                    popEnterTransition = { fadeIn(tween(pageFadeMs())) },
                    popExitTransition = { fadeOut(tween(pageFadeMs())) },
                ) {
                    composable<HomeRoute> {
                        ProvidePosterTransition {
                            HomeScreen(
                                isKid = state.user?.isKid == true,
                                viewModel = viewModel { HomeViewModel(client, app.pendingWrites, waysSource = app.ways, maxHeight = wayMaxHeight, wayDefaults = app.wayDefaults) },
                                onOpen = open,
                                onContinue = continueCard,
                                // Videos play (resuming); a hero album or book opens its page.
                                onPlay = { card -> if (card.kind in Kind.VIDEO) playVideo(card.id, ResumeMode.Resume) else open(card) },
                                onSeeAll = { shelf -> openGrid(GridSource.forShelf(ShelfPage.Home, shelf.id), shelf.title) },
                                // The addons' ways are asked for again with the next page that needs them.
                                onPullRefresh = app.ways::invalidate,
                                onPlayWay = playWay,
                                onNotice = shellNotices::show,
                                updateBanner = if (update == UpdateBanner.Hidden) null else {
                                    { UpdateBannerCard(update, onUpdate = app.updates::update, onLater = app.updates::later, onRestart = app.updates::restart) }
                                },
                                onAir = {
                                    OnAirShelf(
                                        viewModel = channels,
                                        onWatch = { channel -> watchChannel(channel, ChannelFilter.All) },
                                        onSeeAll = { selectTab(NavTab.Tv) },
                                    )
                                },
                            )
                        }
                    }
                    padded<ChannelsRoute> {
                        ChannelsScreen(
                            isKid = state.user?.isKid == true,
                            viewModel = channels,
                            onWatch = watchChannel,
                        )
                    }
                    padded<MoviesRoute> {
                        CardGridScreen(
                            title = context.getString(R.string.nav_movies),
                            viewModel = viewModel { CardGridViewModel(client, GridSource.Items(Kind.MOVIE)) },
                            onOpen = open,
                        )
                    }
                    padded<ShowsRoute> {
                        CardGridScreen(
                            title = context.getString(R.string.nav_tv_shows),
                            viewModel = viewModel { CardGridViewModel(client, GridSource.Items(Kind.SERIES)) },
                            onOpen = open,
                        )
                    }
                    padded<MusicRoute> {
                        MusicScreen(
                            viewModel = viewModel {
                                LoadViewModel(cachedBy = client) {
                                    // Two independent requests: asked for together.
                                    coroutineScope {
                                        val shelves = async { client.musicHome().shelves }
                                        val genres = async { client.genres().genres }
                                        MusicHome(shelves.await(), genres.await())
                                    }
                                }
                            },
                            onOpen = open,
                            onGrid = openGrid,
                            onSongs = { title -> navController.navigate(SongsRoute(title)) },
                            shuffleAll = viewModel { ShuffleAllViewModel(client) },
                            onPlayTracks = { tracks -> playback.playTracks(tracks) },
                        )
                    }
                    padded<BooksRoute> {
                        BooksScreen(
                            viewModel = viewModel { LoadViewModel(cachedBy = client) { client.booksHome().shelves } },
                            onOpen = open,
                            onGrid = openGrid,
                        )
                    }
                    padded<SearchRoute> {
                        SearchScreen(
                            viewModel = viewModel { SearchViewModel(client, app.ways, canAsk = user?.canRequest == true) },
                            playback = playback,
                            onOpen = open,
                            onTab = selectTab,
                            onGrid = openGrid,
                            onNowPlaying = { showNowPlaying = true },
                        )
                    }
                    padded<GridRoute> { entry ->
                        val route = entry.toRoute<GridRoute>()
                        CardGridScreen(
                            title = route.title,
                            viewModel = viewModel { CardGridViewModel(client, GridSource.decode(route.source)) },
                            onOpen = open,
                            onBack = back,
                        )
                    }
                    composable<DetailRoute> { entry ->
                        ProvidePosterTransition {
                            val route = entry.toRoute<DetailRoute>()
                            if (route.kind in Kind.VIDEO) {
                                VideoDetailScreen(
                                    viewModel = viewModel { ItemDetailViewModel(client, route.id, app.pendingWrites, waysSource = app.ways, maxHeight = wayMaxHeight, episodeViews = app.episodeViews, wayDefaults = app.wayDefaults, offerCaps = offerCaps) },
                                    onOpen = open,
                                    onBack = back,
                                    onPlay = playVideo,
                                    onPlayWay = playWay,
                                    onPlayMarkShown = playVideoMarkShown,
                                    peopleLinks = user?.isKid == false,
                                )
                            } else {
                                MediaDetailScreen(
                                    viewModel = viewModel { MediaDetailViewModel(client, route.kind, route.id, app.pendingWrites) },
                                    playback = playback,
                                    onOpen = open,
                                    onBack = back,
                                    onRead = read,
                                )
                            }
                        }
                    }
                    composable<TitleRoute> { entry ->
                        ProvidePosterTransition {
                            val route = entry.toRoute<TitleRoute>()
                            VideoDetailScreen(
                                viewModel = viewModel {
                                    ItemDetailViewModel(client, 0, app.pendingWrites, title = TitleRef(route.kind, route.tmdbId), waysSource = app.ways, maxHeight = wayMaxHeight, episodeViews = app.episodeViews, wayDefaults = app.wayDefaults, offerCaps = offerCaps)
                                },
                                onOpen = open,
                                onBack = back,
                                onPlay = playVideo,
                                onPlayWay = playWay,
                                onPlayMarkShown = playVideoMarkShown,
                                peopleLinks = user?.isKid == false,
                                // The library has it after all: its own page replaces this one.
                                onOpenLibraryItem = { card ->
                                    navController.navigate(DetailRoute(card)) { popUpTo<TitleRoute> { inclusive = true } }
                                },
                            )
                        }
                    }
                    padded<SongsRoute> { entry ->
                        SongsScreen(
                            viewModel = viewModel { SongsViewModel(client, starred = false) },
                            title = entry.toRoute<SongsRoute>().title,
                            playback = playback,
                            onBack = back,
                        )
                    }
                    padded<ComicReaderRoute> { entry ->
                        val route = entry.toRoute<ComicReaderRoute>()
                        ComicReaderScreen(
                            viewModel = viewModel {
                                ComicReaderViewModel(
                                    client.pinned(), app.appScope, app.pendingWrites, route.volumeId, route.fromStart,
                                    saved = createSavedStateHandle(), places = app.readerPlaces(state.session),
                                )
                            },
                            onBack = back,
                            onOpenVolume = { next ->
                                navController.navigate(ComicReaderRoute(next)) {
                                    popUpTo<ComicReaderRoute> { inclusive = true }
                                }
                            },
                        )
                    }
                    padded<PdfReaderRoute> { entry ->
                        val route = entry.toRoute<PdfReaderRoute>()
                        PdfReaderScreen(
                            viewModel = viewModel {
                                PdfReaderViewModel(
                                    client.pinned(), app.appScope, app.pendingWrites, context.cacheDir, route.bookId, route.fromStart,
                                    saved = createSavedStateHandle(), places = app.readerPlaces(state.session),
                                )
                            },
                            onBack = back,
                        )
                    }
                    // Not [padded]: the page's colour reaches the screen's edges, and the reader keeps clear of them itself.
                    composable<BookReaderRoute> { entry ->
                        val route = entry.toRoute<BookReaderRoute>()
                        BookReaderScreen(
                            viewModel = viewModel {
                                BookReaderViewModel(
                                    client.pinned(), app.appScope, app.pendingWrites, context.cacheDir, route.bookId, route.fromStart,
                                    saved = createSavedStateHandle(), settings = ReaderSettings(context), places = app.readerPlaces(state.session),
                                )
                            },
                            onBack = back,
                            // A kid's book keeps to itself.
                            externalLinks = user?.isKid == false,
                        )
                    }
                    padded<SettingsRoute> {
                        val activity = LocalContext.current as? ComponentActivity
                        SettingsScreen(
                            viewModel = viewModel { SettingsViewModel(client) },
                            settings = app.settings,
                            session = state.session,
                            user = user,
                            onBack = back,
                            onSwitchProfile = switchProfile,
                            onSignOut = { confirmSignOut = true },
                            onChangeServer = changeServer,
                            onPairTv = { navController.navigate(PairTvRoute) },
                            onLicenses = { navController.navigate(LicensesRoute) },
                            language = uiLanguage,
                            // A new order: the shell's channel list (Home's shelf, the «ТВ» tab) is read again.
                            channelPrefs = viewModel { ChannelPrefsModel(client.channelPrefsApi(), onChanged = channels::reload) },
                            cache = viewModel { CacheModel.of(app.session.cache) { app.imageLoader } },
                        )
                    }
                    padded<MyRequestsRoute> {
                        MyRequestsScreen(
                            viewModel = viewModel { MyRequestsViewModel(client.requestsApi()) },
                            onOpen = openRequest,
                            onBack = back,
                        )
                    }
                    padded<RequestsRoute> {
                        RequestsScreen(
                            viewModel = viewModel { RequestsViewModel(client.requestsApi()) },
                            onOpen = openRequest,
                            onBack = back,
                        )
                    }
                    padded<LicensesRoute> {
                        LicensesScreen(onBack = back)
                    }
                    padded<PairTvRoute> {
                        PairTvScreen(
                            viewModel = viewModel {
                                PairTvViewModel(
                                    api = client.pairApprover(),
                                    ownServerId = state.session.serverId,
                                    ownUserId = state.session.userId,
                                    isAdmin = user?.isAdmin == true,
                                    ownServerUrl = state.session.serverUrl,
                                )
                            },
                            ownName = user?.name ?: state.session.userName,
                            ownAvatar = user?.avatar ?: state.session.avatar,
                            ownPhoto = user?.photo ?: state.session.photo,
                            onBack = back,
                        )
                    }
                }
            }
            if (!fullScreen) {
                // Edge to edge (enforced from API 35): scrolled titles must not collide with the status bar icons.
                val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusTop + 16.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to AntresolColors.Background.copy(alpha = 0.8f),
                                0.6f to AntresolColors.Background.copy(alpha = 0.55f),
                                1f to Color.Transparent,
                            ),
                        ),
                )
                // Content fades out under the floating bars, as the glass has no backdrop blur on Android.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to AntresolColors.Background.copy(alpha = 0.85f))),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MiniPlayer(playback, onOpen = { showNowPlaying = true }, modifier = Modifier.padding(bottom = 8.dp))
                    BottomBar(selected = currentTab, onSelect = selectTab)
                }
            }
            SnackbarHost(shellSnackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = navBottom + BottomBarSpace + miniPlayerSpace))
            // «Мама зовёт смотреть «Дюна»»: over any page.
            TogetherBanner(Modifier.align(Alignment.TopCenter))
            AnimatedVisibility(
                visible = showNowPlaying && playback.current != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NowPlayingScreen(playback, client, onClose = { showNowPlaying = false })
            }
        }
        if (showAccount) {
            AccountSheet(
                session = state.session,
                user = user,
                onDismiss = { showAccount = false },
                onSwitchProfile = {
                    showAccount = false
                    switchProfile()
                },
                onSignOut = {
                    showAccount = false
                    confirmSignOut = true
                },
                onChangeServer = {
                    showAccount = false
                    changeServer()
                },
                onSettings = {
                    showAccount = false
                    navController.navigate(SettingsRoute)
                },
                onMyRequests = if (user?.canRequest == true) {
                    {
                        showAccount = false
                        navController.navigate(MyRequestsRoute)
                    }
                } else {
                    null
                },
                onRequests = if (user?.requests == true) {
                    {
                        showAccount = false
                        navController.navigate(RequestsRoute)
                    }
                } else {
                    null
                },
                pendingRequests = pending?.count ?: 0,
            )
        }
        if (confirmSignOut) {
            SignOutDialog(
                onConfirm = {
                    confirmSignOut = false
                    signOut()
                },
                onDismiss = { confirmSignOut = false },
            )
        }
    }
}

/**
 * The fade of a page change: short, but as long as the poster's zoom when a detail page is one of the two
 * (the zoom and the fade then end together).
 */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.pageFadeMs(): Int {
    val zoom = listOf(initialState, targetState).any { it.destination.hasRoute(DetailRoute::class) || it.destination.hasRoute(TitleRoute::class) }
    return if (zoom) POSTER_ZOOM_MS else 200
}

/**
 * A page that keeps clear of a camera cutout or a side navigation bar in landscape (nothing in
 * portrait). Home and the detail pages are plain `composable`s: their backdrops go edge to edge and
 * they pad their content themselves ([PageSideInsets]).
 */
private inline fun <reified T : Any> NavGraphBuilder.padded(noinline content: @Composable (NavBackStackEntry) -> Unit) {
    composable<T> { entry ->
        ProvidePosterTransition {
            Box(Modifier.fillMaxSize().windowInsetsPadding(PageSideInsets)) { content(entry) }
        }
    }
}

@Composable
internal fun SignOutDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AntresolColors.BackgroundElevated,
        title = { Text(stringResource(MobileR.string.confirm_sign_out_title)) },
        text = { Text(stringResource(MobileR.string.confirm_sign_out_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.profile_sign_out), color = AntresolColors.Red) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Asks once (Android 13+) for the notification permission the media controls need, when something first plays. */
@Composable
private fun NotificationPermission(settings: AppSettings, asked: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(asked) {
        if (!asked || settings.notificationsAsked) return@LaunchedEffect
        settings.markNotificationsAsked()
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** Switches to [tab] keeping each tab's stack; re-selecting the current tab returns to its root. */
private fun NavHostController.selectTab(tab: NavTab, reselect: Boolean) {
    if (reselect) {
        popBackStack(tab.route, inclusive = false)
        return
    }
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
