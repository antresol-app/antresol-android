package app.antresol.tv.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.Text
import app.antresol.core.family.Family
import app.antresol.core.family.FamilyKind
import app.antresol.core.family.OwnMarkReturn
import app.antresol.core.family.OwnMarkStart
import app.antresol.core.model.Card
import app.antresol.core.model.FamilyMember
import app.antresol.core.model.Kind
import app.antresol.core.model.KidAsk
import app.antresol.core.model.RequestStatus
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Trailer
import app.antresol.core.library.EpisodeState
import app.antresol.core.library.GuideView
import app.antresol.core.library.GuideEpisode
import app.antresol.core.model.WayRun
import app.antresol.core.ways.BestOfferState
import app.antresol.core.ways.OfferRow
import app.antresol.core.ways.WayInstead
import app.antresol.core.ways.offerSubject
import app.antresol.ui.ways.OfferTexts
import app.antresol.ui.ways.offersState
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayPlayback
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.defaultWay
import app.antresol.core.ways.wayOfAddon
import kotlinx.coroutines.launch
import app.antresol.ui.family.FamilyTexts
import app.antresol.ui.ways.Attach
import app.antresol.ui.ways.busyState
import app.antresol.ui.ways.defaultKeyState
import app.antresol.ui.ways.offerState
import app.antresol.ui.ways.pickerState
import app.antresol.ui.ways.statesState
import app.antresol.ui.trailers.Trailers
import app.antresol.ui.trailers.trailerLabel
import app.antresol.core.playback.Chapters
import app.antresol.tv.R as TvR
import app.antresol.tv.playback.AudioContent
import app.antresol.tv.playback.AudioEngine
import app.antresol.ui.LoadState
import app.antresol.tv.ui.LocalMediaUrls
import app.antresol.tv.ui.components.ErrorView
import app.antresol.tv.ui.components.FocusMemory
import app.antresol.tv.ui.components.InsteadButton
import app.antresol.tv.ui.components.LoadingView
import app.antresol.tv.ui.components.LocalPanelLetsGo
import app.antresol.ui.playback.MenuOption
import app.antresol.tv.ui.components.OptionsPanel
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.TopNavHeight
import app.antresol.tv.ui.components.canvasHeight
import app.antresol.tv.ui.components.ShelfRow
import app.antresol.tv.ui.components.TitleLogoSizes
import app.antresol.tv.ui.components.TrackRow
import app.antresol.tv.ui.components.TvIcons
import app.antresol.tv.ui.components.TvTextField
import app.antresol.tv.ui.components.VerticalShelfScrolling
import app.antresol.tv.ui.components.cardFocusKey
import app.antresol.ui.components.kindLabel
import app.antresol.tv.ui.components.rememberFocusMemory
import app.antresol.tv.ui.components.remembersFocus
import app.antresol.tv.ui.components.trapHorizontalFocus
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.tv.ui.home.HeroBackground
import app.antresol.ui.userMessage
import app.antresol.ui.R
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ArtworkImage
import app.antresol.ui.components.BadgeRow
import app.antresol.ui.components.TitleArt
import app.antresol.ui.format.Durations
import app.antresol.ui.format.TrackLabels
import app.antresol.ui.format.remainingDuration
import app.antresol.ui.format.spokenDuration
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.requests.TitleRequest
import app.antresol.ui.requests.requestStatusIcon
import app.antresol.ui.requests.requestStatusLabel
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion

/** The D-pad's arrows. */
private val ARROWS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/** Focus key of the first action (Play, Listen, Read) of a detail page. */
private const val PLAY_KEY = "action/play"

/** Focus key of the Want to Read button of a book page. */
private const val WANT_KEY = "action/want"
private const val WATCHLIST_KEY = "action/watchlist"
private const val WATCHED_KEY = "action/watched"

/** Focus key of Add to Playlist (albums) or Delete Playlist (playlists). */
private const val PLAYLIST_KEY = "action/playlist"

/** Focus key of «Ask a Parent» (or the state of the request) on a kid's title page. */
private const val REQUEST_KEY = "action/request"

/** Focus key of the «Семья» line under the buttons. */
private const val FAMILY_KEY = "action/family"

/** Focus key of the Trailer button of a movie or series page. */
private const val TRAILER_KEY = "action/trailer"
private const val SERIES_KEY = "action/series"

/** Focus keys of the ways' buttons: Play by a way when nothing of the library plays, the menu of the ways, a keep way. */
private const val WAY_PRIMARY_KEY = "action/way-primary"
private const val WAYS_KEY = "action/ways"

/** «Вернуться к своей отметке». */
private const val OWN_MARK_KEY = "action/own-mark"
private fun keepKey(way: AddonWay) = "action/keep/${way.key}"

/**
 * The detail page of any card: tinted backdrop, artwork, title, meta and overview. Movies,
 * episodes and series add Play/Resume, watchlist and watched actions, track and cast lines, and
 * (series) season pills with episode cards; other kinds show related rows (albums, volumes).
 */
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    audio: AudioEngine,
    onOpen: (Card) -> Unit,
    /** Plays a library item; [askOwn]: the player's prompt may offer a Family member's own mark (not when this page shows it). */
    onPlay: (itemId: Long, mode: ResumeMode, askOwn: Boolean) -> Unit,
    onNowPlaying: () -> Unit,
    onRead: (volumeId: Long, fromStart: Boolean) -> Unit,
    /** A trailer that plays inside the app (own player or embedded), with its display name. */
    onTrailer: (Trailer, name: String) -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    /** A side panel (add to playlist, delete) opened or closed: the shell hides its nav meanwhile. */
    onPanelOpenChanged: (Boolean) -> Unit,
    /** The page's item is gone (a deleted playlist): leave the page. */
    onClose: () -> Unit,
    /** Plays what an addon's way answered with (see [WayPlayback]). */
    onPlayWay: (WayPlayback) -> Unit = {},
    /** The title page was opened for something the library has: show the library's own page instead. */
    onOpenLibraryItem: (Card) -> Unit = {},
    /** «К сериалу» on an episode's page. */
    onOpenSeries: (seriesId: Long) -> Unit = {},
) {
    // Back from the player: progress, watched marks and the next episode changed.
    var resumedOnce by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (resumedOnce) viewModel.refresh() else resumedOnce = true
        viewModel.ways?.resume()
        viewModel.bestOffer?.resume()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.ways?.pause()
        viewModel.bestOffer?.pause()
    }
    Box(Modifier.fillMaxSize().testTag("page/detail")) {
        when (val state = viewModel.state) {
            LoadState.Loading -> LoadingView()
            is LoadState.Failed -> ErrorView(state.error, onRetry = viewModel::reload, takeFocus = canTakeFocus())
            is LoadState.Ready -> {
                state.value.video?.libraryItemId?.let { libraryId ->
                    LaunchedEffect(libraryId) { onOpenLibraryItem(Card(id = libraryId, kind = state.value.card.kind, title = state.value.card.title)) }
                }
                DetailContent(
                    model = state.value,
                    viewModel = viewModel,
                    audio = audio,
                    actions = DetailActions(onOpen, onPlay, onNowPlaying, onRead, onClose, onTrailer, onPlayWay, onOpenSeries),
                    onScrolledToTop = onScrolledToTop,
                    canTakeFocus = canTakeFocus,
                    onPanelOpenChanged = onPanelOpenChanged,
                )
            }
        }
    }
}

