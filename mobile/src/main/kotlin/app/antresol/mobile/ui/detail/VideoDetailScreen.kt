package app.antresol.mobile.ui.detail

import android.net.Uri
import android.content.Intent
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.antresol.core.family.Family
import app.antresol.core.family.FamilyKind
import app.antresol.core.model.FamilyMember
import app.antresol.core.ways.WayInstead
import app.antresol.ui.userMessage
import app.antresol.ui.family.FamilyTexts
import app.antresol.core.model.AddonPlace
import app.antresol.core.family.OwnMarkStart
import app.antresol.core.family.OwnMarkReturn
import app.antresol.core.model.Card
import app.antresol.core.model.CastMember
import app.antresol.core.model.EpisodeCard
import app.antresol.core.model.FileInfo
import app.antresol.core.model.Kind
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Trailer
import app.antresol.core.model.KidAsk
import app.antresol.core.ways.offerSubject
import app.antresol.core.ways.defaultWay
import app.antresol.ui.ways.OfferTexts
import app.antresol.ui.ways.offersState
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayPlayback
import app.antresol.core.ways.wayOfAddon
import app.antresol.core.library.EpisodeState
import app.antresol.core.library.GuideEpisode
import app.antresol.core.library.GuideView
import app.antresol.core.library.SeasonKind
import app.antresol.mobile.R
import app.antresol.ui.LoadState
import app.antresol.mobile.ui.LocalBottomBarPadding
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.mobile.ui.components.ActionFlow
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.GlassIconButton
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.mobile.ui.components.LoadingView
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.mobile.ui.components.OpenedPoster
import app.antresol.mobile.ui.components.PageGutter
import app.antresol.mobile.ui.components.posterBounds
import app.antresol.mobile.ui.components.rememberOpenedPoster
import app.antresol.mobile.ui.components.PrimaryPillButton
import app.antresol.mobile.ui.components.RefreshBox
import app.antresol.mobile.ui.components.SectionTitle
import app.antresol.mobile.ui.components.SegmentedPills
import app.antresol.mobile.ui.components.TitleLogoSizes
import app.antresol.mobile.ui.components.focusClickable
import app.antresol.mobile.ui.components.pageListPadding
import app.antresol.mobile.ui.components.PageSideInsets
import app.antresol.ui.components.kindLabel
import app.antresol.ui.R as UiR
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ArtworkImage
import app.antresol.ui.components.BadgeRow
import app.antresol.ui.components.CastPhoto
import app.antresol.ui.components.EpisodeMarks
import app.antresol.ui.components.TitleArt
import app.antresol.ui.components.WatchedStyle
import app.antresol.ui.trailers.Trailers
import app.antresol.ui.trailers.trailerLabel
import app.antresol.mobile.player.TrailerPlayerActivity
import app.antresol.ui.components.ProgressBar
import app.antresol.ui.format.Durations
import app.antresol.ui.format.EpisodeLabels
import app.antresol.ui.format.episodeStateLabel
import app.antresol.ui.format.guideViewLabel
import app.antresol.ui.format.seasonLabel
import app.antresol.ui.format.TrackLabels
import app.antresol.ui.format.spokenDuration
import app.antresol.ui.playback.ResumeMode
import app.antresol.ui.components.wayIcon
import app.antresol.ui.requests.RequestStatusPill
import app.antresol.ui.requests.TitleRequest
import app.antresol.ui.ways.Attach
import app.antresol.ui.ways.busyState
import app.antresol.ui.ways.offerState
import app.antresol.ui.ways.pickerState
import app.antresol.ui.ways.statesState
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolGradients
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes
import coil.compose.AsyncImage
import java.util.Locale

/**
 * Movie, series, season and episode detail: tinted backdrop header with title and meta, the
 * Want to Watch and Watched toggles, overview, Up Next, a season picker with episode rows
 * (each with its own watched toggle), file details and cast.
 */
