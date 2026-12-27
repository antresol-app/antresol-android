package app.antresol.tv.ui.player

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.antresol.core.channels.liveAudioEntries
import app.antresol.tv.ui.components.announces
import app.antresol.ui.channels.ChannelLogo
import app.antresol.ui.channels.channelNumberWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.testTag
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.tv.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import app.antresol.tv.ui.channels.PanelAction
import app.antresol.tv.ui.channels.KeyPanel
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.channels.programmeArt
import app.antresol.ui.channels.ProgrammeStill
import app.antresol.ui.playback.liveQualityMenu
import app.antresol.ui.playback.playbackPathText
import app.antresol.tv.ui.channels.filterTitle
import app.antresol.tv.ui.channels.LiveProgressBar
import app.antresol.tv.ui.channels.KeyHint
import app.antresol.tv.ui.channels.FavoriteMark
import app.antresol.tv.ui.LocalMediaUrls
import app.antresol.core.channels.ChannelFilter
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.Text
import app.antresol.core.channels.Channels
import app.antresol.core.channels.ChannelDigits
import app.antresol.core.channels.LiveStream
import app.antresol.core.channels.MiniGuide
import app.antresol.core.model.Channel
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.ui.R
import app.antresol.ui.channels.LiveBadge
import app.antresol.ui.channels.programClock
import app.antresol.ui.channels.rememberNowMs
import app.antresol.ui.components.ProgressBar
import app.antresol.ui.playback.LiveMediaSession
import app.antresol.ui.playback.LivePlayerViewModel
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay

private const val BANNER_HIDE_MS = 5_000L

/** The centre play/pause after a play/pause key: shown this long (it stays while paused). */
private const val CENTER_HIDE_MS = app.antresol.core.channels.LiveEdge.CONTROLS_HIDE_MS
private const val ACTIONS_HIDE_MS = 8_000L
private const val PANEL_HIDE_MS = 15_000L

/** Width of the channel list panel on the left (TiviMate). */
private val GuidePanelWidth = 380.dp

/** Why the banner is up: a channel switch ([Zap], info only), or OK ([Actions]: info with its buttons). */
private enum class Banner { Hidden, Zap, Actions }

/** What is open over the picture besides the banner. */
private enum class Panel { None, Channels, Categories, Audio, Subtitles, Quality }

/** A button of the banner. */
private enum class LiveAction { PlayPause, GoLive, Favorite, Previous, Audio, Subtitles, Quality, Channels }

/**
 * A channel live, full screen (Android TV Live Channels / TiviMate). Up/Down (and Channel+/−, Page
 * Up/Down) switch to the next/previous channel of the list the player was opened from, by number,
 * wrapping; the previous channel's last frame holds, dimmed, until the new one draws. The info bar
 * (number · name, the programme's still, title and progress, what is next) slides in on every
 * switch and fades after 5 s. OK opens the channel list on the left at the channel on (TiviMate;
 * Left too). Right or Menu shows the banner's buttons (favourite, audio, subtitles, channel list;
 * Left/Right pick, OK runs). Back closes a panel, then the bar, then leaves. The screen handles the
 * remote itself (no focus moves between overlays). Live may be paused: the remote's play/pause key
 * (or the banner's first button) pauses and resumes, and OK resumes a paused channel; the centre
 * play/pause shows on the picture for a few seconds after the key and stays while paused. A resume
 * continues from the stopped picture while the stream holds it, else at the live edge; more than
 * 10 s behind the edge «В эфир» replaces «Прямой эфир» in the banner and its button (or ⏩) jumps
 * back. No seeking otherwise, nothing sent to the server.
 *
 * Holding OK brings up the banner's buttons too; the remote's Last Channel key (and the banner's
 * «Предыдущий канал») goes back to the channel watched before, Info shows the banner, Guide opens
 * the full guide ([onGuide]). The banner's quiet line tells how the stream arrives («Напрямую ·
 * host» / «Через Antresol»), its format, codecs and source.
 */