/** Where the detail page's buttons and cards lead. */
private class DetailActions(
    val open: (Card) -> Unit,
    val play: (Long, ResumeMode, Boolean) -> Unit,
    val nowPlaying: () -> Unit,
    val read: (Long, Boolean) -> Unit,
    val close: () -> Unit,
    val trailer: (Trailer, String) -> Unit,
    val playWay: (WayPlayback) -> Unit,
    val openSeries: (Long) -> Unit,
)

/**
 * The panels of the addons' ways: the menu of the ways to watch (the title's, or one [episode]'s), which gives focus
 * back to [returnKey] when it closes, and the menu of a keep way.
 */
private sealed interface WaysPanel {
    /** What can start the title, best first. */
    data class Offers(val returnKey: String) : WaysPanel

    data class Menu(val ways: List<AddonWay>, val returnKey: String, val episode: GuideEpisode? = null) : WaysPanel

    data class Keep(val way: AddonWay) : WaysPanel
}

/** The side panels of a detail page: playlists (music), the trailer chooser (video) and the family's places. */
private enum class PlaylistPanel { AddTo, Name, ConfirmDelete, Trailers, Family }

@Composable
private fun DetailContent(
    model: DetailModel,
    viewModel: DetailViewModel,
    audio: AudioEngine,
    actions: DetailActions,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    onPanelOpenChanged: (Boolean) -> Unit,
) {
    val focus = rememberFocusMemory()
    var panel by remember { mutableStateOf<PlaylistPanel?>(null) }
    var hadPanel by remember { mutableStateOf(false) }
    var lastPanel by remember { mutableStateOf<PlaylistPanel?>(null) }
    // The addons' ways: the watch ways join Play (or are its first button), the keep ways are buttons of their own.
    val ways = viewModel.ways
    val offer = ways.offerState()
    val wayStates = ways.statesState()
    val wayBusy = ways.busyState()
    val wayDefaultKey = ways.defaultKeyState()
    // The way «Play» runs for this title: the one the viewer chose for it, else the first.
    val defaultWay = offer.watch.defaultWay(wayDefaultKey)
    val picker = ways.pickerState()
    var waysPanel by remember { mutableStateOf<WaysPanel?>(null) }
    // A closing panel lets the focus out, so the page gets it back before the panel is gone.
    var lettingGo by remember { mutableStateOf(false) }
    val panelLetsGo = remember { { lettingGo } }
    val pageScope = androidx.compose.runtime.rememberCoroutineScope()
    var wayNotice by remember { mutableStateOf<String?>(null) }
    // Where focus goes back to when what a way opened closes.
    var wayReturnKey by remember { mutableStateOf(WAYS_KEY) }
    val wayTarget = model.wayTarget()
    val resourcesOfPage = LocalContext.current.resources
    ways.Attach(wayTarget, resourcesOfPage, onPlay = actions.playWay, onText = { wayNotice = it })
    // What can start a title off the library: asked while some way could run it.
    val bestOffer = viewModel.bestOffer
    val offers = bestOffer.offersState()
    val guide = model.video?.guide
    val offerSubject = remember(wayTarget, guide, offer.watch.isEmpty()) {
        if (guide == null || offer.watch.isEmpty()) null else offerSubject(wayTarget, guide)
    }
    LaunchedEffect(bestOffer, offerSubject) { bestOffer?.attach(offerSubject) }
    val runWay: (AddonWay, Int?, Int?, Boolean, String, Boolean) -> Unit = { way, season, episode, choose, returnKey, makeDefault ->
        wayNotice = null
        wayReturnKey = returnKey
        wayTarget?.let { ways?.start(WayCall(way, it, season, episode), choose, makeDefault) }
    }
    var hadPicker by remember { mutableStateOf(false) }
    LaunchedEffect(panel, waysPanel, picker != null) {
        onPanelOpenChanged(panel != null || waysPanel != null || picker != null)
        // The pill that opened the panel gets focus back.
        if (panel != null) {
            hadPanel = true
            lastPanel = panel
        } else if (hadPanel) {
            hadPanel = false
            val opener = when (lastPanel) {
                PlaylistPanel.Trailers -> TRAILER_KEY
                PlaylistPanel.Family -> FAMILY_KEY
                else -> PLAYLIST_KEY
            }
            focus.giveBack(opener, opener)
        }
        if (picker != null) {
            hadPicker = true
        } else if (hadPicker && waysPanel == null) {
            hadPicker = false
            focus.giveBack(wayReturnKey, WAYS_KEY)
        }
    }
    val context = LocalContext.current
    // Shown under the buttons when nothing on the TV plays a trailer (no WebView and no app for it).
    var trailerFailed by remember { mutableStateOf(false) }
    val resources = context.resources
    val openTrailer: (Trailer) -> Unit = { trailer ->
        trailerFailed = when (Trailers.howToPlay(trailer)) {
            Trailers.Mode.Player, Trailers.Mode.Embed -> {
                actions.trailer(trailer, trailerLabel(resources, trailer))
                false
            }
            Trailers.Mode.External -> !Trailers.open(context, trailer)
        }
    }
    BackHandler(enabled = panel != null) { panel = null }
    // The position ticks twice a second: the page reads only which chapter it is in.
    val playingBook = (audio.content as? AudioContent.Audiobook)?.takeIf { it.book.card.id == model.book?.detail?.card?.id }
    val currentChapter by remember(playingBook) { derivedStateOf { playingBook?.let { Chapters.indexAt(it.chapters, audio.positionMs) } } }
    val listState = rememberLazyListState()
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 80 } }
    LaunchedEffect(atTop) { onScrolledToTop(atTop) }
    val video = model.video
    val music = model.music
    val book = model.book
    val chapters = book?.takeIf { it.isAudiobook }?.detail?.chapters.orEmpty()
    val tall = model.rows.isEmpty() && video?.seasons.isNullOrEmpty() && music?.tracks.isNullOrEmpty() && chapters.isEmpty()
    val headerHeight = canvasHeight() * if (tall) 1f else 0.62f
    val firstKey = when {
        video?.playTarget != null -> PLAY_KEY
        video != null && offer.watch.isNotEmpty() -> WAY_PRIMARY_KEY
        video != null && video.outsideLibrary && video.kidRequest != null -> REQUEST_KEY
        video != null && video.outsideLibrary -> offer.keep.firstOrNull()?.let(::keepKey)
        !music?.tracks.isNullOrEmpty() -> PLAY_KEY
        model.card.kind == Kind.PLAYLIST -> PLAYLIST_KEY
        book != null && (book.isAudiobook || book.comic != null) -> PLAY_KEY
        book != null && book.detail.kind != Kind.COMIC_VOLUME -> WANT_KEY
        // Nothing to play: the first action shown (a video always has Mark as Watched).
        video != null -> if (video.canWatchlist) WATCHLIST_KEY else WATCHED_KEY
        // An empty album or a comic volume without a readable file has no buttons: start on its rows.
        else -> model.rows.firstOrNull { it.cards.isNotEmpty() }?.let { cardFocusKey(it.id, it.cards.first()) }
    }
    val onOpen = actions.open
    // The player asks for the member's own mark itself unless this page already shows it («Вернуться к своей отметке»).
    val ownMarkShown = video?.ownMark ?: viewModel.addonOwnMark
    val onPlay: (Long, ResumeMode) -> Unit = { id, mode -> actions.play(id, mode, ownMarkShown == null) }
    // What the player does after the own mark was chosen by hand, or a place of the family: nothing asks again.
    val onPlayChosen: (Long) -> Unit = { id -> actions.play(id, ResumeMode.Chosen, false) }
    val familyKind = model.familyKind()
    // The way of [addonId] that plays this title: the one remembered for it when that addon has it, else its first.
    val wayOfAddon: (String) -> AddonWay? = { addonId ->
        offer.watch.wayOfAddon(addonId, defaultWay?.key)
    }
    // Continuing from a profile's place: the server copies it into this profile's progress, then it plays from there. On
    // a title off the library the place is in an addon's history: the addon takes it, and its way plays it on at once.
    val jumpFamily: (FamilyMember) -> Unit = { member ->
        if (video?.outsideLibrary == true) {
            val way = wayOfAddon(member.addonId)
            if (way == null) {
                // Nothing of that addon plays the title here: nothing is taken.
                wayNotice = resources.getString(R.string.family_jump_failed)
            } else {
                viewModel.family.jump(member) { place ->
                    panel = null
                    // A next episode, or one not started, takes nothing and plays that episode; any other place plays on.
                    val episode = place.takeIf { !Family.adopts(it) && it.season >= 0 && it.episode > 0 && model.card.kind == Kind.SERIES }
                    runWay(way, episode?.season, episode?.episode, false, FAMILY_KEY, false)
                }
            }
        } else {
            viewModel.family.jump(member) { place ->
                when (familyKind) {
                    FamilyKind.Audiobook -> viewModel.listen(fromMs = place.positionMs, onStarted = actions.nowPlaying)
                    FamilyKind.Comic -> actions.read(place.itemId, place.next)
                    // Their place is this profile's own now and was picked by hand: the player asks nothing.
                    else -> actions.play(place.itemId, if (place.next) ResumeMode.FromStart else ResumeMode.Chosen, false)
                }
            }
        }
    }
    // A title off the library has no button until the addons' ways are known, a moment after the page. Android rests
    // focus on what is there meanwhile (an episode), and the memory would take that for the viewer's place: unless a
    // key was pressed, focus goes to the first button when it arrives.
    val buttonless = remember(focus) { firstKey == null }
    var steered by remember(focus) { mutableStateOf(false) }
    // Arrow presses counted: the button beside a slow start takes the focus only if none came after it.
    var moves by remember(focus) { mutableIntStateOf(0) }
    LaunchedEffect(firstKey) {
        if (firstKey == null) return@LaunchedEffect
        if (buttonless && !steered) focus.forget()
        focus.restore(firstKey, canTakeFocus)
    }
    val noteKeys = Modifier.onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) {
            steered = true
            if (it.key in ARROWS) moves++
        }
        false
    }
    Box(Modifier.fillMaxSize().then(noteKeys)) {
        HeroBackground(model.card)
        VerticalShelfScrolling {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 56.dp),
                // No uniform spacing: sections keep [SectionGap] above them while song and chapter rows sit close.
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = headerHeight)
                            // A long header (logo, overview, two lines of buttons) starts under the nav, not behind it.
                            .padding(start = ScreenPaddingH, end = ScreenPaddingH, top = TopNavHeight, bottom = 32.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        DetailHeader(model) {
                            if (video != null) {
                                VideoActions(
                                    video = video,
                                    kind = model.card.kind,
                                    focus = focus,
                                    playKey = PLAY_KEY,
                                    onPlay = onPlay,
                                    onToggleWatchlist = viewModel::toggleWatchlist,
                                    onToggleWatched = viewModel::toggleWatched,
                                    onOpenSeries = video.seriesId?.let { id -> { actions.openSeries(id) } },
                                    request = viewModel.request?.takeIf { video.outsideLibrary && video.kidRequest != null },
                                    onAsk = { viewModel.request?.ask(KidAsk(kind = model.card.kind, tmdbId = video.tmdbId ?: 0, title = model.card.title)) },
                                    hasTrailer = viewModel.trailers.isNotEmpty(),
                                    onTrailer = {
                                        val trailers = viewModel.trailers
                                        // One trailer plays at once; several open the chooser.
                                        if (trailers.size == 1) openTrailer(trailers.single()) else panel = PlaylistPanel.Trailers
                                    },
                                    ways = WaysRowState(
                                        watch = offer.watch,
                                        defaultWay = defaultWay,
                                        keep = offer.keep,
                                        states = wayStates,
                                        busy = wayBusy,
                                        detail = OfferTexts.line(resourcesOfPage, offers.shown?.offer, offers.lacking, offers.searching).ifEmpty { null },
                                        waiting = offers.waiting,
                                        instead = offers.instead,
                                        onInstead = { bestOffer?.playInstead() },
                                        moves = { moves },
                                        onInsteadGone = { pageScope.launch { focus.giveBack(WAY_PRIMARY_KEY, WAYS_KEY) } },
                                        onPlay = { way ->
                                            val today = { runWay(way, null, null, false, WAY_PRIMARY_KEY, false) }
                                            wayNotice = null
                                            wayReturnKey = WAY_PRIMARY_KEY
                                            bestOffer?.press(today) ?: today()
                                        },
                                        onMenu = { returnKey ->
                                            waysPanel = if (offers.rows.isEmpty()) WaysPanel.Menu(offer.watch, returnKey) else WaysPanel.Offers(returnKey)
                                        },
                                        onChoose = { way, returnKey -> runWay(way, null, null, true, returnKey, false) },
                                        onKeep = { way ->
                                            val state = wayStates[way.key]
                                            if (state?.active == true && state.cancel) waysPanel = WaysPanel.Keep(way) else runWay(way, null, null, false, keepKey(way), false)
                                        },
                                    ),
                                    ownMark = video.ownMark ?: viewModel.addonOwnMark,
                                    ownMarkBusy = viewModel.returningToOwnMark,
                                    onOwnMark = {
                                        viewModel.returnToOwnMark { start ->
                                            when (start) {
                                                // The marks are back: the saved place is the own one, and it was chosen.
                                                is OwnMarkStart.Item -> onPlayChosen(start.id)
                                                is OwnMarkStart.Series -> onPlayChosen(start.id)
                                                // The addon's way, at once: it goes on from the own place.
                                                is OwnMarkStart.Way -> wayOfAddon(start.addonId)?.let { runWay(it, null, null, false, OWN_MARK_KEY, false) }
                                            }
                                        }
                                    },
                                )
                                wayNotice?.let { Text(it, style = Antresol.typography.caption, color = AntresolColors.Label, modifier = Modifier.testTag("way-notice")) }
                                if (trailerFailed) {
                                    Text(stringResource(R.string.trailer_no_app), style = Antresol.typography.caption, color = AntresolColors.LabelSecondary)
                                }
                            }
                            if (music != null && (music.tracks.isNotEmpty() || model.card.kind == Kind.PLAYLIST)) {
                                MusicActions(
                                    music = music,
                                    kind = model.card.kind,
                                    focus = focus,
                                    viewModel = viewModel,
                                    onNowPlaying = actions.nowPlaying,
                                    onAddToPlaylist = {
                                        viewModel.loadPlaylists()
                                        panel = PlaylistPanel.AddTo
                                    },
                                    onDelete = { panel = PlaylistPanel.ConfirmDelete },
                                )
                            }
                            if (book != null) {
                                BookActions(book, focus, viewModel, actions)
                            }
                            // «Семья»: one quiet line under the buttons, only when somebody else has progress here.
                            if (familyKind != null && viewModel.family.members.isNotEmpty()) {
                                FamilyLine(
                                    members = viewModel.family.members,
                                    kind = familyKind,
                                    chapters = chapters,
                                    onClick = { panel = PlaylistPanel.Family },
                                    modifier = Modifier.remembersFocus(focus, FAMILY_KEY).trapHorizontalFocus(),
                                )
                                if (viewModel.family.failed) FamilyFailed(viewModel.family.refusal)
                            }
                            if (video != null || music != null || book != null) {
                                viewModel.actionError?.let { error ->
                                    Text(
                                        error.userMessage(LocalContext.current.resources),
                                        style = Antresol.typography.caption,
                                        color = AntresolColors.Red,
                                    )
                                }
                            }
                        }
                    }
                }
                if (music != null && music.tracks.isNotEmpty()) {
                    item(key = "tracks-title") { SectionTitle(stringResource(music.tracksTitle)) }
                    itemsIndexed(music.tracks, key = { index, track -> "track/${track.id}/$index" }) { index, track ->
                        TrackRow(
                            leading = (track.trackNo.takeIf { model.card.kind == Kind.ALBUM && it > 0 } ?: (index + 1)).toString(),
                            title = track.title,
                            subtitle = track.artist.takeIf { it.isNotBlank() && it != model.byline },
                            trailing = Durations.clock(track.durationMs),
                            playing = audio.currentTrack?.id == track.id,
                            onClick = { viewModel.playTracks(index, onStarted = actions.nowPlaying) },
                            modifier = Modifier
                                .padding(horizontal = ScreenPaddingH, vertical = 2.dp)
                                .remembersFocus(focus, "track/${track.id}/$index"),
                        )
                    }
                }
                if (book != null && chapters.size > 1) {
                    item(key = "chapters-title") { SectionTitle(stringResource(R.string.detail_chapters)) }
                    itemsIndexed(chapters, key = { _, chapter -> "chapter/${chapter.idx}" }) { index, chapter ->
                        TrackRow(
                            leading = (index + 1).toString(),
                            title = chapter.title.ifBlank { stringResource(TvR.string.now_playing_chapter_of, index + 1, chapters.size) },
                            subtitle = Durations.clock(chapter.startMs),
                            trailing = Durations.clock((chapter.endMs - chapter.startMs).coerceAtLeast(0)),
                            playing = currentChapter == index,
                            onClick = { viewModel.listen(fromMs = chapter.startMs, onStarted = actions.nowPlaying) },
                            modifier = Modifier
                                .padding(horizontal = ScreenPaddingH, vertical = 2.dp)
                                .remembersFocus(focus, "chapter/${chapter.idx}"),
                        )
                    }
                }
                if (video != null && video.seasons.isNotEmpty()) {
                    item(key = "seasons") {
                        SeasonsSection(
                            modifier = Modifier.padding(top = SectionGap),
                            guide = video.guide,
                            initialEpisodeId = video.playTarget?.itemId,
                            // «Вид» of an anime: the view this series was left in, and the choice kept for it
                            initialView = remember(video.tmdbId) { video.tmdbId?.takeIf { it > 0 }?.let { viewModel.episodeViews.get(Kind.SERIES, it) } ?: GuideView.Released },
                            onViewChosen = { view -> video.tmdbId?.takeIf { it > 0 }?.let { viewModel.episodeViews.set(Kind.SERIES, it, view) } },
                            focus = focus,
                            onPlayEpisode = { onPlay(it.id, ResumeMode.Ask) },
                            onOpenEpisode = { onOpen(it.toCard()) },
                            episodeWays = { episode ->
                                when {
                                    wayTarget == null || model.card.kind != Kind.SERIES || ways == null -> emptyList()
                                    episode.state == EpisodeState.Upcoming -> emptyList()
                                    else -> ways.forEpisode(inLibrary = episode.state == EpisodeState.Downloaded)
                                }
                            },
                            // OK on an episode that is not in the library plays it by the title's way; hold OK: the menu of the ways.
                            onPlayEpisodeWay = { episode, list ->
                                list.defaultWay(wayDefaultKey)?.let { way -> runWay(way, episode.season, episode.number, false, episodeFocusKey(episode), false) }
                            },
                            onEpisodeWays = { episode, list -> waysPanel = WaysPanel.Menu(list, episodeFocusKey(episode), episode) },
                            episodeBusy = { episode -> wayBusy?.isFor(episode.season, episode.number) == true },
                        )
                    }
                }
                if (video != null && video.cast.isNotEmpty()) {
                    item(key = "cast") {
                        CastRow(video.cast, focus, Modifier.padding(top = SectionGap))
                    }
                }
                items(model.rows, key = { it.id }) { row ->
                    ShelfRow(
                        shelfId = row.id,
                        title = row.titleRes?.let { stringResource(it) } ?: row.title,
                        cards = row.cards,
                        onOpen = onOpen,
                        focus = focus,
                        modifier = Modifier.padding(top = SectionGap),
                    )
                }
            }
        }
        PlaylistPanels(panel, model, viewModel, onPanel = { panel = it }, onDeleted = actions.close, onTrailer = openTrailer)
        if (panel == PlaylistPanel.Family && familyKind != null) {
            FamilyPanel(viewModel.family.members, familyKind, chapters, onJump = jumpFamily, onDismiss = { panel = null })
        }
        CompositionLocalProvider(LocalPanelLetsGo provides panelLetsGo) {
            WayPanels(
                panel = waysPanel,
                picker = picker,
                states = wayStates,
                defaultKey = wayDefaultKey,
                offers = offers,
                watchWays = offer.watch,
                onPickOffer = { row, returnKey ->
                    wayNotice = null
                    wayReturnKey = returnKey
                    // Failing, and the next one too: the title's way, as without offers.
                    bestOffer?.pick(row) { runWay(row.way, null, null, false, returnKey, false) }
                },
                onPanel = { next ->
                    // What a panel hands focus back to: the button (or episode) that opened it.
                    val key = when (val closing = waysPanel) {
                        is WaysPanel.Offers -> closing.returnKey
                        is WaysPanel.Menu -> closing.returnKey
                        is WaysPanel.Keep -> keepKey(closing.way)
                        null -> WAYS_KEY
                    }
                    val closes = next == null && picker == null
                    // Before the panel goes: the page does not move.
                    if (closes) {
                        lettingGo = true
                        focus.giveBackNow(key)
                        lettingGo = false
                    }
                    waysPanel = next
                    if (closes) pageScope.launch { focus.giveBack(key, WAYS_KEY) }
                },
                // A way picked in the menu becomes the title's way; «Audio & quality…» chooses by hand with the checked one.
                onRun = { way, season, episode, returnKey -> runWay(way, season, episode, false, returnKey, true) },
                onChoose = { way, season, episode, returnKey -> runWay(way, season, episode, true, returnKey, false) },
                onOpenEpisode = { episode -> episode.card?.let { onOpen(it.toCard()) } },
                onCancel = { way -> ways?.cancel(way) },
                onPickerChoose = { row -> ways?.choose(row) },
                onPickerBack = { ways?.back() },
            )
        }
    }
}

