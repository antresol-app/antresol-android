package app.antresol.mobile.player

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import app.antresol.core.together.TogetherStatus
import app.antresol.core.ways.WayInstead
import app.antresol.mobile.ui.detail.InsteadButton
import app.antresol.ui.together.TogetherController
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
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
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.model.Quality
import app.antresol.core.playback.SkipPill
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.GlassIconButton
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.mobile.ui.components.PrimaryPillButton
import app.antresol.mobile.ui.components.RoundIconButton
import app.antresol.mobile.ui.components.SkipSecondsButton
import app.antresol.mobile.ui.components.TimeSlider
import app.antresol.mobile.ui.detail.WayStepSheet
import app.antresol.ui.family.FamilyTexts
import app.antresol.ui.ways.pickerState
import app.antresol.ui.playback.PlayerMenu
import app.antresol.ui.playback.PlayerMenuContent
import app.antresol.ui.playback.playerMenu
import app.antresol.ui.userMessage
import app.antresol.ui.R as UiR
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.format.Durations
import app.antresol.ui.playback.PlayerPhase
import app.antresol.ui.playback.VideoPlayerViewModel
import app.antresol.ui.sendto.SendToTvModel
import app.antresol.ui.playback.rememberKeepScreenOn
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import java.util.Locale
import kotlinx.coroutines.delay

private const val CONTROLS_HIDE_MS = 4_000L
private const val NOTICE_MS = 3_500L
private const val SEEK_FLASH_MS = 700L


/**
 * The landscape video player: the picture edge to edge with controls on top. A tap shows or
 * hides the controls, a double tap on the left or right third skips 10 s, in the middle it
 * pauses. In picture-in-picture only the picture is drawn.
 */
@Composable
fun VideoPlayerScreen(
    viewModel: VideoPlayerViewModel,
    inPictureInPicture: Boolean,
    canPictureInPicture: Boolean,
    onPictureInPicture: () -> Unit,
    onExit: () -> Unit,
    /** «Продолжить на TV»; null: none (the player's activity makes it). */
    sendToTv: SendToTvModel? = null,
    /** «Смотреть вместе»; null: none (the player's activity makes it). */
    together: TogetherController? = null,
) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForeground() }
    val phase = viewModel.phase
    LaunchedEffect(phase) { if (phase == PlayerPhase.Finished) onExit() }
    // The TVs once; whether what plays can be sent, each time another stream opens.
    if (sendToTv != null) {
        LaunchedEffect(sendToTv, viewModel.source, viewModel.currentWay) { sendToTv.load() }
    }

    Box(Modifier.fillMaxSize().background(AntresolColors.Letterbox)) {
        VideoSurface(viewModel.player)
        if (inPictureInPicture) return@Box
        // A slow start with a stream beside it keeps its waiting screen until there is a picture.
        val instead = viewModel.instead
        val waiting = instead != null && (phase == PlayerPhase.Loading || phase == PlayerPhase.Playing)
        if (waiting) Overlay(viewModel.item, onExit) { Waiting(instead!!, viewModel::playInstead) }
        if (!waiting) when (phase) {
            PlayerPhase.Loading -> Overlay(viewModel.item, onExit) { Spinner() }
            is PlayerPhase.AskResume -> Overlay(viewModel.item, onExit) {
                ResumePrompt(phase, onChoose = viewModel::chooseResume, onOwnMark = viewModel::chooseOwnMark)
            }
            PlayerPhase.Playing -> PlayingLayer(viewModel, canPictureInPicture, onPictureInPicture, onExit, sendToTv, together)
            is PlayerPhase.UpNext -> UpNextPanel(phase, onPlayNow = viewModel::playNext, onCancel = viewModel::cancelUpNext)
            is PlayerPhase.Failed -> Overlay(viewModel.item, onExit) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    FailedPanel(phase.error, onRetry = viewModel::retry, onBack = onExit)
                    instead?.let { InsteadButton(it, viewModel::playInstead) }
                }
            }
            PlayerPhase.Finished -> Unit
        }
        Notice(viewModel)
        if (sendToTv != null) {
            SendToTvNotice(sendToTv)
            SendToTvSheet(sendToTv)
        }
        if (together != null) TogetherSheet(together)
        // An invitation asks over the player too: somebody who is watching alone is asked there.
        TogetherBanner(Modifier.align(Alignment.TopCenter))
    }
}

