package app.antresol.tv.ui.player

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import app.antresol.core.model.FamilyMember
import app.antresol.core.model.ItemDetail
import app.antresol.core.playback.SkipPill
import app.antresol.core.ways.WayInstead
import app.antresol.tv.ui.components.ErrorView
import app.antresol.tv.ui.components.ChoiceRow
import app.antresol.tv.ui.components.GlassNotice
import app.antresol.tv.ui.components.InsteadButton
import app.antresol.tv.ui.components.OverscanV
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.tv.ui.home.HeroBackground
import app.antresol.ui.R
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ProfileAvatar
import app.antresol.ui.components.ProgressBar
import app.antresol.ui.components.kindLabel
import app.antresol.ui.family.FamilyTexts
import app.antresol.ui.format.Durations
import app.antresol.ui.playback.PlayerMenu
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.VideoPlayerViewModel
import app.antresol.ui.playback.rememberKeepScreenOn
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.ways.pickerState
import app.antresol.tv.ui.detail.WayStepPanel
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import kotlinx.coroutines.delay

private const val CONTROLS_HIDE_MS = 5_000L
private const val NOTICE_MS = 3_500L

/**
 * True while something drawn over the video player holds the focus (the shell's offer banner after Up): the playing
 * overlay takes no focus meanwhile, and takes it back when this turns false.
 */
val LocalFocusHeldOverPlayer = compositionLocalOf { false }

/**
 * The full-screen video player. With the controls hidden, OK toggles pause, Left/Right seek (10 s a
 * press, faster while held) and Up/Down show the controls; 0–9 jump to 0–90 %. Back hides the
 * controls, closes a menu or leaves the player.
 */
@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onExit: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForeground() }
    val phase = viewModel.phase
    LaunchedEffect(phase) { if (phase == PlayerPhase.Finished) onExit() }
    FilmMediaSession(viewModel)

    Box(
        Modifier
            .fillMaxSize()
            .background(AntresolColors.Letterbox),
    ) {
        VideoSurface(viewModel.player)
        // A slow start with a stream beside it keeps its waiting screen until there is a picture.
        val instead = viewModel.instead
        val waiting = instead != null && (phase == PlayerPhase.Loading || phase == PlayerPhase.Playing)
        if (waiting) Backdrop(viewModel.item) { Waiting(instead!!, viewModel::playInstead) }
        if (!waiting) when (phase) {
            PlayerPhase.Loading -> Backdrop(viewModel.item) { Spinner() }
            is PlayerPhase.AskResume -> Backdrop(viewModel.item) {
                ResumePrompt(
                    viewModel.item, phase, photoUrl = viewModel::familyPhoto, onChoose = viewModel::chooseResume, onFamily = viewModel::chooseFamily,
                    onOwnMark = viewModel::chooseOwnMark,
                )
            }
            PlayerPhase.Playing -> PlayingOverlay(viewModel, onExit)
            is PlayerPhase.UpNext -> UpNextOverlay(phase, onPlayNow = viewModel::playNext, onCancel = viewModel::cancelUpNext)
            is PlayerPhase.Failed -> Backdrop(viewModel.item) {
                ErrorView(phase.error, onRetry = viewModel::retry)
                // Under «Try Again», which holds the focus: it is not taken from there.
                instead?.let {
                    Box(Modifier.fillMaxSize().padding(bottom = 56.dp), contentAlignment = Alignment.BottomCenter) {
                        InsteadButton(it, viewModel::playInstead, takesFocus = false)
                    }
                }
            }
            PlayerPhase.Finished -> Unit
        }
        Notice(viewModel)
    }
}

/**
 * The video picture (and subtitles) of [player]; Compose draws every control.
 * With [keepLastFrame] (the live player) the last frame stays on screen when the player stops or
 * switches streams, until the next stream draws its first one: a channel switch never goes black.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(player: Player, keepLastFrame: Boolean = false) {
    val keepScreenOn = rememberKeepScreenOn(player)
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(AntresolColors.Letterbox.toArgb())
                setKeepContentOnPlayerReset(keepLastFrame)
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                subtitleView?.apply {
                    setApplyEmbeddedStyles(false)
                    setFractionalTextSize(0.052f)
                    setStyle(
                        CaptionStyleCompat(
                            AntresolColors.OnMedia.toArgb(), AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, AntresolColors.Scrim.toArgb(), null,
                        ),
                    )
                }
                this.player = player
            }
        },
        update = { it.keepScreenOn = keepScreenOn },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

/** The artwork-tinted backdrop of the item behind loading, prompts and errors. */
@Composable
private fun Backdrop(item: ItemDetail?, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        HeroBackground(item?.toCard())
        Box(
            Modifier
                .fillMaxSize()
                .background(AntresolColors.Scrim.copy(alpha = 0.45f)),
        )
        content()
    }
}