/** Add to Playlist (with "New Playlist"), the name of a new playlist, and the delete confirmation. */
@Composable
private fun PlaylistPanels(
    panel: PlaylistPanel?,
    model: DetailModel,
    viewModel: DetailViewModel,
    onPanel: (PlaylistPanel?) -> Unit,
    onDeleted: () -> Unit,
    onTrailer: (Trailer) -> Unit,
) {
    when (panel) {
        PlaylistPanel.Trailers -> {
            val resources = LocalContext.current.resources
            OptionsPanel(
                title = stringResource(R.string.trailer_choose),
                options = viewModel.trailers.map { trailer ->
                    MenuOption(trailerLabel(resources, trailer), selected = false, badge = trailer.lang.uppercase().ifBlank { null }) { onTrailer(trailer) }
                },
                onDismiss = { onPanel(null) },
                focusIndex = 0,
            )
        }
        PlaylistPanel.AddTo -> {
            val playlists = viewModel.playlists
            val error = (playlists as? LoadState.Failed)?.error?.userMessage(LocalContext.current.resources)
            // The panel closes after any choice; "New Playlist" then opens the name panel instead.
            var next by remember { mutableStateOf<PlaylistPanel?>(null) }
            OptionsPanel(
                title = stringResource(R.string.playlist_add),
                note = error ?: stringResource(R.string.state_loading).takeIf { playlists !is LoadState.Ready },
                options = listOf(MenuOption(stringResource(R.string.playlist_new), selected = false) { next = PlaylistPanel.Name }) +
                    ((playlists as? LoadState.Ready)?.value.orEmpty()).map { playlist ->
                        MenuOption(playlist.name, selected = false) { viewModel.addToPlaylist(playlist) }
                    },
                onDismiss = { onPanel(next) },
                focusIndex = 0,
            )
        }
        PlaylistPanel.Name -> PlaylistNamePanel(
            onCreate = { name ->
                viewModel.createPlaylist(name)
                onPanel(null)
            },
        )
        PlaylistPanel.ConfirmDelete -> OptionsPanel(
            title = stringResource(R.string.playlist_delete_title, model.card.title),
            note = stringResource(R.string.playlist_delete_body),
            options = listOf(
                MenuOption(stringResource(R.string.action_cancel), selected = false) {},
                MenuOption(stringResource(R.string.playlist_delete), selected = false) { viewModel.deletePlaylist(onDeleted) },
            ),
            onDismiss = { onPanel(null) },
            focusIndex = 0,
        )
        // Drawn by the page itself (it needs the family and where continuing leads).
        PlaylistPanel.Family -> Unit
        null -> Unit
    }
}