/**
 * The video picture of [player] (shared with the live player); Compose draws every control.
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
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(AntresolColors.Letterbox.toArgb())
                setKeepContentOnPlayerReset(keepLastFrame)
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                subtitleView?.apply {
                    setApplyEmbeddedStyles(false)
                    setFractionalTextSize(0.055f)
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
        update = {
            it.player = player
            it.keepScreenOn = keepScreenOn
        },
        // The player outlives the view (it lives in the ViewModel): never keep a destroyed activity's view on it.
        onReset = { it.player = null },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun PlayingLayer(
    viewModel: VideoPlayerViewModel,
    canPictureInPicture: Boolean,
    onPictureInPicture: () -> Unit,
    onExit: () -> Unit,
    sendToTv: SendToTvModel?,
    together: TogetherController?,
) {
    var visible by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf<PlayerMenu?>(null) }
    // Bumped on every interaction so the hide timer restarts.
    var touches by remember { mutableIntStateOf(0) }
    var seekFlash by remember { mutableStateOf<Int?>(null) }
    // While the seek bar is dragged the controls stay, or the slider would vanish mid-gesture.
    var scrubbing by remember { mutableStateOf(false) }
    val choosingSource = viewModel.ways.pickerState() != null
    val choosingTv = sendToTv?.picking == true
    // The capsule's reactions are open: the controls stay until one is chosen.
    var reacting by remember { mutableStateOf(false) }
    // The capsule's sound panel (the film/voices balance) is open: the controls stay while it is.
    var sounding by remember { mutableStateOf(false) }
    LaunchedEffect(visible, viewModel.isPlaying, menu, touches, scrubbing, choosingSource, choosingTv, reacting, sounding) {
        if (visible && viewModel.isPlaying && menu == null && !scrubbing && !choosingSource && !choosingTv && !reacting && !sounding) {
            delay(CONTROLS_HIDE_MS)
            visible = false
        }
    }
    LaunchedEffect(seekFlash) {
        if (seekFlash != null) {
            delay(SEEK_FLASH_MS)
            seekFlash = null
        }
    }
    val touched: () -> Unit = { touches++ }

    Box(
        Modifier
            .fillMaxSize()
            .testTag("player-surface")
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { visible = !visible },
                    onDoubleTap = { offset ->
                        val third = size.width / 3f
                        when {
                            offset.x < third -> {
                                viewModel.seekBy(-VideoPlayerViewModel.SEEK_STEP_MS)
                                seekFlash = -1
                            }
                            offset.x > 2 * third -> {
                                viewModel.seekBy(VideoPlayerViewModel.SEEK_STEP_MS)
                                seekFlash = 1
                            }
                            else -> viewModel.togglePlayPause()
                        }
                    },
                )
            },
    ) {
        seekFlash?.let { direction ->
            Text(
                if (direction < 0) "−10" else "+10",
                style = Antresol.typography.pageTitle,
                modifier = Modifier
                    .align(if (direction < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 64.dp)
                    .background(AntresolColors.Glass.copy(alpha = 0.6f), AntresolShapes.pill)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        if ((viewModel.isBuffering && viewModel.playWhenReady) || viewModel.isSwitching) {
            Box(Modifier.align(Alignment.Center)) { Spinner() }
        }
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Controls(
                viewModel, canPictureInPicture, onPictureInPicture, onExit,
                sendToTv = sendToTv,
                together = together,
                onReacting = { reacting = it },
                onSounding = { sounding = it },
                onMenu = { menu = it },
                onTouch = touched,
                onScrubbing = { active ->
                    scrubbing = active
                    if (active) visible = true else touches++
                },
            )
        }
        together?.session?.let { session ->
            TogetherOverlay(session.view, controlsVisible = visible, onStartWithout = session::startWithout, reacting = reacting)
            MicHint(session.view, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
        }
        SkipPills(
            pill = viewModel.skipPill,
            note = viewModel.skipNote,
            controlsVisible = visible,
            onPress = { touched(); viewModel.pressSkip() },
            onWatchCredits = { touched(); viewModel.watchCredits() },
            onUndo = { touched(); viewModel.undoSkip() },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                // Above the scrubber (and Next Episode) while the controls show.
                .padding(
                    end = 20.dp,
                    bottom = when {
                        !visible -> 24.dp
                        viewModel.nextEpisode != null && viewModel.skipPill !is SkipPill.Next -> 132.dp
                        else -> 72.dp
                    },
                ),
        )
    }
    menu?.let { open -> MenuSheet(open, viewModel, onDismiss = { menu = null }) }
    // «Audio & source…»: the way's own choice, step by step, over the picture.
    viewModel.ways.pickerState()?.let { open ->
        WayStepSheet(open, onChoose = { row -> viewModel.ways?.choose(row) }, onBack = { viewModel.ways?.back() }, onDismiss = { viewModel.ways?.dismiss() })
    }
}

@Composable
private fun Controls(
    viewModel: VideoPlayerViewModel,
    canPictureInPicture: Boolean,
    onPictureInPicture: () -> Unit,
    onExit: () -> Unit,
    sendToTv: SendToTvModel?,
    together: TogetherController?,
    onReacting: (Boolean) -> Unit,
    onSounding: (Boolean) -> Unit,
    onMenu: (PlayerMenu) -> Unit,
    onTouch: () -> Unit,
    onScrubbing: (Boolean) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(AntresolColors.Scrim.copy(alpha = 0.35f))) {
        // Top: back, title, track menus, «Продолжить на TV» and picture-in-picture.
        PlayerTopBar(onExit, title = { TitleBlock(viewModel.item) }, modifier = Modifier.align(Alignment.TopCenter)) {
            val audioMenu = remember(viewModel.source) { viewModel.audioMenu }
            if (audioMenu.rows.size > 1 || audioMenu.toggle != null || viewModel.dialogue != null || viewModel.hasExtraAudioMenu) {
                RoundIconButton(AntresolIcons.Audio, stringResource(UiR.string.detail_audio), { onTouch(); onMenu(PlayerMenu.Audio) }, glass = true, size = 44.dp, iconSize = 22.dp)
            }
            if (viewModel.subtitleTracks.isNotEmpty() || viewModel.hasExtraSubtitleMenu) {
                RoundIconButton(AntresolIcons.Subtitles, stringResource(UiR.string.detail_subtitles), { onTouch(); onMenu(PlayerMenu.Subtitles) }, glass = true, size = 44.dp, iconSize = 22.dp)
            }
            if (viewModel.canChooseQuality) {
                RoundIconButton(AntresolIcons.Sliders, stringResource(UiR.string.detail_quality), { onTouch(); onMenu(PlayerMenu.Quality) }, glass = true, size = 44.dp, iconSize = 22.dp)
            }
            if (viewModel.hasSkipSegments) {
                RoundIconButton(AntresolIcons.SkipAhead, stringResource(UiR.string.player_auto_skip), { onTouch(); onMenu(PlayerMenu.AutoSkip) }, glass = true, size = 44.dp, iconSize = 22.dp)
            }
            // beside picture-in-picture: the other way to watch it elsewhere
            if (sendToTv != null) SendToTvButton(sendToTv, onTouch)
            if (together != null) TogetherButton(together, onTouch)
            if (canPictureInPicture) {
                PlayerTopBarTool(MobileIcons.Pip, stringResource(R.string.player_pip), onClick = onPictureInPicture)
            }
        }
        // Under the top bar, in the middle: who watches with this profile (the owner's variant A).
        together?.session?.let { session ->
            val view = session.view
            val scope = rememberCoroutineScope()
            TogetherCapsule(
                people = view.members.filter { it.status == TogetherStatus.JOINED }.sortedByDescending { it.id == session.myId },
                speaking = view.speaking,
                micOn = view.micOn,
                micDenied = view.micDenied,
                offline = view.offline,
                onMic = { onTouch(); scope.launch { session.toggleMic() } },
                onReact = { emoji -> onTouch(); session.react(emoji) },
                onLeave = { onTouch(); together.leave() },
                onPicking = { onReacting(it); onTouch() },
                balance = session.balance,
                onBalance = { onTouch(); session.changeBalance(it) },
                onSounding = { onSounding(it); onTouch() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = CAPSULE_TOP),
            )
        }
        // Centre: skip back, play/pause, skip forward.
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkipSecondsButton(10, forward = false, stringResource(R.string.player_skip_back, 10), { onTouch(); viewModel.seekBy(-VideoPlayerViewModel.SEEK_STEP_MS) }, glass = true, size = 56.dp)
            val playing = viewModel.playWhenReady
            RoundIconButton(
                icon = if (playing) AntresolIcons.Pause else AntresolIcons.Play,
                contentDescription = stringResource(if (playing) UiR.string.player_pause else UiR.string.action_play),
                onClick = { onTouch(); viewModel.togglePlayPause() },
                size = 76.dp,
                iconSize = 34.dp,
                filled = true,
                modifier = Modifier.testTag("player-play-pause"),
            )
            SkipSecondsButton(10, forward = true, stringResource(R.string.player_skip_forward, 10), { onTouch(); viewModel.seekBy(VideoPlayerViewModel.SEEK_STEP_MS) }, glass = true, size = 56.dp)
        }
        // Bottom: scrubber and Next Episode.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, AntresolColors.Scrim.copy(alpha = 0.75f))))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            // At the credits the skip pills' «Следующая серия» takes its place.
            if (viewModel.nextEpisode != null && viewModel.skipPill !is SkipPill.Next) {
                GlassPillButton(
                    text = stringResource(UiR.string.player_next_episode),
                    icon = MobileIcons.SkipNext,
                    onClick = viewModel::playNext,
                    modifier = Modifier.align(Alignment.End).testTag("player-next-episode"),
                )
            }
            TimeSlider(
                positionMs = viewModel.positionMs,
                durationMs = viewModel.durationMs,
                onSeek = { onTouch(); viewModel.seekTo(it) },
                onScrubbing = onScrubbing,
            )
        }
    }
}

/** The player's top bar over the gradient: back, [title] taking the room left, then the round [tools]. */
@Composable
internal fun PlayerTopBar(
    onExit: () -> Unit,
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    tools: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(AntresolColors.Scrim.copy(alpha = 0.7f), Color.Transparent)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassIconButton(MobileIcons.ChevronLeft, stringResource(UiR.string.player_back), onExit)
        Box(Modifier.weight(1f)) { title() }
        tools()
    }
}