/**
 * The spinner of a slow start and, under it, the stream that can be played instead. It is the only thing to focus: an
 * arrow goes to it, and it takes the focus by itself when there is still no picture.
 */
@Composable
private fun Waiting(instead: WayInstead, onInstead: () -> Unit) {
    val root = remember { FocusRequester() }
    val button = remember { FocusRequester() }
    LaunchedEffect(Unit) { root.tryRequestFocus() }
    Spinner()
    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(root)
            .onKeyEvent { event ->
                val arrow = event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                    event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                arrow && event.type == KeyEventType.KeyDown && button.requestFocus().let { true }
            }
            .focusable()
            .padding(bottom = 56.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        InsteadButton(instead, onInstead, Modifier.focusRequester(button))
    }
}

@Composable
internal fun Spinner() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = AntresolColors.Label, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
    }
}

/**
 * The start prompt, as on the Apple TV: the kind (or «Show · Season 1, Episode 2») in small capitals, the title, and with a
 * place of this profile's own one line as wide as the rows: a thin bar of how far and «76 min left» ending on the rows' right
 * edge; below, one column of rows all as wide as each other, focus on the first: «Resume from 34:10» (a first time: «Play»), a row with the avatar for each family member who is
 * somewhere else («Daria · 1:12:40», another episode «Daria · S1 E5 · 12:40»), and «From Beginning» (not for a first time).
 */
@Composable
internal fun ResumePrompt(
    item: ItemDetail?,
    prompt: PlayerPhase.AskResume,
    photoUrl: (FamilyMember) -> String?,
    onChoose: (Boolean) -> Unit,
    onFamily: (FamilyMember) -> Unit,
    onOwnMark: () -> Unit = {},
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.tryRequestFocus() }
    val resources = LocalContext.current.resources
    val durationMs = item?.files?.firstOrNull()?.durationMs ?: 0L
    Box(Modifier.fillMaxSize().padding(horizontal = ScreenPaddingH, vertical = 56.dp), contentAlignment = Alignment.BottomStart) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val showProgress = prompt.hasOwnPlace && durationMs > 0
            if (item != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.widthIn(max = PROMPT_TITLE_WIDTH)) {
                    val eyebrow = item.subtitle.ifBlank { kindLabel(item.kind).orEmpty() }
                    if (eyebrow.isNotBlank()) Text(eyebrow.uppercase(), style = Antresol.typography.eyebrow, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.title, style = Antresol.typography.pageTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            // One line as wide as the rows (the same left and right edges as the rows at rest): the bar takes what the label leaves,
            // and the label ends on the rows' right edge.
            if (showProgress) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.width(PROMPT_ROWS_WIDTH).testTag("resume-progress"),
                ) {
                    ProgressBar(prompt.positionMs.toFloat() / durationMs, Modifier.weight(1f).testTag("resume-bar"))
                    Text(
                        Durations.remaining(resources, (durationMs - prompt.positionMs).coerceAtLeast(0)),
                        style = Antresol.typography.caption,
                        color = AntresolColors.LabelSecondary,
                        maxLines = 1,
                        modifier = Modifier.testTag("resume-left"),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.width(PROMPT_ROWS_WIDTH).padding(top = 2.dp)) {
                val own = prompt.own
                val family = own?.family
                ChoiceRow(
                    // A Family member: the place is the Family's, named («Продолжить с 12:00 · Семья»)
                    text = when {
                        family != null -> FamilyTexts.viaFamily(
                            resources, family, if (prompt.hasOwnPlace) prompt.positionMs else 0L, stringResource(R.string.action_play),
                        )
                        prompt.hasOwnPlace -> stringResource(R.string.player_resume_from, Durations.clock(prompt.positionMs))
                        else -> stringResource(R.string.action_play)
                    },
                    onClick = { onChoose(true) },
                    style = PillStyle.Primary,
                    modifier = Modifier.focusRequester(focus).testTag("resume-own"),
                    leading = { Icon(AntresolIcons.Play, contentDescription = null, modifier = Modifier.size(20.dp), tint = LocalContentColor.current) },
                )
                if (own != null) {
                    ChoiceRow(
                        text = FamilyTexts.myMark(resources, own.place),
                        onClick = onOwnMark,
                        modifier = Modifier.testTag("resume-own-mark"),
                        leading = { Icon(AntresolIcons.Recall, contentDescription = null, modifier = Modifier.size(20.dp), tint = LocalContentColor.current) },
                    )
                }
                prompt.family.forEach { member ->
                    ChoiceRow(
                        text = FamilyTexts.resumeRow(resources, member, item?.id ?: 0),
                        onClick = { onFamily(member) },
                        modifier = Modifier.testTag("resume-family-${member.userId}"),
                        leading = { ProfileAvatar(name = member.name, avatar = member.avatar, size = 26.dp, photoUrl = photoUrl(member)) },
                    )
                }
                if (prompt.hasOwnPlace) {
                    ChoiceRow(
                        text = stringResource(R.string.player_from_beginning),
                        onClick = { onChoose(false) },
                        modifier = Modifier.testTag("resume-start"),
                        leading = { Icon(AntresolIcons.Restart, contentDescription = null, modifier = Modifier.size(20.dp), tint = LocalContentColor.current) },
                    )
                }
            }
        }
    }
}