/** The name of a new playlist: a text field (OK opens the keyboard) and Create. */
@Composable
private fun PlaylistNamePanel(onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.tryRequestFocus() }
    Box(
        Modifier
            .fillMaxSize()
            .background(AntresolColors.Scrim.copy(alpha = 0.5f)),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(380.dp)
                .background(AntresolColors.BackgroundElevated)
                .padding(horizontal = 32.dp, vertical = 36.dp)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(stringResource(R.string.playlist_new), style = Antresol.typography.sectionTitle)
            TvTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.playlist_name),
                onSubmit = { if (name.isNotBlank()) onCreate(name) },
                modifier = Modifier.focusRequester(field).testTag("playlist-name"),
            )
            PillButton(
                text = stringResource(R.string.playlist_create),
                onClick = { if (name.isNotBlank()) onCreate(name) },
                icon = AntresolIcons.Plus,
                style = PillStyle.Primary,
                modifier = Modifier.testTag("playlist-name-confirm"),
            )
        }
    }
}

@Composable
private fun DetailHeader(model: DetailModel, actions: @Composable () -> Unit) {
    val card = model.card
    val urls = LocalMediaUrls.current
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.Bottom) {
        if (card.backdrop.isEmpty()) {
            val square = card.kind in setOf(Kind.ALBUM, Kind.ARTIST, Kind.PLAYLIST)
            ArtworkImage(
                url = urls?.image(card.poster),
                title = card.title,
                modifier = Modifier
                    .width(if (square) 190.dp else 160.dp)
                    .aspectRatio(if (square) 1f else AntresolMotion.POSTER_ASPECT),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 620.dp)) {
                DetailText(model)
            }
            actions()
        }
    }
}