@Composable
fun LivePlayerScreen(viewModel: LivePlayerViewModel, onGuide: () -> Unit = {}) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForeground() }
    val context = LocalContext.current
    DisposableEffect(viewModel) {
        val session = LiveMediaSession.build(context, viewModel.player)
        onDispose { session.release() }
    }
    val state = viewModel.state
    val stream = state.stream
    val failed = stream is LiveStream.Failed
    var banner by remember { mutableStateOf(Banner.Zap) }
    var panel by remember { mutableStateOf(Panel.None) }
    var actionIndex by remember { mutableIntStateOf(0) }
    var panelIndex by remember { mutableIntStateOf(0) }
    var interactions by remember { mutableIntStateOf(0) }
    // The last key was a repeat: the lists jump to the selection instead of animating after it.
    var keyHeld by remember { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { rootFocus.tryRequestFocus() }

    val actions = buildList {
        add(LiveAction.PlayPause)
        if (viewModel.behindLive) add(LiveAction.GoLive)
        add(LiveAction.Favorite)
        if (state.previousChannelId != null) add(LiveAction.Previous)
        if (viewModel.audioOptions.isNotEmpty()) add(LiveAction.Audio)
        if (viewModel.subtitleOptions.isNotEmpty()) add(LiveAction.Subtitles)
        if (viewModel.qualityOptions.isNotEmpty()) add(LiveAction.Quality)
        if (state.listed.size > 1) add(LiveAction.Channels)
    }
    // «Качество»: the film player's menu content (labels, choices), drawn as this player's key panel
    val quality = liveQualityMenu(viewModel)
    val guide = viewModel.miniGuide
    val selection = viewModel.trackSelection
    // a cleaned voice is not a row: «Очищенный перевод» last (core liveAudioEntries)
    val audioEntries = liveAudioEntries(viewModel.audioOptions, viewModel.trackSelection.audio?.name)
    val subtitles = viewModel.subtitleOptions
    // TiviMate's group column: Favourites, All, then the categories (adult ones last, core Channels.categoryList).
    // Remembered: every channel is read, and the root recomposes on each metadata tick and key.
    val categories = remember(state.channels, state.categories) { Channels.filterOptions(state.channels, state.categories.ifEmpty { null }) }
    // The remote's digits: «23_» and the switch 1.5 s after the last one, or at once on OK.
    var typed by remember { mutableStateOf("") }
    var noChannel by remember { mutableStateOf<Int?>(null) }
    // OK held: the repeat opened the buttons, its release does nothing more.
    var longOk by remember { mutableStateOf(false) }

    // Each key starts the wait again. [interactions] is read inside the effects, not in composition: a key does not
    // recompose the screen.
    LaunchedEffect(banner, viewModel.isPlaying, state.channelId, panel) {
        if (banner != Banner.Hidden && viewModel.isPlaying && panel == Panel.None) {
            snapshotFlow { interactions }.collectLatest {
                delay(if (banner == Banner.Actions) ACTIONS_HIDE_MS else BANNER_HIDE_MS)
                banner = Banner.Hidden
            }
        }
    }
    LaunchedEffect(panel) {
        if (panel != Panel.None) {
            snapshotFlow { interactions }.collectLatest {
                delay(PANEL_HIDE_MS)
                panel = Panel.None
            }
        }
    }
    // The centre play/pause: a few seconds after the key, always while paused.
    var centerFlash by remember { mutableIntStateOf(0) }
    var centerUp by remember { mutableStateOf(false) }
    LaunchedEffect(centerFlash) {
        if (centerFlash > 0) {
            centerUp = true
            delay(CENTER_HIDE_MS)
            centerUp = false
        }
    }
    fun togglePause() {
        viewModel.togglePause()
        centerFlash++
        if (banner == Banner.Hidden) banner = Banner.Zap
    }
    fun goLive() {
        viewModel.goLive()
        if (banner == Banner.Hidden) banner = Banner.Zap
    }
    BackHandler(enabled = panel != Panel.None) { panel = Panel.None }
    BackHandler(enabled = panel == Panel.None && banner != Banner.Hidden && viewModel.isPlaying) { banner = Banner.Hidden }

    fun commitDigits() {
        val number = ChannelDigits.number(typed)
        typed = ""
        if (number == null) return
        if (viewModel.tuneNumber(number)) {
            if (panel == Panel.Channels || panel == Panel.Categories) panel = Panel.None
            if (banner != Banner.Actions) banner = Banner.Zap
        } else {
            noChannel = number
        }
    }
    LaunchedEffect(typed) {
        if (typed.isNotEmpty()) {
            delay(ChannelDigits.COMMIT_MS)
            commitDigits()
        }
    }
    LaunchedEffect(noChannel) {
        if (noChannel != null) {
            delay(NO_CHANNEL_MS)
            noChannel = null
        }
    }

    fun zap(step: Int) {
        if (viewModel.zap(step)) {
            if (panel == Panel.Channels) panel = Panel.None
            if (banner != Banner.Actions) banner = Banner.Zap
        }
    }

    fun openPanel(next: Panel) {
        panel = next
        panelIndex = when (next) {
            Panel.Channels -> guide.currentIndex
            Panel.Categories -> categories.indexOfFirst { it.filter == state.filter }.coerceAtLeast(0)
            Panel.Audio -> audioEntries.indexOfFirst { it.checked && !it.isToggle }.coerceAtLeast(0)
            Panel.Subtitles -> subtitles.indexOfFirst { it.name == selection.subtitles?.name } + 1
            Panel.Quality -> quality?.options?.indexOfFirst { it.selected }?.coerceAtLeast(0) ?: 0
            Panel.None -> 0
        }
        if (next == Panel.Channels) banner = Banner.Hidden
    }

    fun runAction(action: LiveAction) {
        when (action) {
            LiveAction.PlayPause -> togglePause()
            LiveAction.GoLive -> {
                goLive()
                actionIndex = 0
            }
            LiveAction.Favorite -> viewModel.toggleFavorite()
            LiveAction.Previous -> if (viewModel.tunePrevious()) {
                banner = Banner.Zap
                actionIndex = 0
            }
            LiveAction.Audio -> openPanel(Panel.Audio)
            LiveAction.Subtitles -> openPanel(Panel.Subtitles)
            LiveAction.Quality -> openPanel(Panel.Quality)
            LiveAction.Channels -> openPanel(Panel.Channels)
        }
    }

    fun panelSize(): Int = when (panel) {
        Panel.Channels -> guide.channels.size
        Panel.Categories -> categories.size
        Panel.Audio -> audioEntries.size
        Panel.Subtitles -> subtitles.size + 1
        Panel.Quality -> quality?.options?.size ?: 0
        Panel.None -> 0
    }

    fun runPanel() {
        when (panel) {
            Panel.Channels -> guide.channels.getOrNull(panelIndex)?.let { channel ->
                viewModel.tune(channel.id)
                banner = Banner.Zap
            }
            Panel.Categories -> {
                categories.getOrNull(panelIndex)?.let { option ->
                    viewModel.setFilter(option.filter)
                    val next = Channels.miniGuide(Channels.filter(state.channels, option.filter, state.categories), state.channelId)
                    // Back to the channels of the category picked, on the channel on (or its first).
                    panel = Panel.Channels
                    panelIndex = next.currentIndex
                }
                return
            }
            Panel.Audio -> audioEntries.getOrNull(panelIndex)?.let { viewModel.selectAudio(it.plays) }
            Panel.Subtitles -> viewModel.selectSubtitles(subtitles.getOrNull(panelIndex - 1))
            Panel.Quality -> quality?.options?.getOrNull(panelIndex)?.onSelect?.invoke()
            Panel.None -> Unit
        }
        panel = Panel.None
    }

    val onKey: (KeyEvent) -> Boolean = handler@{ event ->
        val down = event.type == KeyEventType.KeyDown
        val up = event.type == KeyEventType.KeyUp
        if (down) {
            interactions++
            keyHeld = event.nativeKeyEvent.repeatCount > 0
        }
        if (event.key == Key.Back) return@handler false
        ChannelDigits.digitOf(event.nativeKeyEvent.keyCode)?.let { digit ->
            if (down) {
                typed = ChannelDigits.add(typed, digit)
                noChannel = null
            }
            return@handler true
        }
        if (typed.isNotEmpty() && event.key in CenterKeys) {
            if (up) commitDigits()
            return@handler true
        }
        // OK held (the key repeats): the banner's buttons, as Right; the release is used up.
        if (event.key in CenterKeys) {
            if (down && event.nativeKeyEvent.repeatCount > 0) {
                if (!longOk) {
                    longOk = true
                    if (panel == Panel.None && !failed && banner != Banner.Actions) {
                        banner = Banner.Actions
                        actionIndex = 0
                    }
                }
                return@handler true
            }
            if (up && longOk) {
                longOk = false
                return@handler true
            }
        }
        // The remote's Last Channel, Info and Guide keys, wherever the focus is.
        when (event.key) {
            Key.LastChannel -> {
                if (down && viewModel.tunePrevious()) {
                    if (panel == Panel.Channels || panel == Panel.Categories) panel = Panel.None
                    if (banner != Banner.Actions) banner = Banner.Zap
                }
                return@handler true
            }
            Key.Info -> {
                if (down) {
                    panel = Panel.None
                    banner = if (banner == Banner.Hidden) Banner.Zap else Banner.Hidden
                }
                return@handler true
            }
            Key.Guide -> {
                if (up) onGuide()
                return@handler true
            }
        }
        val channelStep = when (event.key) {
            Key.ChannelUp, Key.PageUp, Key.MediaNext -> 1
            Key.ChannelDown, Key.PageDown, Key.MediaPrevious -> -1
            else -> 0
        }
        if (channelStep != 0) {
            if (down) zap(channelStep)
            return@handler true
        }
        // The remote's play/pause keys, and ⏩ back to the live edge, wherever the focus is.
        when (event.key) {
            Key.MediaPlayPause -> { if (down) togglePause(); return@handler true }
            Key.MediaPlay -> { if (down && viewModel.paused) togglePause(); return@handler true }
            Key.MediaPause -> { if (down && !viewModel.paused) togglePause(); return@handler true }
            Key.MediaFastForward, Key.MediaSkipForward -> { if (down && viewModel.behindLive) goLive(); return@handler true }
        }
        if (panel != Panel.None) {
            when (event.key) {
                Key.DirectionUp -> if (down) panelIndex = (panelIndex - 1).coerceAtLeast(0)
                Key.DirectionDown -> if (down) panelIndex = (panelIndex + 1).coerceAtMost(panelSize() - 1)
                Key.DirectionRight -> if (down) {
                    when (panel) {
                        Panel.Channels -> panel = Panel.None
                        // Right from the categories: back to the channels as they were.
                        Panel.Categories -> openPanel(Panel.Channels)
                        else -> Unit
                    }
                }
                // Left from the channels: the category column beside them (TiviMate).
                Key.DirectionLeft -> if (down) {
                    when (panel) {
                        Panel.Channels -> if (categories.size > 2) openPanel(Panel.Categories)
                        Panel.Categories -> Unit
                        else -> panel = Panel.None
                    }
                }
                in CenterKeys -> if (up) runPanel()
            }
            return@handler true
        }
        if (failed) {
            // A channel that cannot be shown still zaps with Up/Down, as a working one does.
            when (event.key) {
                Key.DirectionUp -> if (down) zap(1)
                Key.DirectionDown -> if (down) zap(-1)
                in CenterKeys -> if (up) viewModel.retry()
            }
            return@handler true
        }
        when (event.key) {
            Key.DirectionUp -> if (down) zap(1)
            Key.DirectionDown -> if (down) zap(-1)
            Key.DirectionLeft -> if (down) {
                if (banner == Banner.Actions) actionIndex = (actionIndex - 1).coerceAtLeast(0) else openPanel(Panel.Channels)
            }
            // Right (or Menu) brings up the banner's buttons; Right moves through them.
            Key.DirectionRight -> if (down) {
                if (banner == Banner.Actions) {
                    actionIndex = (actionIndex + 1).coerceAtMost(actions.size - 1)
                } else {
                    banner = Banner.Actions
                    actionIndex = 0
                }
            }
            Key.Menu -> if (down) {
                banner = Banner.Actions
                actionIndex = 0
            }
            // OK, as in TiviMate: the channel list; with the buttons up, the selected button; on a paused
            // channel it plays again (the centre button is what OK presses then).
            in CenterKeys -> if (up) {
                when {
                    banner == Banner.Actions -> actions.getOrNull(actionIndex)?.let(::runAction)
                    viewModel.paused -> togglePause()
                    else -> openPanel(Panel.Channels)
                }
            }
            else -> if (down && banner == Banner.Hidden) banner = Banner.Zap
        }
        true
    }

    val bannerShown = panel != Panel.Channels && (banner != Banner.Hidden || !viewModel.isPlaying)
    val holding = viewModel.awaitingPicture && viewModel.hasPicture
    // A channel that could not be opened never shows the previous channel's frame behind its message.
    val failedHere = viewModel.awaitingPicture && viewModel.state.stream is LiveStream.Failed
    val scrim by animateFloatAsState(
        when {
            failedHere -> 1f
            holding -> 0.45f
            else -> 0f
        },
        tween(AntresolMotion.MEDIUM_MS),
        label = "held-frame",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(AntresolColors.Letterbox)
            .onPreviewKeyEvent(onKey)
            .focusRequester(rootFocus)
            .focusable(),
    ) {
        VideoSurface(viewModel.player, keepLastFrame = true)
        // The previous channel's last frame, dimmed while the new one starts.
        Box(
            Modifier
                .fillMaxSize()
                .alpha(scrim)
                .background(AntresolColors.Letterbox),
        )
        AnimatedVisibility(
            visible = bannerShown,
            enter = slideInVertically(tween(AntresolMotion.MEDIUM_MS)) { it / 3 } + fadeIn(tween(AntresolMotion.MEDIUM_MS)),
            exit = slideOutVertically(tween(AntresolMotion.MEDIUM_MS)) { it / 4 } + fadeOut(tween(AntresolMotion.MEDIUM_MS)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ChannelBanner(viewModel, actions = if (banner == Banner.Actions && panel == Panel.None) actions else emptyList(), selected = actionIndex)
        }
        AnimatedVisibility(
            visible = panel == Panel.Categories,
            enter = slideInHorizontally(tween(AntresolMotion.MEDIUM_MS)) { -it } + fadeIn(tween(AntresolMotion.MEDIUM_MS)),
            exit = fadeOut(tween(AntresolMotion.MEDIUM_MS)),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            val highlighted = categories.getOrNull(panelIndex)?.filter ?: state.filter
            CategoryColumn(
                options = categories.map { option ->
                    CategoryEntry(
                        label = (option.filter as? ChannelFilter.Category)?.let { option.label?.takeIf(String::isNotBlank) } ?: filterTitle(option.filter, state.categories),
                        count = option.count,
                        current = option.filter == state.filter,
                    )
                },
                selected = panelIndex,
                held = { keyHeld },
            ) {
                val highlightedGuide = remember(state.channels, highlighted, state.categories, state.channelId) {
                    Channels.miniGuide(Channels.filter(state.channels, highlighted, state.categories), state.channelId)
                }
                ChannelListPanel(
                    guide = highlightedGuide,
                    title = filterTitle(highlighted, state.categories),
                    currentId = state.channelId,
                    selected = -1,
                    startPadding = 12.dp,
                )
            }
        }
        AnimatedVisibility(
            visible = panel == Panel.Channels,
            enter = slideInHorizontally(tween(AntresolMotion.MEDIUM_MS)) { -it } + fadeIn(tween(AntresolMotion.MEDIUM_MS)),
            exit = slideOutHorizontally(tween(AntresolMotion.MEDIUM_MS)) { -it } + fadeOut(tween(AntresolMotion.MEDIUM_MS)),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            ChannelListPanel(guide = guide, title = filterTitle(state.filter, state.categories), currentId = state.channelId, selected = panelIndex, held = { keyHeld })
        }
        val ready = stream is LiveStream.Ready && !viewModel.awaitingPicture
        AnimatedVisibility(
            visible = panel == Panel.None && app.antresol.core.channels.LiveEdge.centerShown(controls = centerUp, paused = viewModel.paused, ready = ready),
            enter = fadeIn(tween(AntresolMotion.MEDIUM_MS)),
            exit = fadeOut(tween(AntresolMotion.MEDIUM_MS)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            CenterPlayPause(paused = viewModel.paused)
        }
        when (stream) {
            is LiveStream.Starting -> StartingView(showText = !viewModel.hasPicture || stream.attempt > 0)
            is LiveStream.Ready -> if (viewModel.awaitingPicture || (viewModel.isBuffering && !viewModel.paused)) Spinner()
            is LiveStream.Failed -> FailedView(stream.message, stream.external)
        }
        if (typed.isNotEmpty() || noChannel != null) {
            DigitsOverlay(
                text = noChannel?.let { stringResource(R.string.tv_no_channel, it) } ?: ChannelDigits.display(typed),
                channel = ChannelDigits.number(typed)?.let { n -> state.channels.firstOrNull { it.number == n } },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = ScreenPaddingH),
            )
        }
        if (panel == Panel.Audio || panel == Panel.Subtitles) {
            val options = if (panel == Panel.Audio) {
                audioEntries.map { e ->
                    val label = if (e.isToggle) stringResource(R.string.track_cleaned_toggle) else e.track.label.ifBlank { e.track.name }
                    PanelAction(label, AntresolIcons.Check.takeIf { e.checked })
                }
            } else {
                listOf(PanelAction(stringResource(R.string.detail_subtitles_off), AntresolIcons.Check.takeIf { selection.subtitles == null })) +
                    subtitles.map { track -> PanelAction(track.label.ifBlank { track.name }, AntresolIcons.Check.takeIf { track.name == selection.subtitles?.name }) }
            }
            KeyPanel(
                title = stringResource(if (panel == Panel.Audio) R.string.detail_audio else R.string.detail_subtitles),
                actions = options,
                selected = panelIndex,
            )
        }
        if (panel == Panel.Quality && quality != null) {
            KeyPanel(
                title = quality.title,
                actions = quality.options.map { option -> PanelAction(option.label, AntresolIcons.Check.takeIf { option.selected }) },
                selected = panelIndex,
            ) {
                // «Экономия трафика» on: why 480p is the one row
                quality.note?.let { Text(it, style = Antresol.typography.caption, color = AntresolColors.LabelSecondary) }
            }
        }
    }
}

private val CenterKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/** How long «No channel 23» stays. */
private const val NO_CHANNEL_MS = 2_000L

/**
 * The number typed on the remote, top right like TiviMate: «23_» large, and the channel it will
 * switch to (its logo or tile and name) when there is one.
 */
@Composable
internal fun DigitsOverlay(text: String, channel: Channel?, modifier: Modifier = Modifier) {
    val urls = LocalMediaUrls.current
    Row(
        modifier
            .background(AntresolColors.Glass, AntresolShapes.card)
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("live-digits"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (channel != null) {
            ChannelLogo(urls?.image(channel.logoUrl), height = 32.dp, altUrl = urls?.image(channel.logoAlt), name = channel.name)
            Text(channel.name, style = Antresol.typography.title, color = AntresolColors.LabelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 280.dp))
        }
        Text(text, style = Antresol.typography.heroTitle.copy(fontFeatureSettings = "tnum"), color = AntresolColors.Label, maxLines = 1)
    }
}

/** One row of the category column. */
internal data class CategoryEntry(val label: String, val count: Int, val current: Boolean)

/**
 * TiviMate's group column at the left of the channel panel: Favourites, All, then each category with
 * its channel count; the selected row white, the current list marked. [channels] (the highlighted
 * category's channels) is drawn beside it.
 */
@Composable
internal fun CategoryColumn(options: List<CategoryEntry>, selected: Int, held: () -> Boolean = { false }, channels: @Composable () -> Unit) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 3).coerceAtLeast(0))
    LaunchedEffect(selected) {
        val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
        if (selected !in visible.drop(1).dropLast(1)) listState.show((selected - 3).coerceAtLeast(0), atOnce = held())
    }
    Row(
        Modifier
            .fillMaxHeight()
            .background(Brush.horizontalGradient(0f to AntresolColors.Scrim.copy(alpha = 0.95f), 0.8f to AntresolColors.Scrim.copy(alpha = 0.85f), 1f to Color.Transparent)),
    ) {
        Column(
            Modifier.fillMaxHeight().width(CategoryColumnWidth + ScreenPaddingH).padding(start = ScreenPaddingH - 12.dp, top = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(app.antresol.tv.R.string.tv_categories), style = Antresol.typography.sectionTitle, modifier = Modifier.padding(start = 12.dp).announces(options.getOrNull(selected)?.let { "${it.label}, ${it.count}" }))
            LazyColumn(state = listState, userScrollEnabled = false, verticalArrangement = Arrangement.spacedBy(PanelRowGap), modifier = Modifier.testTag("category-column")) {
                itemsIndexed(options) { index, option ->
                    val isSelected = index == selected
                    val content = if (isSelected) AntresolColors.LabelInverse else AntresolColors.Label
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .background(if (isSelected) AntresolColors.Label else if (option.current) AntresolColors.FillTertiary else Color.Transparent, AntresolShapes.control)
                            .padding(horizontal = 12.dp)
                            .semantics(mergeDescendants = true) { this.selected = isSelected },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(option.label, style = Antresol.typography.bodyEmphasis, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(option.count.toString(), style = Antresol.typography.caption.copy(fontFeatureSettings = "tnum"), color = content.copy(alpha = 0.6f), maxLines = 1)
                    }
                }
            }
        }
        channels()
    }
}