@Composable
fun VideoDetailScreen(
    viewModel: ItemDetailViewModel,
    onOpen: (Card) -> Unit,
    onBack: () -> Unit,
    onPlay: (itemId: Long, mode: ResumeMode) -> Unit,
    /** Plays what an addon's way answered with (see [WayPlayback]). */
    onPlayWay: (WayPlayback) -> Unit = {},
    /** The title page was opened for something the library has: show the library's own page instead. */
    onOpenLibraryItem: (Card) -> Unit = {},
    /** Plays from a page that shows a Family member's own mark: the player does not offer the mark again. */
    onPlayMarkShown: (itemId: Long, mode: ResumeMode) -> Unit = onPlay,
    /** A tap on a cast member opens their page in the browser; off for a kid, whose app keeps to itself. */
    peopleLinks: Boolean = false,
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        viewModel.ways?.resume()
        viewModel.bestOffer?.resume()
        onPauseOrDispose {
            viewModel.ways?.pause()
            viewModel.bestOffer?.pause()
        }
    }
    val snackbar = remember { SnackbarHostState() }
    NoticeSnackbar(viewModel.notice, snackbar, viewModel::consumeNotice)
    // The addons' ways of this title: attached when the page is read; what they answer reaches the player or a notice.
    val scope = rememberCoroutineScope()
    val notices = remember(scope, snackbar) { NoticeSnackbars(scope, snackbar) }
    // A refused own mark: the server's (or the addon's) own words, as iOS and the TV show them.
    val resources = LocalContext.current.resources
    val context = LocalContext.current
    val onPerson: ((Long) -> Unit)? = if (peopleLinks) {
        { id -> viewModel.openPerson(id) { url -> openOutside(context, url) } }
    } else {
        null
    }
    viewModel.refusal?.let { error ->
        LaunchedEffect(error) {
            viewModel.consumeRefusal()
            notices.show(error.userMessage(resources))
        }
    }
    val loaded = (viewModel.state as? LoadState.Ready)?.value
    viewModel.ways.Attach(loaded?.wayTarget, LocalContext.current.resources, onPlay = onPlayWay, onText = notices::show)
    // A kid's «Ask a Parent»: the request state of the title as the server said it with the page.
    val kidRequest = loaded?.title?.kidRequest
    LaunchedEffect(kidRequest) { viewModel.request?.load(kidRequest) }
    loaded?.libraryItemId?.let { libraryId ->
        LaunchedEffect(libraryId) { onOpenLibraryItem(Card(id = libraryId, kind = loaded.item.kind, title = loaded.item.title)) }
    }
    // The tile this page was opened from: its picture grows into the page's artwork, and back on Back.
    val poster = rememberOpenedPoster()
    RefreshBox(viewModel.refreshing, onRefresh = viewModel::pullToRefresh, Modifier.fillMaxSize().background(AntresolColors.Background)) {
        when (val state = viewModel.state) {
            LoadState.Loading -> DetailStateBox(onBack, art = poster?.let { { PosterLoadingArt(it) } }) { LoadingView() }
            is LoadState.Failed -> DetailStateBox(onBack) { ErrorView(state.error, onRetry = viewModel::reload) }
            is LoadState.Ready -> VideoDetailContent(state.value, viewModel, onOpen, onBack, onPlay, poster, onPlayMarkShown, onPerson)
        }
        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                // The page is not padded as a whole (its header goes edge to edge): keep clear of the cutout.
                .windowInsetsPadding(PageSideInsets)
                .padding(LocalBottomBarPadding.current),
        )
    }
}