@Composable
private fun DetailText(model: DetailModel) {
    val typography = Antresol.typography
    val card = model.card
    kindLabel(card.kind)?.let { Text(it.uppercase(), style = typography.eyebrow) }
    // The title's logo when it has one (the server sends it only in the viewer's language), else its words.
    TitleArt(title = card.title, logoUrl = LocalMediaUrls.current?.image(card.logo), box = TitleLogoSizes.page) {
        Text(
            text = card.title,
            style = typography.heroTitle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("detail-title"),
        )
    }
    val byline = listOfNotNull(
        model.byline.ifBlank { null } ?: card.subtitle.ifBlank { null },
        model.narrator.ifBlank { null }?.let { stringResource(R.string.detail_narrated_by, it) },
    ).joinToString(" · ")
    if (byline.isNotEmpty()) Text(byline, style = typography.bodyEmphasis, color = AntresolColors.LabelSecondary)
    val meta = listOfNotNull(
        card.year?.toString(),
        model.durationMs?.let { spokenDuration(it) },
        model.songCount?.let { pluralStringResource(R.plurals.song_count, it, it) },
        model.rating?.ifBlank { null },
        model.genres.take(3).joinToString(", ").ifBlank { null },
    ).joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (meta.isNotEmpty()) Text(meta, style = typography.body, color = AntresolColors.LabelSecondary)
        BadgeRow(card.badges, max = 4)
    }
    if (model.overview.isNotBlank()) {
        Text(
            text = model.overview,
            style = typography.body,
            color = AntresolColors.Label.copy(alpha = 0.85f),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
    model.video?.let { VideoFacts(it) }
}

/** "Audio: English, Russian · Subtitles: English" (the cast has its own row below). */
@Composable
private fun VideoFacts(video: VideoInfo) {
    val resources = LocalContext.current.resources
    val tracks = listOfNotNull(
        video.audio.takeIf { it.size > 1 }?.let { list ->
            stringResource(R.string.detail_audio) + ": " + list.joinToString(", ") { TrackLabels.language(it.lang) ?: TrackLabels.audio(resources, it) }
        },
        video.subtitles.takeIf { it.isNotEmpty() }?.let { list ->
            stringResource(R.string.detail_subtitles) + ": " + list.map { TrackLabels.subtitle(resources, it) }.distinct().joinToString(", ")
        },
    ).joinToString(" · ")
    if (tracks.isNotEmpty()) {
        Text(tracks, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * How the page's Play/Resume button starts the player: a series or season page lets the app choose the episode
 * ([ResumeMode.Resume]), an episode's own page is the person's pick of that very episode ([ResumeMode.Picked]).
 */
internal fun primaryPlayMode(kind: String): ResumeMode = if (kind == Kind.EPISODE) ResumeMode.Picked else ResumeMode.Resume

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoActions(
    video: VideoInfo,
    kind: String,
    focus: FocusMemory,
    playKey: String,
    onPlay: (Long, ResumeMode) -> Unit,
    onToggleWatchlist: () -> Unit,
    onToggleWatched: () -> Unit,
    hasTrailer: Boolean,
    onTrailer: () -> Unit,
    /** Opens the series of an episode's page; null anywhere else. */
    onOpenSeries: (() -> Unit)? = null,
    ways: WaysRowState? = null,
    /** A kid's «Ask a Parent» of this title off the library (null: not a kid's page). */
    request: TitleRequest? = null,
    onAsk: () -> Unit = {},
    /** A Family member's own mark here: «Вернуться к своей отметке С1 Э2 0:43» after the primary button. */
    ownMark: OwnMarkReturn? = null,
    ownMarkBusy: Boolean = false,
    onOwnMark: () -> Unit = {},
) {
    val resources = LocalContext.current.resources
    val target = video.playTarget
    // Nothing of the library plays: «Play» runs the way of the addons chosen for the title, else the first.
    val primaryWay = ways?.defaultWay.takeIf { target == null }
    // The menu of the ways (a chevron beside Play) when the addons offer any way to watch.
    val hasMenu = ways != null && ways.watch.isNotEmpty()
    // Every label stays whole: the buttons go on one line while they fit, and the one that does not (the longer
    // Russian labels) goes below instead of running off the screen.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .padding(top = 8.dp)
            .trapHorizontalFocus(),
    ) {
        if (target != null) {
            val resuming = target.resumeMs > 0
            val label = when {
                target.season != null && target.episode != null -> stringResource(
                    if (resuming) R.string.detail_resume_episode else R.string.detail_play_episode,
                    target.season,
                    target.episode,
                )
                resuming -> stringResource(R.string.action_resume)
                else -> stringResource(R.string.action_play)
            }
            // A Family member's place here is the Family's: the button names it («Продолжить с 12:00 · Семья»).
            val family = video.viaFamily?.takeIf { resuming }
            val episodeLabel = target.season != null && target.episode != null
            PillButton(
                text = if (family == null) label else FamilyTexts.viaFamily(resources, family, if (episodeLabel) 0L else target.resumeMs, label),
                onClick = { onPlay(target.itemId, primaryPlayMode(kind)) },
                icon = AntresolIcons.Play,
                style = PillStyle.Primary,
                modifier = Modifier.remembersFocus(focus, playKey),
            )
            if (resuming && kind != Kind.SERIES && kind != Kind.SEASON) {
                PillButton(
                    text = stringResource(R.string.action_play_from_start),
                    onClick = { onPlay(target.itemId, ResumeMode.FromStart) },
                    icon = AntresolIcons.Restart,
                    modifier = Modifier.remembersFocus(focus, "action/restart"),
                )
            }
        }
        if (primaryWay != null && ways != null) {
            // Only a run of this very button (the title itself) shows «Opening…»; one of an episode does not.
            // Waiting for the offers, or a run of the title itself; one of an episode does not count.
            val working = ways.waiting || ways.busy?.isFor(null, null) == true
            PillButton(
                text = if (working) stringResource(R.string.way_busy) else stringResource(R.string.action_play),
                detail = ways.detail,
                onClick = { ways.onPlay(primaryWay) },
                // Hold OK: the menu of the ways, as the chevron beside it.
                onLongClick = { ways.onMenu(WAY_PRIMARY_KEY) },
                icon = AntresolIcons.Play,
                style = PillStyle.Primary,
                enabled = ways.busy == null,
                modifier = Modifier.remembersFocus(focus, WAY_PRIMARY_KEY).testTag("way-primary"),
            )
        }
        if (hasMenu && ways != null) {
            PillButton(
                text = "",
                onClick = { ways.onMenu(WAYS_KEY) },
                icon = AntresolIcons.ChevronDown,
                contentDescription = stringResource(R.string.way_more),
                modifier = Modifier.remembersFocus(focus, WAYS_KEY).testTag("ways-more"),
            )
        }
        if (ownMark != null) {
            PillButton(
                text = if (ownMarkBusy) stringResource(R.string.way_busy) else FamilyTexts.backToMyMark(resources, ownMark.place),
                onClick = onOwnMark,
                icon = AntresolIcons.Recall,
                enabled = !ownMarkBusy,
                modifier = Modifier.remembersFocus(focus, OWN_MARK_KEY).testTag("action-own-mark"),
            )
        }
        if (onOpenSeries != null) {
            PillButton(
                text = stringResource(R.string.action_go_to_show),
                onClick = onOpenSeries,
                icon = AntresolIcons.Tv,
                modifier = Modifier.remembersFocus(focus, SERIES_KEY).testTag("action-series"),
            )
        }
        if (video.canWatchlist) {
            PillButton(
                text = stringResource(if (video.inWatchlist) R.string.detail_in_watchlist else R.string.action_add_watchlist),
                onClick = onToggleWatchlist,
                icon = if (video.inWatchlist) AntresolIcons.Check else AntresolIcons.Plus,
                modifier = Modifier.remembersFocus(focus, WATCHLIST_KEY),
            )
        }
        if (!video.outsideLibrary) {
            PillButton(
                text = stringResource(if (video.watched) R.string.action_mark_unwatched else R.string.action_mark_watched),
                onClick = onToggleWatched,
                icon = AntresolIcons.CheckCircle,
                modifier = Modifier.remembersFocus(focus, WATCHED_KEY),
            )
        }
        if (request != null) RequestPill(request, focus, onAsk)
        // Last, so the buttons do not shift when the trailers arrive after the page.
        if (hasTrailer) {
            PillButton(
                text = stringResource(R.string.action_trailer),
                onClick = onTrailer,
                icon = AntresolIcons.Trailer,
                modifier = Modifier.remembersFocus(focus, TRAILER_KEY).testTag("action-trailer"),
            )
        }
    }
    if (request != null) RequestNotes(request)
    ways?.instead?.let {
        Row(Modifier.padding(top = 2.dp).trapHorizontalFocus()) {
            InsteadButton(it, ways.onInstead, moves = ways.moves, onGone = ways.onInsteadGone)
        }
    }
    // The buttons of the ways that keep a copy on the server (a ring shows how far each is).
    if (ways != null && ways.keep.isNotEmpty()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .padding(top = 2.dp)
                .trapHorizontalFocus(),
        ) {
            ways.keep.forEach { way ->
                KeepWayPill(
                    way = way,
                    state = ways.states[way.key],
                    working = ways.busy?.isFor(way, null, null) == true,
                    onClick = { ways.onKeep(way) },
                    onLongClick = { ways.onChoose(way, keepKey(way)) },
                    modifier = Modifier.remembersFocus(focus, keepKey(way)).testTag("way-keep-${way.id}"),
                )
            }
        }
        // What a keep way says about itself («Saved 40%», and «Saved» once it is done), in the server's words.
        ways.keep.forEach { way ->
            ways.states[way.key]?.text?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Antresol.typography.caption, color = AntresolColors.LabelSecondary)
            }
        }
    }
}