/** A round glass tool of the top bar (44 dp, its glyph 22 dp). */
@Composable
internal fun PlayerTopBarTool(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    RoundIconButton(icon, label, onClick, modifier = modifier, glass = true, size = 44.dp, iconSize = 22.dp)
}

@Composable
private fun TitleBlock(item: ItemDetail?, modifier: Modifier = Modifier) {
    item ?: return Spacer(modifier)
    Column(modifier) {
        val eyebrow = if (item.kind == Kind.EPISODE) item.subtitle else ""
        if (eyebrow.isNotBlank()) {
            Text(eyebrow.uppercase(Locale.getDefault()), style = Antresol.typography.eyebrow, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(item.title, style = Antresol.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Loading, resume and error states: the title over black with a back button. */
@Composable
private fun Overlay(item: ItemDetail?, onExit: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(AntresolColors.Scrim.copy(alpha = 0.6f))) {
        Row(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassIconButton(MobileIcons.ChevronLeft, stringResource(UiR.string.player_back), onExit)
            TitleBlock(item)
        }
        Box(Modifier.align(Alignment.Center).padding(24.dp)) { content() }
    }
}

/** The spinner of a slow start and, under it, the stream that can be played instead. */
@Composable
private fun Waiting(instead: WayInstead, onInstead: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Spinner()
        InsteadButton(instead, onInstead)
    }
}

@Composable
internal fun Spinner() {
    CircularProgressIndicator(color = AntresolColors.Label, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
}

/**
 * «Продолжить просмотр?»: this profile's place, and «Смотреть сначала». A Family member whose place the Family's watching moved
 * ([PlayerPhase.AskResume.own]) has the Family's place named («Продолжить с 12:00 · Семья») and its own mark under it
 * («Вернуться к своей отметке 0:43»).
 */
@Composable
internal fun ResumePrompt(prompt: PlayerPhase.AskResume, onChoose: (Boolean) -> Unit, onOwnMark: () -> Unit = {}) {
    val resources = LocalContext.current.resources
    val own = prompt.own
    val family = own?.family
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.widthIn(max = 360.dp),
    ) {
        Text(stringResource(UiR.string.player_resume_title), style = Antresol.typography.sectionTitle)
        PrimaryPillButton(
            text = when {
                family != null -> FamilyTexts.viaFamily(
                    resources, family, if (prompt.hasOwnPlace) prompt.positionMs else 0L, stringResource(UiR.string.action_play),
                )
                prompt.hasOwnPlace -> stringResource(UiR.string.player_resume_from, Durations.clock(prompt.positionMs))
                else -> stringResource(UiR.string.action_play)
            },
            icon = AntresolIcons.Play,
            onClick = { onChoose(true) },
            modifier = Modifier.fillMaxWidth().testTag("player-resume"),
        )
        if (own != null) {
            GlassPillButton(
                text = FamilyTexts.backToMyMark(resources, own.place),
                icon = AntresolIcons.Recall,
                onClick = onOwnMark,
                modifier = Modifier.fillMaxWidth().testTag("player-own-mark"),
            )
        }
        if (prompt.hasOwnPlace) {
            GlassPillButton(
                text = stringResource(UiR.string.action_play_from_start),
                icon = AntresolIcons.Restart,
                onClick = { onChoose(false) },
                modifier = Modifier.fillMaxWidth().testTag("player-start-over"),
            )
        }
    }
}

@Composable
internal fun FailedPanel(error: Throwable, onRetry: () -> Unit, onBack: () -> Unit) {
    val message = error.userMessage(LocalContext.current.resources)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.widthIn(max = 420.dp)) {
        Text(message, style = Antresol.typography.body, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryPillButton(stringResource(UiR.string.action_retry), onClick = onRetry)
            GlassPillButton(stringResource(UiR.string.player_back), onClick = onBack)
        }
    }
}

@Composable
private fun UpNextPanel(phase: PlayerPhase.UpNext, onPlayNow: () -> Unit, onCancel: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(listOf(Color.Transparent, AntresolColors.Scrim.copy(alpha = 0.85f))))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
            modifier = Modifier.widthIn(max = 380.dp),
        ) {
            Text(stringResource(UiR.string.player_up_next).uppercase(Locale.getDefault()), style = Antresol.typography.eyebrow)
            Text(phase.episode.title, style = Antresol.typography.pageTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
            if (phase.episode.subtitle.isNotBlank()) {
                Text(phase.episode.subtitle, style = Antresol.typography.body.copy(color = AntresolColors.LabelSecondary), maxLines = 1)
            }
            phase.secondsLeft?.let { Text(stringResource(UiR.string.player_next_in, it), style = Antresol.typography.caption) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                // As on the TV: Cancel stays on the last frame with the controls (their Back leaves the player, as the system Back does here).
                GlassPillButton(stringResource(UiR.string.action_cancel), onClick = onCancel, modifier = Modifier.testTag("player-up-next-cancel"))
                PrimaryPillButton(stringResource(UiR.string.player_play_now), onClick = onPlayNow, icon = AntresolIcons.Play, modifier = Modifier.testTag("player-play-now"))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuSheet(menu: PlayerMenu, viewModel: VideoPlayerViewModel, onDismiss: () -> Unit) {
    PlayerMenuSheet(playerMenu(menu, viewModel), onDismiss)
}

/** A player menu as a bottom sheet: title, note, ticked rows (the film player's and the channel player's «Качество»). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerMenuSheet(content: PlayerMenuContent, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.sheet,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(content.title, style = Antresol.typography.sectionTitle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            content.note?.let { note ->
                Text(note, style = Antresol.typography.caption, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp))
            }
            content.options.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            option.onSelect()
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(22.dp)) {
                        if (option.selected) Icon(AntresolIcons.Check, contentDescription = null, tint = AntresolColors.Accent)
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(option.label, style = Antresol.typography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        option.detail?.let { Text(it, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    option.badge?.let { badge -> CleanedBadge(badge) }
                }
            }
        }
    }
}

/** «Очищено»: a hairline capsule after a cleaned voice-over's label. */
@Composable
internal fun CleanedBadge(text: String) {
    Text(
        text,
        style = Antresol.typography.badge.copy(color = AntresolColors.LabelSecondary),
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, AntresolColors.LabelTertiary, AntresolShapes.badge)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** A short message pill at the top (for example, subtitles that failed to load). */
@Composable
private fun Notice(viewModel: VideoPlayerViewModel) {
    val message = viewModel.notice
    val sentence = viewModel.noticeText
    if (message == null && sentence == null) return
    LaunchedEffect(message, sentence) {
        delay(NOTICE_MS)
        viewModel.notice = null
        viewModel.noticeText = null
    }
    PlayerNoticePill(sentence ?: stringResource(message!!))
}

/** A short message pill at the top of the player. */
@Composable
internal fun PlayerNoticePill(text: String) {
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 20.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            text = text,
            style = Antresol.typography.body,
            modifier = Modifier
                .background(AntresolColors.Glass, AntresolShapes.pill)
                .padding(horizontal = 22.dp, vertical = 10.dp),
        )
    }
}