/** The rows of the start prompt, all this wide (760 px on a 1080p screen). */
private val PROMPT_ROWS_WIDTH = 380.dp

/** The title above them may run wider. */
private val PROMPT_TITLE_WIDTH = 560.dp

@Composable
private fun TitleBlock(item: ItemDetail?) {
    if (item == null) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (item.subtitle.isNotBlank()) {
            Text(item.subtitle.uppercase(), style = Antresol.typography.eyebrow, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(item.title, style = Antresol.typography.pageTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Video with the transport controls, the buffering spinner and the track menus. */
@Composable
private fun PlayingOverlay(viewModel: PlayerViewModel, onExit: () -> Unit) {
    // The position ticks twice a second for the whole film: it is read by the seek bar only (the
    // lambdas below), and the rest is the same between passes, so nothing is recomposed while the
    // controls are hidden.
    // The tracks inside an addon's stream and its «Audio & source…» join the server's lists, so the menus are
    // never missing (a stream that lists nothing still has its own tracks) nor empty.
    val audioChoice = viewModel.audioTracks.size > 1 || viewModel.dialogue != null || viewModel.hasExtraAudioMenu
    val subtitleChoice = viewModel.subtitleTracks.isNotEmpty() || viewModel.hasExtraSubtitleMenu
    val picker = viewModel.ways.pickerState()
    val exit by rememberUpdatedState(onExit)
    val actions = remember(viewModel) {
        TransportActions(
            onSeek = viewModel::seekBy,
            onToggle = viewModel::togglePlayPause,
            onNext = viewModel::playNext,
            onScrubKey = { handleScrubKey(it, viewModel) },
            onMediaKey = { handleMediaKey(it, viewModel) { exit() } },
            onHiddenKey = { event, show -> handleHiddenKey(event, viewModel, show) },
        )
    }
    PlayingOverlayContent(
        transport = TransportState(
            positionMs = { viewModel.positionMs },
            bufferedMs = { viewModel.bufferedMs },
            durationMs = viewModel.durationMs,
            playing = viewModel.playWhenReady,
            audioChoice = audioChoice,
            subtitleChoice = subtitleChoice,
            nextEpisode = viewModel.nextEpisode != null,
            autoSkipChoice = viewModel.hasSkipSegments,
            // Somebody else is somewhere in what plays.
            familyChoice = viewModel.familyHere.isNotEmpty(),
            // A stream an addon serves: only the qualities its answer lists.
            qualityChoice = viewModel.canChooseQuality,
        ),
        isPlaying = viewModel.isPlaying,
        busy = viewModel.isBuffering || viewModel.isSwitching,
        title = { TitleBlock(viewModel.item) },
        actions = actions,
        menuContent = { menu, onDismiss -> TrackMenu(menu = menu, viewModel = viewModel, onDismiss = onDismiss) },
        // «Audio & source…»: the way's own choice, step by step, over the picture.
        panel = picker?.let { open ->
            { WayStepPanel(open, onChoose = { row -> viewModel.ways?.choose(row) }, onBack = { viewModel.ways?.back() }) }
        },
        skip = SkipOverlay(
            pill = viewModel.skipPill,
            note = viewModel.skipNote,
            onPress = viewModel::pressSkip,
            onWatchCredits = viewModel::watchCredits,
            onUndo = viewModel::undoSkip,
        ),
    )
}

/**
 * What the control row shows: the position and which buttons there are. The position is read
 * through the lambdas where it is drawn, so its ticks recompose the seek bar's row only.
 */
internal data class TransportState(
    val positionMs: () -> Long,
    val bufferedMs: () -> Long,
    val durationMs: Long,
    val playing: Boolean,
    val audioChoice: Boolean,
    val subtitleChoice: Boolean,
    val nextEpisode: Boolean,
    /** The quality menu (not for trailers, which come in one quality). */
    val qualityChoice: Boolean = true,
    /** «Пропускать сам» (the file has skip segments). */
    val autoSkipChoice: Boolean = false,
    /** «Семья» (other profiles are somewhere in this item). */
    val familyChoice: Boolean = false,
)

/** What the controls do; the key handlers return true when they used the key. */
internal class TransportActions(
    val onSeek: (Long) -> Unit,
    val onToggle: () -> Unit,
    val onNext: () -> Unit,
    val onScrubKey: (KeyEvent) -> Boolean,
    val onMediaKey: (KeyEvent) -> Boolean,
    val onHiddenKey: (KeyEvent, show: () -> Unit) -> Boolean,
)

/**
 * The playing overlay without the view model (tests drive it): the controls fade after 5 s of
 * playing, a menu opens over them and Back closes it first (the panel's own Back), then hides the
 * controls, then leaves; a closed menu gives focus back to the button that opened it.
 */
@Composable
internal fun PlayingOverlayContent(
    transport: TransportState,
    isPlaying: Boolean,
    busy: Boolean,
    title: @Composable () -> Unit,
    actions: TransportActions,
    menuContent: @Composable (PlayerMenu, onDismiss: () -> Unit) -> Unit,
    /** Back leaves at once, controls up or not (the trailer player); null: Back first hides the controls. */
    onBack: (() -> Unit)? = null,
    /** The skip pills (recap, intro, credits); null: none (trailers). */
    skip: SkipOverlay? = null,
    /**
     * A panel of the player's own that holds focus while it is up (the way's choice): the controls stay, and
     * Back is the panel's. Null: none.
     */
    panel: (@Composable () -> Unit)? = null,
) {
    val panelOpen = panel != null
    var controlsVisible by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf<PlayerMenu?>(null) }
    var interactions by remember { mutableIntStateOf(0) }
    val rootFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    // A closed menu gives focus back to its button, not to the seek bar (where OK would pause).
    val menuFocus = remember { PlayerMenu.entries.associateWith { FocusRequester() } }
    var lastMenu by remember { mutableStateOf<PlayerMenu?>(null) }
    val skipFocus = remember { FocusRequester() }
    // Whether a skip pill held focus; kept when the pill goes (its removal may report the loss first).
    var skipFocused by remember { mutableStateOf(false) }
    val skipKey = skip?.focusKey(controlsVisible)
    val skipShownKey = skip?.shownKey(controlsVisible)
    val currentSkipShownKey by rememberUpdatedState(skipShownKey)
    val nextPillShown = skip?.pill is SkipPill.Next

    // Something over the player holds the focus (the offer of «Продолжить на TV»): nothing here takes it until it lets go,
    // and then the focus comes back as these rules give it.
    val heldElsewhere = LocalFocusHeldOverPlayer.current
    LaunchedEffect(controlsVisible, menu, panelOpen, heldElsewhere) {
        if (heldElsewhere) return@LaunchedEffect
        val opener = lastMenu
        when {
            menu != null -> lastMenu = menu
            // The panel holds focus; the button that opened it (through its menu) gets it back when it closes.
            panelOpen -> Unit
            controlsVisible && opener != null -> {
                lastMenu = null
                if (!menuFocus.getValue(opener).tryRequestFocus()) seekFocus.tryRequestFocus()
            }
            controlsVisible -> seekFocus.tryRequestFocus()
            else -> {
                lastMenu = null
                rootFocus.tryRequestFocus()
            }
        }
    }
    // A skip pill (not «Следующая серия», nor the note of an automatic skip: OK pauses while those are
    // up) with the controls hidden takes focus, so OK presses it (the web's Enter); when it goes, focus
    // returns to the overlay (or, with the controls up, to the seek bar).
    LaunchedEffect(skipKey, skipShownKey, controlsVisible, menu, panelOpen, heldElsewhere) {
        if (menu != null || panelOpen || heldElsewhere) return@LaunchedEffect
        when {
            !controlsVisible && skipKey != null -> if (!skipFocus.tryRequestFocus()) rootFocus.tryRequestFocus()
            !controlsVisible -> rootFocus.tryRequestFocus()
            skipShownKey == null && skipFocused -> seekFocus.tryRequestFocus()
        }
        if (skipShownKey == null) skipFocused = false
    }
    LaunchedEffect(controlsVisible, interactions, isPlaying, menu, panelOpen) {
        if (controlsVisible && isPlaying && menu == null && !panelOpen) {
            delay(CONTROLS_HIDE_MS)
            controlsVisible = false
        }
    }
    BackHandler(enabled = menu != null) { menu = null }
    BackHandler(enabled = menu == null && !panelOpen && controlsVisible) { if (onBack != null) onBack() else controlsVisible = false }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                interactions++
                // Back with the controls up hides them in one press. Taken here, before the focused
                // button: as a key it would first become a focus "exit" to this box and be used up.
                // With a menu open the menu takes Back itself (OptionsPanel).
                if (event.key == Key.Back && menu == null && !panelOpen && (controlsVisible || onBack != null)) {
                    if (event.type == KeyEventType.KeyUp) {
                        if (onBack != null) onBack() else controlsVisible = false
                    }
                    return@onPreviewKeyEvent true
                }
                actions.onMediaKey(event)
            }
            .focusRequester(rootFocus)
            .onKeyEvent { event ->
                if (controlsVisible) return@onKeyEvent false
                // Left/Right between «Смотреть титры» and «Следующая серия», not a scrub.
                if (skipFocused && nextPillShown && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)) {
                    return@onKeyEvent false
                }
                actions.onHiddenKey(event) { controlsVisible = true }
            }
            .focusable(),
    ) {
        if (busy) Spinner()
        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(tween(AntresolMotion.MEDIUM_MS)), exit = fadeOut(tween(AntresolMotion.MEDIUM_MS)), modifier = Modifier.fillMaxSize()) {
            TransportControls(
                transport = transport,
                actions = actions,
                title = title,
                seekFocus = seekFocus,
                playFocus = playFocus,
                menuFocus = menuFocus,
                onOpenMenu = { menu = it },
            )
        }
        skip?.let {
            SkipPills(
                skip = it,
                controlsVisible = controlsVisible,
                focus = skipFocus,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // Above the seek bar and the control row while they show.
                    .padding(end = ScreenPaddingH, bottom = if (controlsVisible) 185.dp else 56.dp)
                    .onFocusChanged { state ->
                        if (state.hasFocus) skipFocused = true else if (currentSkipShownKey != null) skipFocused = false
                    },
            )
        }
        menu?.let { open -> menuContent(open) { menu = null } }
        panel?.invoke()
    }
}