/**
 * A kid's page of a title the library does not have: «Ask a Parent», then (once asked) the state of the request. The
 * state is a button too, so focus has somewhere to rest; OK on it does nothing.
 */
@Composable
private fun RequestPill(request: TitleRequest, focus: FocusMemory, onAsk: () -> Unit) {
    val made = request.request
    val asking = made == null && request.canAsk
    // One button for both: when the answer arrives it is this very button that turns into the state, so focus stays on it.
    PillButton(
        text = stringResource(
            when {
                made != null -> requestStatusLabel(made.status)
                request.busy -> R.string.request_asking
                else -> R.string.request_ask
            },
        ),
        onClick = { if (asking) onAsk() },
        icon = if (made != null) requestStatusIcon(made.status) else AntresolIcons.Send,
        style = if (asking) PillStyle.Primary else PillStyle.Glass,
        modifier = Modifier.remembersFocus(focus, REQUEST_KEY).testTag(if (made != null) "request-status" else "request-ask"),
    )
}

/** Under the buttons: why a title cannot be asked for, what went wrong asking, and the reason a parent gave. */
@Composable
private fun RequestNotes(request: TitleRequest) {
    val made = request.request
    val note = when {
        made != null && made.status == RequestStatus.DECLINED && made.reason.isNotBlank() -> stringResource(R.string.request_reason_line, made.reason)
        made != null -> null
        else -> request.why
    }
    note?.let { Text(it, style = Antresol.typography.caption, color = AntresolColors.LabelSecondary, modifier = Modifier.testTag("request-note")) }
    if (request.failed) Text(stringResource(R.string.request_ask_failed), style = Antresol.typography.caption, color = AntresolColors.Red)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = Antresol.typography.sectionTitle, modifier = Modifier.padding(start = ScreenPaddingH, end = ScreenPaddingH, top = SectionGap, bottom = 10.dp))
}