@Composable
private fun VideoDetailContent(
    detail: VideoDetail,
    viewModel: ItemDetailViewModel,
    onOpen: (Card) -> Unit,
    onBack: () -> Unit,
    onPlay: (itemId: Long, mode: ResumeMode) -> Unit,
    poster: OpenedPoster?,
    onPlayMarkShown: (itemId: Long, mode: ResumeMode) -> Unit = onPlay,
    onPerson: ((Long) -> Unit)? = null,
) {
    val item = detail.item
    val urls = LocalMediaUrls.current
    val configuration = LocalConfiguration.current
    val bottom = LocalBottomBarPadding.current
    // «Семья»: where the other profiles are in this page's item; read when the page is shown and again when it is back in
    // front, since the player moves the places. A movie or show off the library has the others' places in the addons'
    // histories (by its TMDB id): each is a line of its own that continues from there.
    val familyKind = if (detail.outsideLibrary) null else FamilyKind.of(item.kind)
    val titleFamilyKind = detail.titleFamilyKind()
    if (familyKind != null) {
        LifecycleResumeEffect(item.id) {
            viewModel.family.load(item.id)
            onPauseOrDispose { }
        }
    } else if (titleFamilyKind != null) {
        val tmdbId = item.tmdbId ?: 0
        LifecycleResumeEffect(item.kind, tmdbId) {
            viewModel.family.loadTitle(item.kind, tmdbId)
            onPauseOrDispose { }
        }
    }
    var familySheet by remember { mutableStateOf(false) }
    val librarySeasons = item.seasons.filter { it.episodes.isNotEmpty() }
    // Every episode of the guide (or the library's when the server has none); recomputed after
    // each watched toggle, which changes the item.
    val guide = remember(detail) { detail.episodeGuide() }
    // «Вид» of an anime whose seasons TMDB lacks: the view this series was left in, kept on the device.
    val guideTmdbId = item.tmdbId?.takeIf { it > 0 && item.kind == Kind.SERIES }
    var guideViewKey by rememberSaveable(item.id, guideTmdbId) {
        mutableStateOf((guideTmdbId?.let { viewModel.episodeViews.get(Kind.SERIES, it) } ?: GuideView.Released).key)
    }
    val guideView = GuideView.of(guideViewKey)
    val seasons = guide.seasonsIn(guideView)
    // The season shown, by its id; kept as the viewer chose it while the page refreshes under it.
    var selectedSeason by rememberSaveable(item.id) { mutableStateOf(guide.seasonShown(guideView, null, item.next?.id)?.id) }
    val season = guide.seasonShown(guideView, selectedSeason, item.next?.id)
    val chooseView: (GuideView) -> Unit = { next ->
        if (next != guideView) {
            // The place stays on the same episode in the other grouping.
            selectedSeason = guide.seasonKeeping(season, next) ?: guide.seasonShown(next, null, item.next?.id)?.id
            guideViewKey = next.key
            guideTmdbId?.let { viewModel.episodeViews.set(Kind.SERIES, it, next) }
        }
    }
    // The addons' ways: the watch ways join Play (or are its first button), the keep ways are round buttons.
    val ways = viewModel.ways
    val offer = ways.offerState()
    val wayStates = ways.statesState()
    val wayBusy = ways.busyState()
    val picker = ways.pickerState()
    val wayTarget = detail.wayTarget
    var waysSheet by remember { mutableStateOf<WaysChoice?>(null) }
    var keepMenu by remember { mutableStateOf<AddonWay?>(null) }
    val runWay: (AddonWay, Int?, Int?, Boolean) -> Unit = { way, season, episode, choose ->
        wayTarget?.let { ways?.start(WayCall(way, it, season, episode), choose) }
    }
    // A way picked in the list of ways is the title's way from now on.
    val pickWay: (AddonWay, Int?, Int?) -> Unit = { way, season, episode ->
        wayTarget?.let { ways?.start(WayCall(way, it, season, episode), makeDefault = true) }
    }
    // A sheet opened for a run stays until the run answered (a player, a notice or the choice).
    LaunchedEffect(wayBusy, waysSheet?.started) {
        if (waysSheet?.started == true && ways?.busy?.value == null) waysSheet = null
    }
    val episodeWays: (GuideEpisode) -> List<AddonWay> = remember(offer, wayTarget) {
        { episode ->
            when {
                wayTarget == null || item.kind != Kind.SERIES || ways == null -> emptyList()
                episode.state == EpisodeState.Upcoming -> emptyList()
                else -> ways.forEpisode(inLibrary = episode.state == EpisodeState.Downloaded)
            }
        }
    }
    val watchWays = offer.watch
    // The way remembered for this title: the page and Home choose an addon's way by the same rule (`wayOfAddon`).
    val wayDefaultKey = ways?.defaultKey?.collectAsState()?.value
    // Nothing of the library plays: «Play» runs the way chosen for the title, else the first.
    val primaryWay = watchWays.defaultWay(wayDefaultKey).takeIf { detail.playTarget == null }
    // What can start a title off the library: asked while some way could run it.
    val bestOffer = viewModel.bestOffer
    val offers = bestOffer.offersState()
    val offerSubject = remember(wayTarget, guide, watchWays.isEmpty()) {
        if (watchWays.isEmpty()) null else offerSubject(wayTarget, guide)
    }
    LaunchedEffect(bestOffer, offerSubject) { bestOffer?.attach(offerSubject) }
    var offersSheet by remember { mutableStateOf(false) }
    val resources = LocalContext.current.resources
    // «Вернуться к своей отметке»: a Family member's own mark in the library item, or in an addon's history of a title off it.
    LaunchedEffect(wayTarget, offer) { if (detail.outsideLibrary) viewModel.loadAddonOwnMark(wayTarget) }
    val ownMark = detail.ownMark ?: viewModel.addonOwnMark.takeIf { detail.outsideLibrary }
    val onOwnMark: () -> Unit = {
        viewModel.returnToOwnMark { start ->
            when (start) {
                // The marks are back: the saved place is the own one, and it was chosen.
                is OwnMarkStart.Item -> onPlay(start.id, ResumeMode.Chosen)
                is OwnMarkStart.Series -> onPlay(start.id, ResumeMode.Chosen)
                // The addon's way, at once (quick): it goes on from the own place.
                is OwnMarkStart.Way -> watchWays.wayOfAddon(start.addonId, wayDefaultKey)?.let { runWay(it, null, null, false) }
            }
        }
    }
    // «Anna: 0:43 — continue from here»: the addon that has their place takes it as this profile's own (theirs is never
    // written), then its way plays the title on from there at once. The way is looked for first: without one nothing is taken.
    val continueTitleFrom: (FamilyMember) -> Unit = { member ->
        val way = watchWays.wayOfAddon(member.addonId, wayDefaultKey)
        if (way == null) {
            viewModel.showNotice(UiR.string.family_jump_failed)
        } else {
            viewModel.family.jump(member) { runWay(way, null, null, false) }
        }
    }
    val rowWays = WaysRowState(
        primary = primaryWay,
        showMore = watchWays.size > (if (primaryWay != null) 1 else 0) || offers.rows.isNotEmpty(),
        detail = OfferTexts.line(resources, offers.shown?.offer, offers.lacking, offers.searching).ifEmpty { null },
        waiting = offers.waiting,
        instead = offers.instead,
        onInstead = { bestOffer?.playInstead() },
        keep = offer.keep,
        states = wayStates,
        busy = wayBusy,
        onRun = { way ->
            val today = { runWay(way, null, null, false) }
            bestOffer?.press(today) ?: today()
        },
        onChoose = { way -> runWay(way, null, null, true) },
        onMore = { if (offers.rows.isEmpty()) waysSheet = WaysChoice(watchWays, null, null) else offersSheet = true },
        onKeep = { way ->
            val state = wayStates[way.key]
            if (state?.active == true && state.cancel) keepMenu = way else runWay(way, null, null, false)
        },
        onKeepChoose = { way -> runWay(way, null, null, true) },
    )
    // One trailer plays at once; several open the chooser.
    var trailerSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val trailers = viewModel.trailers
    val openTrailer: (Trailer) -> Unit = { trailer ->
        trailerSheet = false
        when (Trailers.howToPlay(trailer)) {
            Trailers.Mode.Player, Trailers.Mode.Embed ->
                TrailerPlayerActivity.start(context, trailer.play, trailer.key, trailerLabel(context.resources, trailer))
            Trailers.Mode.External -> if (!Trailers.open(context, trailer)) viewModel.showNotice(UiR.string.trailer_no_app)
        }
    }
    val onTrailer: () -> Unit = { if (trailers.size == 1) openTrailer(trailers.single()) else trailerSheet = true }
    if (trailerSheet) TrailerSheet(trailers, onDismiss = { trailerSheet = false }, onOpen = openTrailer)
    if (familySheet && familyKind != null) {
        FamilySheet(
            members = viewModel.family.members,
            kind = familyKind,
            chapters = emptyList(),
            // Their position becomes this profile's own, then the player starts from it (a next episode from its start).
            onJump = { member ->
                familySheet = false
                viewModel.family.jump(member) { place -> onPlay(place.itemId, if (place.next) ResumeMode.FromStart else ResumeMode.Resume) }
            },
            onDismiss = { familySheet = false },
        )
    }
    if (offersSheet) {
        OffersSheet(
            state = offers,
            onPick = { row ->
                offersSheet = false
                // Failing, and the next one too: the title's way, as without offers.
                bestOffer?.pick(row) { runWay(row.way, null, null, false) }
            },
            // One way: its own sheet at once; several: the ways, as without offers.
            onOther = {
                offersSheet = false
                val only = watchWays.singleOrNull()
                if (only == null) waysSheet = WaysChoice(watchWays, null, null) else runWay(only, null, null, true)
            },
            onDismiss = { offersSheet = false },
        )
    }
    waysSheet?.let { choice ->
        WaysSheet(
            ways = choice.ways,
            // Only the run for this very title or episode spins; another episode's does not.
            isBusy = { way -> wayBusy?.isFor(way, choice.season, choice.episode) == true },
            onRun = { way ->
                waysSheet = choice.copy(started = true)
                pickWay(way, choice.season, choice.episode)
            },
            onChoose = { way ->
                waysSheet = choice.copy(started = true)
                runWay(way, choice.season, choice.episode, true)
            },
            onDismiss = { waysSheet = null },
        )
    }
    keepMenu?.let { way ->
        KeepMenuSheet(way, wayStates[way.key], onCancel = { ways?.cancel(way) }, onDismiss = { keepMenu = null })
    }
    picker?.let { open ->
        WayStepSheet(open, onChoose = { row -> ways?.choose(row) }, onBack = { ways?.back() }, onDismiss = { ways?.dismiss() })
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageListPadding(bottom.calculateBottomPadding() + 24.dp),
    ) {
        item("header") {
            val artHeight = videoArtHeight(configuration)
            DetailHeader(
                tintUrl = urls?.image(item.poster.ifBlank { item.backdrop }),
                onBack = onBack,
                artwork = {
                    val art = urls?.image(item.backdrop.ifBlank { item.poster })
                    if (art != null) {
                        AsyncImage(
                            model = art,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.posterBounds(poster?.key, AntresolShapes.card).fillMaxWidth().height(artHeight + 60.dp).alpha(0.85f),
                        )
                    }
                    Box(Modifier.matchParentSize().background(AntresolGradients.heroFade))
                },
            ) {
                Spacer(Modifier.height(artHeight - 120.dp))
                val eyebrow = if (item.kind == Kind.EPISODE) item.subtitle else kindLabel(item.kind).orEmpty()
                val seriesId = item.seriesId?.takeIf { it > 0 && (item.kind == Kind.EPISODE || item.kind == Kind.SEASON) }
                if (seriesId != null) {
                    // Episodes and seasons lead back to their show (opened from search or Continue Watching).
                    val goToSeries = stringResource(R.string.detail_go_to_series)
                    Row(
                        modifier = Modifier
                            .clip(AntresolShapes.pill)
                            .focusClickable(AntresolShapes.pill) { onOpen(Card(id = seriesId, kind = Kind.SERIES, title = "")) }
                            .semantics { contentDescription = goToSeries }
                            .padding(vertical = 4.dp)
                            .testTag("detail-go-to-series"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(eyebrow.ifBlank { goToSeries }.uppercase(Locale.getDefault()), style = Antresol.typography.eyebrow)
                        Icon(AntresolIcons.ChevronRight, contentDescription = null, tint = AntresolColors.LabelSecondary, modifier = Modifier.size(16.dp))
                    }
                } else if (eyebrow.isNotBlank()) {
                    Text(eyebrow.uppercase(Locale.getDefault()), style = Antresol.typography.eyebrow)
                }
                // The title's logo when it has one (the server sends it only in the viewer's language), else its words.
                TitleArt(title = item.title, logoUrl = urls?.image(item.logo), box = TitleLogoSizes.page) {
                    Text(item.title, style = Antresol.typography.heroTitle, modifier = Modifier.testTag("detail-title"))
                }
                val runtime = item.runtime?.let { it * 60_000L } ?: item.files.firstOrNull()?.durationMs
                val meta = listOfNotNull(
                    item.year?.toString(),
                    runtime?.takeIf { it > 0 }?.let { spokenDuration(it) },
                    item.rating?.takeIf { it.isNotBlank() },
                    item.genres.takeIf { it.isNotEmpty() }?.take(3)?.joinToString(", "),
                ).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = Antresol.typography.caption)
                BadgeRow(item.badges, max = 4)
            }
        }
        if (detail.playTarget != null || primaryWay != null || rowWays.showMore || rowWays.keep.isNotEmpty() || ownMark != null) {
            item("play") {
                PlayRow(
                    detail.playTarget,
                    if (ownMark != null) onPlayMarkShown else onPlay,
                    // Nothing to play: the trailer takes a pill of its own in the actions below.
                    onTrailer = onTrailer.takeIf { trailers.isNotEmpty() && detail.playTarget != null },
                    ways = rowWays,
                    own = ownMark?.let {
                        OwnMarkRow(
                            mark = it,
                            family = it.family,
                            positionMs = detail.positionMs,
                            addonCurrent = viewModel.addonCurrent.takeIf { _ -> it.library == null },
                            busy = viewModel.returningToOwnMark,
                            onClick = onOwnMark,
                        )
                    },
                )
            }
        }
        // A kid's page of a title the library does not have: «Ask a Parent», then the state of the request.
        viewModel.request?.takeIf { detail.outsideLibrary && detail.title?.kidRequest != null }?.let { request ->
            item("request") {
                RequestBlock(request, onAsk = { viewModel.request?.ask(KidAsk(kind = item.kind, tmdbId = item.tmdbId ?: 0, title = item.title)) })
            }
        }
        // A title off the library has no watchlist, watched state or trailers: nothing to put in this row.
        if (!detail.outsideLibrary) item("actions") {
            // Each pill keeps its whole label on one line: one that does not fit beside the others goes below them.
            ActionFlow(modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 16.dp)) {
                val buttonModifier = if (configuration.screenWidthDp >= 600) Modifier else Modifier.grow()
                if (detail.canWatchlist) {
                    GlassPillButton(
                        text = stringResource(R.string.detail_watchlist),
                        icon = if (item.inWatchlist) MobileIcons.Check else MobileIcons.Plus,
                        onClick = viewModel::toggleWatchlist,
                        checked = item.inWatchlist,
                        modifier = buttonModifier.testTag("toggle-watchlist"),
                    )
                }
                if (item.kind != Kind.SERIES || librarySeasons.isNotEmpty()) {
                    GlassPillButton(
                        text = stringResource(UiR.string.detail_watched),
                        icon = if (detail.watched) MobileIcons.CheckCircle else MobileIcons.Circle,
                        onClick = viewModel::toggleWatched,
                        checked = detail.watched,
                        modifier = buttonModifier.testTag("toggle-watched"),
                    )
                }
                // Nothing to play: the trailer takes a pill here instead of the icon beside Play.
                if (detail.playTarget == null && trailers.isNotEmpty()) {
                    GlassPillButton(
                        text = stringResource(UiR.string.action_trailer),
                        icon = AntresolIcons.Trailer,
                        onClick = onTrailer,
                        modifier = buttonModifier.testTag("detail-trailer"),
                    )
                }
            }
        }
        // «Семья»: one quiet line under the buttons, only when somebody else has progress here.
        if (familyKind != null && viewModel.family.members.isNotEmpty()) {
            item("family") {
                FamilyLine(viewModel.family.members, familyKind, emptyList(), viewModel.family.failed, onClick = { familySheet = true })
            }
        }
        if (titleFamilyKind != null && viewModel.family.members.any(Family::continuesTitle)) {
            item("title-family") {
                TitleFamily(
                    members = viewModel.family.members,
                    kind = titleFamilyKind,
                    busy = viewModel.family.busy,
                    locked = wayBusy != null,
                    failed = viewModel.family.failed,
                    refusal = viewModel.family.refusal,
                    onContinue = continueTitleFrom,
                )
            }
        }
        if (item.overview.isNotBlank()) item("overview") { ExpandableText(item.overview) }
        item.next?.takeIf { item.kind == Kind.SERIES }?.let { next ->
            item("next") {
                SectionTitle(stringResource(R.string.detail_up_next), Modifier.padding(top = 12.dp))
                EpisodeRow(next, onOpen = { onOpen(next.toCard()) }, onPlay = { onPlay(next.id, ResumeMode.Ask) }, onToggleWatched = { viewModel.toggleEpisodeWatched(next) })
            }
        }
        if (season != null) {
            item("seasons") {
                Column(Modifier.padding(top = 16.dp)) {
                    SectionTitle(stringResource(if (seasons.size > 1) UiR.string.detail_seasons else R.string.detail_episodes))
                    if (guide.hasReleasedView) {
                        val viewName = stringResource(UiR.string.episode_view)
                        SegmentedPills(
                            options = GuideView.entries,
                            selected = guideView,
                            label = { guideViewLabel(it) },
                            onSelect = chooseView,
                            modifier = Modifier.padding(vertical = 4.dp).semantics { contentDescription = viewName }.testTag("episode-view"),
                        )
                    }
                    if (seasons.size > 1) {
                        SegmentedPills(
                            options = seasons,
                            selected = season,
                            label = { seasonLabel(it) },
                            onSelect = { selectedSeason = it.id },
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    val seasonId = season.libraryId
                    val libraryEpisodes = season.libraryEpisodes
                    if (seasonId != null && libraryEpisodes.isNotEmpty()) {
                        SeasonWatchedToggle(libraryEpisodes) { viewModel.toggleSeasonWatched(seasonId, libraryEpisodes) }
                    }
                }
            }
            items(season.episodes, key = { it.key }) { episode ->
                val card = episode.card
                val mark = episodeStateLabel(episode, guide.fromServer)
                val ofEpisode = episodeWays(episode)
                // an anime's own season numbers its episodes itself; the rest are TMDB's S/E
                val shownSeason = if (season.kind == SeasonKind.Anime) season.number else episode.season
                val chooseWay: (() -> Unit)? = if (ofEpisode.isEmpty()) null else {
                    { waysSheet = WaysChoice(ofEpisode, episode.season, episode.number) }
                }
                if (card != null && episode.isPlayable) {
                    EpisodeRow(
                        card,
                        onOpen = { onOpen(card.toCard()) },
                        onPlay = { onPlay(card.id, ResumeMode.Ask) },
                        onToggleWatched = { viewModel.toggleEpisodeWatched(card) },
                        code = shownSeason to episode.shownNumber,
                        tmdbNumber = episode.tmdbNumber,
                        mark = mark,
                        isNew = episode.isNew,
                        onLongClick = chooseWay,
                    )
                } else {
                    UnavailableEpisodeRow(
                        episode,
                        season = shownSeason,
                        mark = mark,
                        playable = ofEpisode.isNotEmpty(),
                        onClick = if (episode.state == EpisodeState.NotDownloaded) {
                            // The ways of an episode that is not in the library: a tap opens them, else it says why it does not play.
                            chooseWay ?: { viewModel.showNotice(UiR.string.episode_not_in_library) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        item.files.firstOrNull()?.let { file -> item("file") { FileDetails(file) } }
        if (item.cast.isNotEmpty()) item("cast") { CastRow(item.cast, onPerson) }
    }
}

@Composable
private fun SeasonWatchedToggle(episodes: List<EpisodeCard>, onToggle: () -> Unit) {
    val allWatched = episodes.all { it.watched }
    Text(
        text = stringResource(if (allWatched) R.string.detail_mark_season_unwatched else R.string.detail_mark_season_watched),
        style = Antresol.typography.bodyEmphasis.copy(color = AntresolColors.Accent),
        modifier = Modifier
            .padding(horizontal = PageGutter - 8.dp)
            .clip(AntresolShapes.pill)
            .focusClickable(AntresolShapes.pill, onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

/** «Ask a Parent» (white pill) or, once asked, the state of the request; under it why not, and what went wrong. */
@Composable
private fun RequestBlock(request: TitleRequest, onAsk: () -> Unit) {
    val made = request.request
    Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (made != null) {
            RequestStatusPill(made)
        } else {
            val wide = LocalConfiguration.current.screenWidthDp >= 600
            val label = stringResource(if (request.busy) UiR.string.request_asking else UiR.string.request_ask)
            if (request.canAsk) {
                PrimaryPillButton(
                    text = label,
                    icon = AntresolIcons.Send,
                    enabled = !request.busy,
                    onClick = onAsk,
                    modifier = (if (wide) Modifier.widthIn(min = 220.dp) else Modifier.fillMaxWidth()).testTag("request-ask"),
                )
            } else {
                // Above the profile's limit: the pill stays, greyed, with the server's reason beneath.
                GlassPillButton(
                    text = label,
                    icon = AntresolIcons.Send,
                    enabled = false,
                    onClick = {},
                    modifier = (if (wide) Modifier.widthIn(min = 220.dp) else Modifier.fillMaxWidth()).testTag("request-ask"),
                )
            }
            request.why?.let { Text(it, style = Antresol.typography.caption, modifier = Modifier.testTag("request-note")) }
            if (request.failed) Text(stringResource(UiR.string.request_ask_failed), style = Antresol.typography.caption.copy(color = AntresolColors.Red))
        }
    }
}

/** The white Play/Resume pill ("Resume S1 E3" for a series) and, when resuming, Play from Beginning. */
@Composable
private fun PlayRow(
    target: PlayTarget?,
    onPlay: (itemId: Long, mode: ResumeMode) -> Unit,
    onTrailer: (() -> Unit)? = null,
    ways: WaysRowState? = null,
    own: OwnMarkRow? = null,
) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val primary = ways?.primary
    val resources = LocalContext.current.resources
    // A Family member's place here is the Family's: the main button names it («Продолжить с 12:00 · Семья»).
    val family = own?.family
    Column(Modifier.fillMaxWidth().padding(start = PageGutter, end = PageGutter, top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The main button keeps its whole label on one line: when the buttons beside it do not fit, they go below it.
        ActionFlow(modifier = Modifier.fillMaxWidth(), firstAlone = true) {
            if (target != null) {
                val episode = target.episode
                val label = when {
                    episode != null && target.resume -> stringResource(UiR.string.detail_resume_episode, episode.seasonNo, episode.episodeNo)
                    episode != null -> stringResource(UiR.string.detail_play_episode, episode.seasonNo, episode.episodeNo)
                    target.resume -> stringResource(UiR.string.action_resume)
                    else -> stringResource(UiR.string.action_play)
                }
                PrimaryPillButton(
                    text = if (family == null || !target.resume) label else FamilyTexts.viaFamily(resources, family, if (episode != null) 0L else own?.positionMs ?: 0L, label),
                    icon = AntresolIcons.Play,
                    onClick = { onPlay(target.itemId, ResumeMode.Resume) },
                    modifier = (if (wide) Modifier.widthIn(min = 220.dp) else Modifier.grow()).testTag("detail-play"),
                )
                if (target.resume) {
                    GlassIconButton(
                        icon = AntresolIcons.Restart,
                        contentDescription = stringResource(UiR.string.action_play_from_start),
                        onClick = { onPlay(target.itemId, ResumeMode.FromStart) },
                        modifier = Modifier.size(50.dp).testTag("detail-play-from-start"),
                    )
                }
            } else if (primary != null && ways != null) {
                // Nothing of the library plays: the first way of the addons is the main button.
                // Only a run of this very button (the title itself) shows «Opening…»; one of an episode does not.
                val working = ways.waiting || ways.busy?.isFor(null, null) == true
                val current = own?.addonCurrent
                // With something known to start: «Play» and, under it, what it starts.
                val detail = ways.detail?.ifEmpty { null }.takeIf { family == null || current == null }
                val label = when {
                    ways.detail != null && (family == null || current == null) -> stringResource(UiR.string.action_play)
                    family == null || current == null -> primary.label
                    current.episode > 0 -> FamilyTexts.viaFamily(resources, family, 0L, stringResource(UiR.string.detail_resume_episode, current.season, current.episode))
                    else -> FamilyTexts.viaFamily(resources, family, current.positionMs, stringResource(UiR.string.action_resume))
                }
                PrimaryPillButton(
                    text = if (working) stringResource(UiR.string.way_busy) else label,
                    detail = detail,
                    icon = if (ways.detail != null) AntresolIcons.Play else wayIcon(primary.icon),
                    enabled = ways.busy == null,
                    onClick = { ways.onRun(primary) },
                    onLongClick = { ways.onChoose(primary) },
                    modifier = (if (wide) Modifier.widthIn(min = 220.dp) else Modifier.grow()).testTag("way-primary"),
                )
            }
            if (onTrailer != null) {
                GlassIconButton(
                    icon = AntresolIcons.Trailer,
                    contentDescription = stringResource(UiR.string.action_trailer),
                    onClick = onTrailer,
                    modifier = Modifier.size(50.dp).testTag("detail-trailer"),
                )
            }
            if (ways != null && ways.showMore) {
                GlassIconButton(
                    icon = AntresolIcons.ChevronDown,
                    contentDescription = stringResource(UiR.string.way_more),
                    onClick = ways.onMore,
                    modifier = Modifier.size(50.dp).testTag("ways-more"),
                )
            }
            ways?.keep?.forEach { way ->
                KeepWayButton(
                    way = way,
                    state = ways.states[way.key],
                    working = ways.busy?.isFor(way, null, null) == true,
                    onClick = { ways.onKeep(way) },
                    onLongClick = { ways.onKeepChoose(way) },
                )
            }
        }
        ways?.instead?.let { InsteadButton(it, ways.onInstead, if (wide) Modifier.widthIn(min = 220.dp) else Modifier.fillMaxWidth()) }
        if (own != null) {
            GlassPillButton(
                text = if (own.busy) stringResource(UiR.string.way_busy) else FamilyTexts.backToMyMark(resources, own.mark.place),
                icon = AntresolIcons.Recall,
                enabled = !own.busy,
                onClick = own.onClick,
                modifier = (if (wide) Modifier.widthIn(min = 220.dp) else Modifier.fillMaxWidth()).testTag("detail-own-mark"),
            )
        }
        // What a keep way says about itself («Saved 40%», and «Saved» once it is done), in the server's words.
        ways?.keep?.forEach { way ->
            ways.states[way.key]?.text?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Antresol.typography.caption, modifier = Modifier.testTag("way-keep-text-${way.id}"))
            }
        }
    }
}

/**
 * «Вернуться к своей отметке» under the play row: a Family member's own [mark], and what the main button says of the Family's
 * place ([family]'s, at [positionMs] of a movie, or [addonCurrent] in an addon's title off the library).
 */
private class OwnMarkRow(
    val mark: OwnMarkReturn,
    val family: String?,
    val positionMs: Long,
    val addonCurrent: AddonPlace?,
    val busy: Boolean,
    val onClick: () -> Unit,
)

/** What the ways of the addons add to the play row of a title. */
private class WaysRowState(
    /** The first watch way, as the main button when nothing of the library plays. */
    val primary: AddonWay?,
    /** There are watch ways to list under «more ways». */
    val showMore: Boolean,
    val keep: List<AddonWay>,
    val states: Map<String, app.antresol.core.model.WayState>,
    val busy: app.antresol.core.model.WayRun?,
    /** What «Play» starts («4K HDR · Dubbed», "" when nothing of it is known); null without an offer. */
    val detail: String?,
    /** «Play» was pressed and waits for the offers. */
    val waiting: Boolean,
    /** The stream offered beside a slow start while it is under way. */
    val instead: WayInstead?,
    val onInstead: () -> Unit,
    val onRun: (AddonWay) -> Unit,
    val onChoose: (AddonWay) -> Unit,
    val onMore: () -> Unit,
    val onKeep: (AddonWay) -> Unit,
    val onKeepChoose: (AddonWay) -> Unit,
)

/** The ways a sheet lists, for the title ([season] and [episode] null) or for one episode of it. */
private data class WaysChoice(val ways: List<AddonWay>, val season: Int?, val episode: Int?, val started: Boolean = false)

/**
 * An episode: still with progress (tap to play), "S1 · E2", title, length and overview (tap for
 * the episode page), and a watched toggle. [code] is the season and number to show (the episode's
 * own by default), [mark] the guide's «Скачана».
 */
@Composable
private fun EpisodeRow(
    episode: EpisodeCard,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit,
    code: Pair<Int, Int> = episode.seasonNo to episode.episodeNo,
    /** The released view: TMDB's own episode number, small beside the one in [code], when they differ. */
    tmdbNumber: Int? = null,
    mark: String? = null,
    isNew: Boolean = false,
    /** The ways of the addons for this episode, by a long press. */
    onLongClick: (() -> Unit)? = null,
) {
    val urls = LocalMediaUrls.current
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val toggleLabel = stringResource(if (episode.watched) UiR.string.action_mark_unwatched else UiR.string.action_mark_watched)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusClickable(AntresolShapes.control, onLongClick = onLongClick, onClick = onOpen)
            .padding(horizontal = PageGutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(
            // The episode's own still or a frame of it; the series backdrop only when the server has neither.
            url = urls?.image(episode.wideImage),
            fallbackUrl = urls?.image(episode.wideFallback),
            title = episode.title,
            shape = AntresolShapes.smallCard,
            modifier = Modifier
                .width(if (wide) 200.dp else 136.dp)
                .aspectRatio(AntresolMotion.BACKDROP_ASPECT)
                .clip(AntresolShapes.smallCard)
                .focusClickable(AntresolShapes.smallCard, onClick = onPlay)
                .alpha(WatchedStyle.artworkAlpha(episode.watched))
                .testTag("episode-play-${episode.id}"),
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
                    .background(AntresolColors.Glass.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AntresolIcons.Play, contentDescription = stringResource(UiR.string.action_play), tint = AntresolColors.Label, modifier = Modifier.size(16.dp))
            }
            if (episode.progress > 0.0 && !episode.watched) {
                ProgressBar(episode.progress.toFloat(), Modifier.align(Alignment.BottomCenter).padding(8.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            EpisodeCode(code.first, code.second, tmdbNumber)
            Text(episode.title, style = Antresol.typography.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            episode.durationMs?.takeIf { it > 0 }?.let { Text(spokenDuration(it), style = Antresol.typography.caption) }
            EpisodeMarks(isNew = isNew, state = mark, modifier = Modifier.padding(top = 2.dp))
            episode.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Antresol.typography.caption, maxLines = if (wide) 3 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .focusClickable(CircleShape, role = Role.Checkbox, onClick = onToggleWatched)
                .semantics { contentDescription = toggleLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (episode.watched) MobileIcons.CheckCircle else MobileIcons.Circle,
                contentDescription = null,
                tint = if (episode.watched) AntresolColors.Accent else AntresolColors.LabelTertiary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** "S1 · E2" over an episode's title; in the released view TMDB's own number follows, small and secondary ("S3 · E5 · 53"). */
@Composable
private fun EpisodeCode(season: Int, number: Int, tmdbNumber: Int?) {
    val code = stringResource(R.string.detail_episode_code, season, number)
    Text(
        text = buildAnnotatedString {
            append(code)
            if (tmdbNumber != null) withStyle(SpanStyle(color = AntresolColors.LabelTertiary, fontWeight = FontWeight.Normal)) { append(" · $tmdbNumber") }
        },
        style = Antresol.typography.eyebrow,
    )
}

/**
 * An episode the library does not have: the same row as [EpisodeRow] without the still, Play and
 * watched toggle, dimmed (not downloaded) or greyed (not aired yet, [onClick] null), with its mark.
 * A not downloaded one an addon's way plays ([playable]) is not dimmed.
 */
@Composable
private fun UnavailableEpisodeRow(episode: GuideEpisode, season: Int, mark: String?, playable: Boolean, onClick: (() -> Unit)?) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val tag = if (episode.state == EpisodeState.Upcoming) "episode-upcoming" else "episode-missing"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.focusClickable(AntresolShapes.control, onClick = onClick) else Modifier)
            .padding(horizontal = PageGutter, vertical = 8.dp)
            .alpha(EpisodeLabels.alpha(episode.state, playable))
            .testTag("$tag-${episode.season}-${episode.number}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(
            url = null,
            title = episode.title,
            shape = AntresolShapes.smallCard,
            modifier = Modifier
                .width(if (wide) 200.dp else 136.dp)
                .aspectRatio(AntresolMotion.BACKDROP_ASPECT),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            EpisodeCode(season, episode.shownNumber, episode.tmdbNumber)
            Text(
                episode.title.ifBlank { stringResource(UiR.string.detail_episode_number, episode.shownNumber) },
                style = Antresol.typography.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            EpisodeMarks(isNew = episode.isNew, state = mark, modifier = Modifier.padding(top = 2.dp))
        }
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (episode.watched) {
                Icon(
                    imageVector = MobileIcons.CheckCircle,
                    contentDescription = stringResource(UiR.string.detail_watched),
                    tint = AntresolColors.Accent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/** Resolution, audio and subtitle tracks of the first file. */
@Composable
private fun FileDetails(file: FileInfo) {
    val resources = LocalContext.current.resources
    Column(Modifier.padding(top = 20.dp)) {
        SectionTitle(stringResource(R.string.detail_about))
        InfoLine(stringResource(R.string.detail_file), listOfNotNull(file.resolution, file.durationMs?.let(Durations::clock)).joinToString(" · ").ifBlank { file.name })
        if (file.audio.isNotEmpty()) {
            InfoLine(stringResource(UiR.string.detail_audio), file.audio.joinToString("\n") { TrackLabels.audio(resources, it) })
        }
        if (file.subs.isNotEmpty()) {
            InfoLine(stringResource(UiR.string.detail_subtitles), file.subs.joinToString("\n") { TrackLabels.subtitle(resources, it) })
        }
    }
}

@Composable
private fun CastRow(cast: List<CastMember>, onPerson: ((Long) -> Unit)?) {
    val urls = LocalMediaUrls.current
    Column(Modifier.padding(top = 20.dp)) {
        SectionTitle(stringResource(UiR.string.detail_cast))
        LazyRow(
            contentPadding = PaddingValues(horizontal = PageGutter),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // The same person can be listed twice: the position keeps keys unique.
            itemsIndexed(cast, key = { index, member -> "$index-${member.name}" }) { _, member ->
                val id = member.id
                val opens = if (id != null && onPerson != null) {
                    Modifier.clip(AntresolShapes.card).focusClickable(AntresolShapes.card) { onPerson(id) }
                } else {
                    Modifier
                }
                Column(Modifier.width(84.dp).then(opens), horizontalAlignment = Alignment.CenterHorizontally) {
                    CastPhoto(member, urls?.image(member.photo), size = 64.dp)
                    Text(member.name, style = Antresol.typography.caption.copy(color = AntresolColors.Label), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    member.character?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * What «Семья» is on the page of a title off the library: a movie or show by its TMDB id (the addons' histories); null on a
 * library page (its own family line), or when the library has the title after all (its own page replaces this one).
 */
internal fun VideoDetail.titleFamilyKind(): FamilyKind? = when {
    !outsideLibrary || libraryItemId != null || (item.tmdbId ?: 0) <= 0 -> null
    item.kind == Kind.MOVIE -> FamilyKind.Movie
    item.kind == Kind.SERIES -> FamilyKind.Series
    else -> null
}

/** A person's page in the phone's browser; nothing happens when there is none, or for an address that is no web page. */
private fun openOutside(context: Context, url: String) {
    val address = Uri.parse(url)
    if (address.scheme != "https" && address.scheme != "http") return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, address).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