private val DigitKeys = listOf(
    Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine,
)

/** Left/Right on the seek bar or with the controls hidden: scrub while held, seek on release. */
private fun handleScrubKey(event: KeyEvent, viewModel: PlayerViewModel): Boolean {
    val forward = when (event.key) {
        Key.DirectionRight -> true
        Key.DirectionLeft -> false
        else -> return false
    }
    when (event.type) {
        KeyEventType.KeyDown -> viewModel.scrub(forward, event.nativeKeyEvent.repeatCount)
        KeyEventType.KeyUp -> viewModel.commitScrub()
    }
    return true
}

/** What a remote's media key does in the film player. */
internal enum class MediaKeyAction { TogglePlay, Play, Pause, Forward, Backward, Next, Restart, Stop }

internal fun mediaKeyAction(key: Key): MediaKeyAction? = when (key) {
    Key.MediaPlayPause -> MediaKeyAction.TogglePlay
    Key.MediaPlay -> MediaKeyAction.Play
    Key.MediaPause -> MediaKeyAction.Pause
    Key.MediaFastForward, Key.MediaSkipForward, Key.MediaStepForward -> MediaKeyAction.Forward
    Key.MediaRewind, Key.MediaSkipBackward, Key.MediaStepBackward -> MediaKeyAction.Backward
    Key.MediaNext -> MediaKeyAction.Next
    // «Previous» starts the film again, as on a disc player; there is no previous-episode route.
    Key.MediaPrevious -> MediaKeyAction.Restart
    // «Stop» leaves the player (the position is saved like on Back).
    Key.MediaStop -> MediaKeyAction.Stop
    else -> null
}