/** Space above each section (songs, chapters, seasons, shelves) under the header. */
private val SectionGap = 30.dp

/** Play, Shuffle and Favorite of an album, playlist or artist; Add to Playlist (albums) or Delete (playlists). */
@Composable
private fun MusicActions(
    music: MusicInfo,
    kind: String,
    focus: FocusMemory,
    viewModel: DetailViewModel,
    onNowPlaying: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .padding(top = 8.dp)
            .trapHorizontalFocus(),
    ) {
        if (music.tracks.isNotEmpty()) {
            PillButton(
                text = stringResource(R.string.action_play),
                onClick = { viewModel.playTracks(0, onStarted = onNowPlaying) },
                icon = AntresolIcons.Play,
                style = PillStyle.Primary,
                modifier = Modifier.remembersFocus(focus, PLAY_KEY),
            )
            PillButton(
                text = stringResource(R.string.action_shuffle),
                onClick = { viewModel.playTracks(0, shuffled = true, onStarted = onNowPlaying) },
                icon = TvIcons.Shuffle,
                modifier = Modifier.remembersFocus(focus, "action/shuffle"),
            )
        }
        if (music.canStar) {
            PillButton(
                text = stringResource(if (music.starred) TvR.string.music_in_favorites else TvR.string.music_favorite),
                onClick = viewModel::toggleStar,
                icon = if (music.starred) TvIcons.HeartFilled else TvIcons.Heart,
                modifier = Modifier.remembersFocus(focus, "action/star"),
            )
        }
        when (kind) {
            Kind.ALBUM -> PillButton(
                text = stringResource(R.string.playlist_add),
                onClick = onAddToPlaylist,
                icon = AntresolIcons.Plus,
                modifier = Modifier.remembersFocus(focus, PLAYLIST_KEY).testTag("album-add-to-playlist"),
            )
            Kind.PLAYLIST -> PillButton(
                text = stringResource(R.string.playlist_delete),
                onClick = onDelete,
                modifier = Modifier.remembersFocus(focus, PLAYLIST_KEY).testTag("playlist-delete"),
            )
        }
    }
    viewModel.addedTo?.let { name ->
        Text(stringResource(R.string.playlist_added, name), style = Antresol.typography.caption, color = AntresolColors.Green)
    }
}