private val CategoryColumnWidth = 240.dp

/** Scrolls a panel list to [index]. A held key's repeats come faster than the animation: then [atOnce]. */
private suspend fun LazyListState.show(index: Int, atOnce: Boolean) {
    if (atOnce) scrollToItem(index) else animateScrollToItem(index)
}

/**
 * The info bar at the bottom: the channel's number large with its name, the programme on air (still,
 * title, episode), its start and end around the live progress, what is next; with [actions] the
 * buttons (favourite, audio, subtitles, channel list), [selected] one white with its name beside.
 */
@Composable
private fun ChannelBanner(viewModel: LivePlayerViewModel, actions: List<LiveAction>, selected: Int) {
    val context = LocalContext.current
    val urls = LocalMediaUrls.current
    val nowMs = rememberNowMs(1_000L)
    val state = viewModel.state
    val channel = state.channel ?: return
    val (onAir, next) = state.onAir(nowMs)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.25f to AntresolColors.Scrim.copy(alpha = 0.7f), 1f to AntresolColors.Scrim.copy(alpha = 0.95f)))
            .padding(start = ScreenPaddingH, end = ScreenPaddingH, top = 112.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            val logo = urls?.image(channel.logoUrl)
            val logoAlt = urls?.image(channel.logoAlt)
            // With a logo the column widens by the logo's box, so the name keeps its two lines.
            Column(Modifier.width(132.dp + BannerLogoHeight * 1.5f + 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        channel.number.toString(),
                        style = Antresol.typography.heroTitle.copy(fontFeatureSettings = "tnum"),
                        color = AntresolColors.Label,
                        maxLines = 1,
                    )
                    ChannelLogo(logo, height = BannerLogoHeight, altUrl = logoAlt, name = channel.name)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(channel.name, style = Antresol.typography.title, color = AntresolColors.LabelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (channel.favorite) FavoriteMark()
                }
            }
            ProgrammeStill(
                url = urls?.image(programmeArt(onAir)),
                shape = AntresolShapes.smallCard,
                modifier = Modifier.width(148.dp).aspectRatio(AntresolMotion.BACKDROP_ASPECT),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (viewModel.behindLive) GoLivePill() else LiveBadge()
                Text(
                    onAir?.title ?: stringResource(R.string.tv_nothing),
                    style = Antresol.typography.pageTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onAir != null && onAir.subtitle.isNotBlank()) {
                    Text(onAir.subtitle, style = Antresol.typography.body, color = AntresolColors.LabelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onAir != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(programClock(context, onAir.start), style = Antresol.typography.body)
                    ProgressBar(fraction = Channels.progress(onAir, nowMs), modifier = Modifier.weight(1f))
                    Text(programClock(context, onAir.end), style = Antresol.typography.body)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (next != null) {
                    Text(
                        stringResource(R.string.tv_next_short, programClock(context, next.start), Channels.programLine(next)),
                        style = Antresol.typography.body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (actions.isEmpty()) {
                    // OK plays a paused channel; otherwise it opens the channel list.
                    if (viewModel.paused) {
                        KeyHint("OK", stringResource(R.string.action_play))
                        Spacer(Modifier.width(20.dp))
                    } else if (state.listed.size > 1) {
                        KeyHint("OK", stringResource(R.string.tv_channel_list))
                        Spacer(Modifier.width(20.dp))
                    }
                    KeyHint("▶", stringResource(R.string.tv_ok_actions))
                }
            }
            if (state.noSupportedAudio) {
                Text(
                    stringResource(R.string.tv_no_supported_audio),
                    style = Antresol.typography.bodyEmphasis,
                    color = AntresolColors.Label,
                    maxLines = 1,
                    modifier = Modifier.testTag("live-no-audio"),
                )
            }
            viewModel.playbackPath?.let { path ->
                Text(
                    playbackPathText(path),
                    style = Antresol.typography.body,
                    color = AntresolColors.Label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("live-path"),
                )
            }
        }
        if (actions.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                actions.forEachIndexed { index, action ->
                    ActionButton(
                        icon = when (action) {
                            LiveAction.PlayPause -> if (viewModel.paused) AntresolIcons.Play else AntresolIcons.Pause
                            LiveAction.GoLive -> AntresolIcons.Tv
                            LiveAction.Favorite -> if (channel.favorite) AntresolIcons.StarFilled else AntresolIcons.Star
                            LiveAction.Previous -> AntresolIcons.Recall
                            LiveAction.Audio -> AntresolIcons.Audio
                            LiveAction.Subtitles -> AntresolIcons.Subtitles
                            LiveAction.Quality -> AntresolIcons.Sliders
                            LiveAction.Channels -> AntresolIcons.List
                        },
                        selected = index == selected,
                    )
                }
                actions.getOrNull(selected)?.let { action ->
                    val label = when (action) {
                            LiveAction.PlayPause -> stringResource(if (viewModel.paused) R.string.action_play else R.string.player_pause)
                            LiveAction.GoLive -> stringResource(R.string.tv_go_live)
                            LiveAction.Favorite -> stringResource(if (channel.favorite) R.string.tv_favorite_remove else R.string.tv_favorite_add)
                            LiveAction.Previous -> stringResource(R.string.tv_previous_channel) +
                                (state.previousChannelId?.let { id -> state.channels.firstOrNull { it.id == id } }?.let { " · ${it.number} ${it.name}" } ?: "")
                            LiveAction.Audio -> stringResource(R.string.detail_audio) + (viewModel.trackSelection.audio?.let { " · " + it.label.ifBlank { it.name } } ?: "")
                            LiveAction.Subtitles -> stringResource(R.string.detail_subtitles) + " · " +
                                (viewModel.trackSelection.subtitles?.let { it.label.ifBlank { it.name } } ?: stringResource(R.string.detail_subtitles_off))
                            LiveAction.Quality -> stringResource(R.string.detail_quality) +
                                (liveQualityMenu(viewModel)?.options?.firstOrNull { it.selected }?.let { " · " + it.label } ?: "")
                            LiveAction.Channels -> stringResource(R.string.tv_channel_list)
                        }
                    Text(
                        label,
                        style = Antresol.typography.bodyEmphasis,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // The buttons have no focus of their own: the one picked is said.
                        modifier = Modifier.padding(start = 6.dp).announces(label),
                    )
                }
            }
        }
    }
}

/** The centre play/pause on the picture (the film player's white circle); a sign of the key, not a focus target. */
@Composable
private fun CenterPlayPause(paused: Boolean) {
    Box(
        Modifier
            .size(96.dp)
            .background(AntresolColors.Label, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (paused) AntresolIcons.Play else AntresolIcons.Pause,
            contentDescription = stringResource(if (paused) R.string.action_play else R.string.player_pause),
            tint = AntresolColors.LabelInverse,
            modifier = Modifier.size(42.dp),
        )
    }
}

/** «В эфир» in the place of «Прямой эфир», more than 10 s behind the edge (the banner's button or ⏩ jumps). */
@Composable
private fun GoLivePill() {
    Row(
        Modifier
            .background(AntresolColors.Glass, CircleShape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(AntresolIcons.Tv, contentDescription = null, tint = AntresolColors.Label, modifier = Modifier.size(16.dp))
        Text(stringResource(R.string.tv_go_live), style = Antresol.typography.eyebrow, color = AntresolColors.Label, maxLines = 1)
    }
}

/** One row of the player's channel list (number, name, programme, progress) and the gap between rows. */
private val PanelRowHeight = 66.dp
private val PanelRowGap = 2.dp

/** The strip under the panel list that holds the «more below» chevron. */
private val PanelMoreHeight = 24.dp

/** The opacity of the edge row the list continues behind. */
private const val PanelEdgeAlpha = 0.4f

/** The height of the logo box beside the banner's channel number. */
private val BannerLogoHeight = 36.dp

/** A round banner button: white with a black glyph when selected, dark glass otherwise. */
@Composable
private fun ActionButton(icon: ImageVector, selected: Boolean) {
    Box(
        Modifier
            .size(46.dp)
            .background(if (selected) AntresolColors.Label else AntresolColors.Glass, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) AntresolColors.LabelInverse else AntresolColors.Label, modifier = Modifier.size(21.dp))
    }
}

/**
 * The channel list over the left of the picture (TiviMate): the list the player was opened from by
 * number — number, name with the star, the programme and its progress — [selected] in white; the
 * channel on screen has the live dot. While [held] (a key repeats) the list follows without animating.
 */
@Composable
internal fun ChannelListPanel(
    guide: MiniGuide,
    title: String,
    currentId: Long,
    selected: Int,
    startPadding: androidx.compose.ui.unit.Dp = ScreenPaddingH - 12.dp,
    held: () -> Boolean = { false },
) {
    val urls = LocalMediaUrls.current
    val nowMs = rememberNowMs()
    val context = LocalContext.current
    val numberStyle = Antresol.typography.title.copy(fontFeatureSettings = "tnum")
    val numberWidth = channelNumberWidth(remember(guide.channels) { guide.channels.map { it.number } }, numberStyle)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 3).coerceAtLeast(0))
    LaunchedEffect(selected) {
        val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
        if (selected !in visible.drop(1).dropLast(1)) listState.show((selected - 3).coerceAtLeast(0), atOnce = held())
    }
    // Rows read it through their own derived state: a move recomposes the row left and the row reached.
    val selectedNow = rememberUpdatedState(selected)
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(GuidePanelWidth + startPadding + 12.dp)
            .background(Brush.horizontalGradient(0f to AntresolColors.Scrim.copy(alpha = 0.92f), 0.85f to AntresolColors.Scrim.copy(alpha = 0.8f), 1f to Color.Transparent))
            .padding(start = startPadding, top = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val spoken = guide.channels.getOrNull(selected)?.let { channel ->
            listOfNotNull("${channel.number} ${channel.name}", Channels.showing(channel, nowMs)?.let(Channels::programLine)).joinToString(", ")
        }
        Text(title, style = Antresol.typography.sectionTitle, modifier = Modifier.padding(start = 12.dp).announces(spoken))
        // Rows have one height and the list shows a whole number of them, so every scroll position
        // (the end included) starts on a row: no sliver of the previous row under the title. A strip
        // under the list is kept for the «more below» chevron.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).padding(bottom = 4.dp)) {
        val rows = ((maxHeight - PanelMoreHeight + PanelRowGap) / (PanelRowHeight + PanelRowGap)).toInt().coerceAtLeast(1)
        val listHeight = PanelRowHeight * rows + PanelRowGap * (rows - 1)
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            contentPadding = PaddingValues(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(PanelRowGap),
            modifier = Modifier
                .width(GuidePanelWidth)
                .height(listHeight)
                .testTag("mini-guide-list"),
        ) {
            itemsIndexed(guide.channels, key = { _, channel -> channel.id }) { index, channel ->
                val program = Channels.showing(channel, nowMs)
                val isSelected by remember(index) { derivedStateOf { index == selectedNow.value } }
                val content = if (isSelected) AntresolColors.LabelInverse else AntresolColors.Label
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(PanelRowHeight)
                        // More rows than fit: the row at the edge they continue behind is dimmed (the
                        // selected row is never an edge row while the list can scroll past it, see the
                        // LaunchedEffect above). Read while drawing: scrolling does not recompose rows.
                        .graphicsLayer {
                            val shown = listState.layoutInfo.visibleItemsInfo
                            val edge = (listState.canScrollForward && index == shown.lastOrNull()?.index) ||
                                (listState.canScrollBackward && index == shown.firstOrNull()?.index)
                            alpha = if (edge && !isSelected) PanelEdgeAlpha else 1f
                        }
                        .background(if (isSelected) AntresolColors.Label else Color.Transparent, AntresolShapes.control)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .semantics(mergeDescendants = true) { this.selected = isSelected },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        channel.number.toString(),
                        style = numberStyle,
                        color = if (isSelected) content else AntresolColors.LabelSecondary,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                        // As wide as the list's widest number (four digits fit).
                        modifier = Modifier.width(numberWidth),
                    )
                    // A logo column, as in the list, only when some channel of the panel has a logo.
                    ChannelLogo(urls?.image(channel.logoUrl), height = 26.dp, reserve = true, altUrl = urls?.image(channel.logoAlt), name = channel.name)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (channel.id == currentId) {
                                Box(Modifier.size(7.dp).background(AntresolColors.Red, CircleShape))
                            }
                            Text(channel.name, style = Antresol.typography.title, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (channel.favorite) FavoriteMark(tint = if (isSelected) content else AntresolColors.Orange)
                        }
                        Text(
                            program?.let(Channels::programLine) ?: stringResource(R.string.tv_nothing),
                            style = Antresol.typography.caption,
                            color = content.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (program != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                                LiveProgressBar(Channels.progress(program, nowMs), content, Modifier.weight(1f))
                                // No «until» without a time to follow it.
                                val end = programClock(context, program.end)
                                if (end.isNotEmpty()) {
                                    Text(stringResource(R.string.tv_until, end), style = Antresol.typography.badge, color = content.copy(alpha = 0.75f))
                                }
                            }
                        }
                    }
                }
            }
        }
        // A chevron under the list: there are more channels below.
        Box(
            Modifier
                .width(GuidePanelWidth)
                .height(PanelMoreHeight)
                .offset(y = listHeight),
            contentAlignment = Alignment.Center,
        ) {
            if (listState.canScrollForward) {
                Icon(
                    AntresolIcons.ChevronDown,
                    contentDescription = null,
                    tint = AntresolColors.LabelSecondary,
                    modifier = Modifier.size(20.dp).testTag("mini-guide-more-below"),
                )
            }
        }
        }
    }
}

@Composable
private fun StartingView(showText: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Spinner()
        if (showText) {
            Text(
                stringResource(R.string.tv_starting),
                style = Antresol.typography.body,
                color = AntresolColors.LabelSecondary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 96.dp),
            )
        }
    }
}

/** The channel can't be shown: the reason and «Повторить» (OK). */
@Composable
private fun FailedView(message: String?, external: Boolean) {
    val failed = stringResource(if (external) R.string.tv_failed_external else R.string.tv_failed)
    val detail = if (external) stringResource(R.string.tv_failed_external_hint) else message
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .background(AntresolColors.Glass, AntresolShapes.sheet)
                .padding(horizontal = 36.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(failed, style = Antresol.typography.sectionTitle, textAlign = TextAlign.Center)
            if (detail != null && detail != failed) {
                Text(detail, style = Antresol.typography.body, color = AntresolColors.LabelSecondary, textAlign = TextAlign.Center)
            }
            KeyHint("OK", stringResource(R.string.action_retry), Modifier.padding(top = 8.dp))
        }
    }
}