/** Remote media keys and number keys work whether or not the controls are showing. */
private fun handleMediaKey(event: KeyEvent, viewModel: PlayerViewModel, onExit: () -> Unit): Boolean {
    val digit = DigitKeys.indexOf(event.key)
    if (digit >= 0) {
        if (event.type == KeyEventType.KeyDown) viewModel.jumpToTenth(digit)
        return true
    }
    val action = mediaKeyAction(event.key) ?: return false
    if (event.type != KeyEventType.KeyDown) return true
    when (action) {
        MediaKeyAction.TogglePlay -> viewModel.togglePlayPause()
        MediaKeyAction.Play -> viewModel.player.play()
        MediaKeyAction.Pause -> viewModel.player.pause()
        MediaKeyAction.Forward -> viewModel.seekBy(VideoPlayerViewModel.SEEK_STEP_MS)
        MediaKeyAction.Backward -> viewModel.seekBy(-VideoPlayerViewModel.SEEK_STEP_MS)
        MediaKeyAction.Next -> viewModel.playNext()
        MediaKeyAction.Restart -> viewModel.seekTo(0)
        MediaKeyAction.Stop -> onExit()
    }
    return true
}

/** D-pad with the controls hidden: OK pauses, Left/Right seek, every key shows the controls. */
private fun handleHiddenKey(event: KeyEvent, viewModel: PlayerViewModel, show: () -> Unit): Boolean {
    val handled = event.key in setOf(
        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
    )
    if (!handled) return false
    if (handleScrubKey(event, viewModel)) {
        if (event.type == KeyEventType.KeyDown) show()
        return true
    }
    if (event.type != KeyEventType.KeyDown) return true
    if (event.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) viewModel.togglePlayPause()
    show()
    return true
}