/** Listen / Read / Want to Read of a book page; e-books explain that they are read elsewhere. */
@Composable
private fun BookActions(book: BookInfo, focus: FocusMemory, viewModel: DetailViewModel, actions: DetailActions) {
    val detail = book.detail
    if (book.isAudiobook && book.resumeMs > 0) {
        Text(
            remainingDuration((detail.durationMs - book.resumeMs).coerceAtLeast(0)),
            style = Antresol.typography.caption,
        )
    }
    if (detail.kind == Kind.COMIC_VOLUME && book.comic == null) {
        Text(stringResource(TvR.string.comic_no_pages), style = Antresol.typography.caption)
    }
    if (book.isEbook) {
        Text(
            stringResource(TvR.string.ebook_unavailable),
            style = Antresol.typography.caption,
            modifier = Modifier.widthIn(max = 560.dp),
        )
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .padding(top = 8.dp)
            .trapHorizontalFocus(),
    ) {
        if (book.isAudiobook) {
            PillButton(
                text = stringResource(if (book.resumeMs > 0) R.string.action_resume else R.string.action_listen),
                onClick = { viewModel.listen(onStarted = actions.nowPlaying) },
                icon = AntresolIcons.Play,
                style = PillStyle.Primary,
                modifier = Modifier.remembersFocus(focus, PLAY_KEY),
            )
            if (book.resumeMs > 0) {
                PillButton(
                    text = stringResource(TvR.string.audiobook_listen_from_start),
                    onClick = { viewModel.listen(fromStart = true, onStarted = actions.nowPlaying) },
                    icon = AntresolIcons.Restart,
                    modifier = Modifier.remembersFocus(focus, "action/restart"),
                )
            }
        }
        book.comic?.let { target ->
            PillButton(
                text = target.continuePage?.let { stringResource(TvR.string.comic_continue, it) } ?: stringResource(R.string.action_read),
                onClick = { actions.read(target.volumeId, false) },
                icon = TvIcons.Book,
                style = PillStyle.Primary,
                modifier = Modifier.remembersFocus(focus, PLAY_KEY),
            )
            if (target.continuePage != null) {
                PillButton(
                    text = stringResource(TvR.string.comic_read_from_start),
                    onClick = { actions.read(target.volumeId, true) },
                    icon = AntresolIcons.Restart,
                    modifier = Modifier.remembersFocus(focus, "action/read-start"),
                )
            }
        }
        if (detail.kind != Kind.COMIC_VOLUME) {
            PillButton(
                text = stringResource(if (book.want) TvR.string.book_in_want_to_read else TvR.string.book_want_to_read),
                onClick = viewModel::toggleWant,
                icon = if (book.want) AntresolIcons.Check else AntresolIcons.Plus,
                modifier = Modifier.remembersFocus(focus, WANT_KEY),
            )
        }
    }
}

/** The title the ways of this page act on: a movie or series with a TMDB id; null for anything else. */
private fun DetailModel.wayTarget(): WayTarget? {
    val video = video ?: return null
    val tmdbId = video.tmdbId?.takeIf { it > 0 } ?: return null
    if (card.kind != Kind.MOVIE && card.kind != Kind.SERIES) return null
    return WayTarget(card.kind, tmdbId, inLibrary = !video.outsideLibrary, title = card.title, poster = card.poster, backdrop = card.backdrop)
}

/** What the ways of the addons add to the actions of a title. */
private class WaysRowState(
    val watch: List<AddonWay>,
    /** The way «Play» runs: the one remembered for the title, else the first. */
    val defaultWay: AddonWay?,
    val keep: List<AddonWay>,
    val states: Map<String, app.antresol.core.model.WayState>,
    val busy: WayRun?,
    /** What «Play» starts («4K HDR · Dubbed»); null when nothing is known. */
    val detail: String?,
    /** «Play» was pressed and waits for the offers. */
    val waiting: Boolean,
    /** The stream offered beside a slow start while it is under way, what plays it and the arrow presses so far. */
    val instead: WayInstead?,
    val onInstead: () -> Unit,
    val moves: () -> Int,
    /** The button left while it had the focus. */
    val onInsteadGone: () -> Unit,
    val onPlay: (AddonWay) -> Unit,
    /** Opens the menu of the ways; the key is what focus returns to. */
    val onMenu: (String) -> Unit,
    val onChoose: (AddonWay, String) -> Unit,
    val onKeep: (AddonWay) -> Unit,
)

/** The panels the ways open: the menu of the ways to watch, a keep way's menu, and the choice step by step. */
@Composable
private fun WayPanels(
    panel: WaysPanel?,
    picker: app.antresol.core.ways.WayPicker?,
    states: Map<String, app.antresol.core.model.WayState>,
    defaultKey: String?,
    offers: BestOfferState,
    watchWays: List<AddonWay>,
    onPickOffer: (OfferRow, String) -> Unit,
    onPanel: (WaysPanel?) -> Unit,
    onRun: (AddonWay, Int?, Int?, String) -> Unit,
    onChoose: (AddonWay, Int?, Int?, String) -> Unit,
    onOpenEpisode: (GuideEpisode) -> Unit,
    onCancel: (AddonWay) -> Unit,
    onPickerChoose: (app.antresol.core.model.StepRow) -> Unit,
    onPickerBack: () -> Unit,
) {
    when (panel) {
        is WaysPanel.Offers -> OffersPanel(
            state = offers,
            onPick = { onPickOffer(it, panel.returnKey) },
            // One way: its own sheet at once; several: the ways, as without offers.
            onOther = {
                val only = watchWays.singleOrNull()
                if (only == null) {
                    onPanel(WaysPanel.Menu(watchWays, panel.returnKey))
                } else {
                    onChoose(only, null, null, panel.returnKey)
                    onPanel(null)
                }
            },
            onDismiss = { onPanel(null) },
        )
        is WaysPanel.Menu -> {
            val episode = panel.episode
            val ticked = panel.ways.defaultWay(defaultKey)
            WaysMenuPanel(
                ways = panel.ways,
                ticked = ticked,
                leading = listOfNotNull(
                    episode?.card?.let { MenuOption(stringResource(R.string.episode_open_page), selected = false) { onOpenEpisode(episode) } },
                ),
                onRun = { way -> onRun(way, episode?.season, episode?.number, panel.returnKey) },
                onChoose = { way -> onChoose(way, episode?.season, episode?.number, panel.returnKey) },
                onDismiss = { onPanel(null) },
            )
        }
        is WaysPanel.Keep -> KeepMenuPanel(panel.way, states[panel.way.key], onCancel = { onCancel(panel.way) }, onDismiss = { onPanel(null) })
        null -> Unit
    }
    picker?.let { WayStepPanel(it, onChoose = onPickerChoose, onBack = onPickerBack) }
}