/** The position ticks twice a second and is read here, so the buttons beside the bar are not recomposed with it. */
@Composable
private fun TransportSeekBar(transport: TransportState, actions: TransportActions, modifier: Modifier) {
    SeekBar(
        positionMs = transport.positionMs(),
        bufferedMs = transport.bufferedMs(),
        durationMs = transport.durationMs,
        onSeek = actions.onSeek,
        onToggle = actions.onToggle,
        modifier = modifier,
    )
}

@Composable
private fun TransportControls(
    transport: TransportState,
    actions: TransportActions,
    title: @Composable () -> Unit,
    seekFocus: FocusRequester,
    playFocus: FocusRequester,
    menuFocus: Map<PlayerMenu, FocusRequester>,
    onOpenMenu: (PlayerMenu) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // Top: what is playing.
        Box(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(AntresolColors.Scrim.copy(alpha = 0.75f), Color.Transparent)))
                .padding(start = ScreenPaddingH, end = ScreenPaddingH, top = 32.dp, bottom = 48.dp),
        ) {
            title()
        }
        // Bottom: progress, then the round icon buttons (the Apple TV transport bar): only the
        // focused control looks focused, and its name shows under it.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to AntresolColors.Scrim.copy(alpha = 0.65f), 1f to AntresolColors.Scrim.copy(alpha = 0.92f)))
                .padding(start = ScreenPaddingH, end = ScreenPaddingH, top = 83.dp, bottom = OverscanV),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TransportSeekBar(
                transport = transport,
                actions = actions,
                modifier = Modifier
                    .focusRequester(seekFocus)
                    // Down lands on the first button (Play), not on whichever is nearest the middle.
                    .focusProperties { down = playFocus }
                    .onPreviewKeyEvent { actions.onScrubKey(it) }
                    .testTag(PlayerTags.SEEK_BAR),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
                PlayerIconButton(
                    icon = if (transport.playing) AntresolIcons.Pause else AntresolIcons.Play,
                    label = stringResource(if (transport.playing) R.string.player_pause else R.string.action_play),
                    onClick = actions.onToggle,
                    modifier = Modifier
                        .focusRequester(playFocus)
                        .testTag(PlayerTags.PLAY_PAUSE),
                )
                if (transport.audioChoice) {
                    PlayerIconButton(
                        icon = AntresolIcons.Audio,
                        label = stringResource(R.string.detail_audio),
                        onClick = { onOpenMenu(PlayerMenu.Audio) },
                        modifier = Modifier.focusRequester(menuFocus.getValue(PlayerMenu.Audio)),
                    )
                }
                if (transport.subtitleChoice) {
                    PlayerIconButton(
                        icon = AntresolIcons.Subtitles,
                        label = stringResource(R.string.detail_subtitles),
                        onClick = { onOpenMenu(PlayerMenu.Subtitles) },
                        modifier = Modifier.focusRequester(menuFocus.getValue(PlayerMenu.Subtitles)),
                    )
                }
                if (transport.qualityChoice) {
                    PlayerIconButton(
                        icon = AntresolIcons.Sliders,
                        label = stringResource(R.string.detail_quality),
                        onClick = { onOpenMenu(PlayerMenu.Quality) },
                        modifier = Modifier.focusRequester(menuFocus.getValue(PlayerMenu.Quality)),
                    )
                }
                if (transport.autoSkipChoice) {
                    PlayerIconButton(
                        icon = AntresolIcons.SkipAhead,
                        label = stringResource(R.string.player_auto_skip),
                        onClick = { onOpenMenu(PlayerMenu.AutoSkip) },
                        modifier = Modifier.focusRequester(menuFocus.getValue(PlayerMenu.AutoSkip)),
                    )
                }
                if (transport.familyChoice) {
                    PlayerIconButton(
                        icon = AntresolIcons.People,
                        label = stringResource(R.string.family_title),
                        onClick = { onOpenMenu(PlayerMenu.Family) },
                        modifier = Modifier.focusRequester(menuFocus.getValue(PlayerMenu.Family)).testTag(PlayerTags.FAMILY),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (transport.nextEpisode) {
                    PlayerIconButton(icon = AntresolIcons.SkipNext, label = stringResource(R.string.player_next_episode), onClick = actions.onNext)
                }
            }
        }
    }
}

/** Test tags of the player controls. */
internal object PlayerTags {
    const val SEEK_BAR = "player-seek"
    const val PLAY_PAUSE = "player-play-pause"
    const val FAMILY = "player-family"
}

@Composable
private fun UpNextOverlay(phase: PlayerPhase.UpNext, onPlayNow: () -> Unit, onCancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.tryRequestFocus() }
    BackHandler(onBack = onCancel)
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(listOf(Color.Transparent, AntresolColors.Scrim.copy(alpha = 0.85f))))
            .padding(horizontal = ScreenPaddingH, vertical = 48.dp),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Text(stringResource(R.string.player_up_next).uppercase(), style = Antresol.typography.eyebrow)
            Text(phase.episode.title, style = Antresol.typography.pageTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (phase.episode.subtitle.isNotBlank()) {
                Text(phase.episode.subtitle, style = Antresol.typography.body, color = AntresolColors.LabelSecondary, maxLines = 1)
            }
            // The TV always counts down (autoplay is not a TV setting).
            phase.secondsLeft?.let { seconds ->
                Text(
                    stringResource(R.string.player_next_in, seconds),
                    style = Antresol.typography.caption,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(text = stringResource(R.string.action_cancel), onClick = onCancel)
                PillButton(
                    text = stringResource(R.string.player_play_now),
                    onClick = onPlayNow,
                    icon = AntresolIcons.Play,
                    style = PillStyle.Primary,
                    modifier = Modifier.focusRequester(focus),
                )
            }
        }
    }
}

/** A short message pill at the top (for example, subtitles that failed to load). */
@Composable
private fun Notice(viewModel: PlayerViewModel) {
    val message = viewModel.notice
    val text = viewModel.noticeText
    if (message == null && text == null) return
    LaunchedEffect(message, text) {
        delay(NOTICE_MS)
        viewModel.notice = null
        viewModel.noticeText = null
    }
    Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.TopCenter) {
        GlassNotice(text ?: stringResource(message!!))
    }
}
