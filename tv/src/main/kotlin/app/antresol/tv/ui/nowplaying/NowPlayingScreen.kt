package app.antresol.tv.ui.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.Text
import app.antresol.core.model.Card
import app.antresol.core.model.Kind
import app.antresol.core.model.Lyrics
import app.antresol.core.playback.Chapters
import app.antresol.core.playback.rowIndexAt
import app.antresol.core.playback.rows
import app.antresol.tv.R as TvR
import app.antresol.tv.playback.AudioContent
import app.antresol.tv.playback.AudioEngine
import app.antresol.tv.playback.SleepTimer
import app.antresol.tv.ui.components.FocusLook
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.ui.LoadState
import app.antresol.tv.ui.LocalMediaUrls
import app.antresol.ui.playback.MenuOption
import app.antresol.tv.ui.components.MessageView
import app.antresol.tv.ui.components.OptionsPanel
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.RoundIconButton
import app.antresol.tv.ui.components.TrackRow
import app.antresol.tv.ui.components.TvIcons
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.tv.ui.home.HeroBackground
import app.antresol.tv.ui.player.SeekBar
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.userMessage
import app.antresol.ui.R
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ArtworkImage
import app.antresol.ui.format.Durations
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import kotlinx.coroutines.launch

/** The side panel of the music screen. */
private enum class MusicPanel { Lyrics, UpNext }

/** Overlay menus of the screen. */
private enum class NowPlayingMenu { Speed, Sleep }

/**
 * Now Playing for music and audiobooks: artwork-tinted background, artwork, titles, a seek bar and
 * transport controls. Music shows lyrics (synced lines follow the song) or the queue on the right;
 * audiobooks show chapters, speed and the sleep timer. Playback continues when the user leaves.
 */
@Composable
fun NowPlayingScreen(viewModel: NowPlayingViewModel) {
    val audio = viewModel.audio
    val content = audio.content
    if (content == null) {
        MessageView(stringResource(TvR.string.now_playing_nothing))
        return
    }
    var menu by remember { mutableStateOf<NowPlayingMenu?>(null) }
    var panel by rememberSaveable { mutableStateOf(MusicPanel.Lyrics) }
    BackHandler(enabled = menu != null) { menu = null }
    val play = remember { FocusRequester() }
    // The pill that opened a menu gets focus back when it closes.
    val openers = remember { NowPlayingMenu.entries.associateWith { FocusRequester() } }
    var lastMenu by remember { mutableStateOf<NowPlayingMenu?>(null) }
    LaunchedEffect(menu) {
        val current = menu
        if (current != null) lastMenu = current else lastMenu?.let { openers.getValue(it).tryRequestFocus() }
    }

    val urls = LocalMediaUrls.current
    val track = audio.currentTrack
    val book = (content as? AudioContent.Audiobook)?.book
    val artwork = track?.cover ?: book?.card?.poster.orEmpty()
    val title = track?.title ?: book?.card?.title.orEmpty()
    // The same instance between passes, so the background is not redrawn with every state change.
    val tintCard = remember(track?.id, book?.card?.id, artwork, title) {
        Card(id = track?.id ?: book?.card?.id ?: 0, kind = if (book != null) Kind.AUDIOBOOK else Kind.ALBUM, title = title, poster = artwork)
    }

    // The screen's elements are one focus group of their own: the shell tells a page that has focus from one that does not by the
    // state of the group below its own, and a page of bare buttons and a seek bar was taken for one without focus, which the
    // shell kept answering by putting focus on the first element (the seek bar), so D-pad Up and Down never left it.
    Box(Modifier.fillMaxSize().focusGroup()) {
        HeroBackground(tintCard)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = ScreenPaddingH, end = ScreenPaddingH, top = 48.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // The cover and the title block: the block's last line rests on the cover's bottom edge, whatever its length.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.Bottom) {
                    ArtworkImage(url = urls?.image(artwork), title = title, modifier = Modifier.size(196.dp).testTag("now-playing-cover"))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(TvR.string.now_playing).uppercase(), style = Antresol.typography.eyebrow)
                        Text(title, style = Antresol.typography.pageTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val byline = when (content) {
                            is AudioContent.Music -> listOfNotNull(track?.artist?.ifBlank { null }, track?.album?.ifBlank { null }).joinToString(" · ")
                            is AudioContent.Audiobook -> content.book.authors.joinToString(", ")
                        }
                        if (byline.isNotEmpty()) Text(byline, style = Antresol.typography.bodyEmphasis, color = AntresolColors.LabelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (content is AudioContent.Audiobook) ChapterLine(content, audio)
                    }
                }
                Spacer(Modifier.weight(1f))
                val problem = when {
                    audio.notices.refusal != null -> audio.notices.refusal
                    audio.error != null -> stringResource(TvR.string.now_playing_error)
                    audio.notices.skipped -> stringResource(R.string.now_playing_skipped)
                    else -> null
                }
                problem?.let { Text(it, style = Antresol.typography.caption, color = AntresolColors.Red) }
                viewModel.actionError?.let { error ->
                    Text(error.userMessage(LocalContext.current.resources), style = Antresol.typography.caption, color = AntresolColors.Red)
                }
                PositionSeekBar(audio, isBook = book != null)
                when (content) {
                    is AudioContent.Music -> MusicControls(viewModel, panel, play, openers, onPanel = { panel = it }, onMenu = { menu = it })
                    is AudioContent.Audiobook -> AudiobookControls(audio, play, openers, onMenu = { menu = it })
                }
            }
            Column(
                Modifier
                    .width(312.dp)
                    .fillMaxHeight(),
            ) {
                when (content) {
                    is AudioContent.Music -> if (panel == MusicPanel.Lyrics) LyricsPanel(viewModel, play) else UpNextPanel(audio)
                    is AudioContent.Audiobook -> ChaptersPanel(audio, content)
                }
            }
        }
        when (menu) {
            NowPlayingMenu.Speed -> OptionsPanel(
                title = stringResource(TvR.string.now_playing_speed),
                options = AudioEngine.SPEEDS.map { speed -> MenuOption(speedLabel(speed), speed == audio.speed) { audio.setPlaybackSpeed(speed) } },
                onDismiss = { menu = null },
            )
            NowPlayingMenu.Sleep -> OptionsPanel(
                title = stringResource(TvR.string.now_playing_sleep),
                options = SleepTimer.entries.map { option ->
                    MenuOption(sleepLabel(option, isBook = book != null), option == audio.sleepTimer) { audio.startSleepTimer(option) }
                },
                onDismiss = { menu = null },
            )
            null -> Unit
        }
    }
}

/** The seek bar reads the position (it ticks twice a second) here, so the screen around it is not recomposed with it. */
@Composable
private fun PositionSeekBar(audio: AudioEngine, isBook: Boolean) {
    SeekBar(
        modifier = Modifier.testTag("now-playing-seek"),
        positionMs = audio.positionMs,
        bufferedMs = audio.positionMs,
        durationMs = audio.durationMs,
        onSeek = audio::skipBy,
        onToggle = audio::togglePlayPause,
        backStepMs = if (isBook) AudioEngine.BACK_STEP_MS else MUSIC_STEP_MS,
        forwardStepMs = if (isBook) AudioEngine.FORWARD_STEP_MS else MUSIC_STEP_MS,
    )
}

@Composable
private fun ChapterLine(content: AudioContent.Audiobook, audio: AudioEngine) {
    val chapters = content.chapters
    val index by remember(chapters, audio) { derivedStateOf { Chapters.indexAt(chapters, audio.positionMs) } }
    if (index < 0 || chapters.size < 2) return
    val chapter = chapters[index]
    val label = listOfNotNull(
        stringResource(TvR.string.now_playing_chapter_of, index + 1, chapters.size),
        chapter.title.ifBlank { null },
    ).joinToString(" · ")
    Text(label, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun MusicControls(
    viewModel: NowPlayingViewModel,
    panel: MusicPanel,
    play: FocusRequester,
    openers: Map<NowPlayingMenu, FocusRequester>,
    onPanel: (MusicPanel) -> Unit,
    onMenu: (NowPlayingMenu) -> Unit,
) {
    val audio = viewModel.audio
    LaunchedEffect(Unit) { play.tryRequestFocus() }
    TransportRow {
        RoundIconButton(TvIcons.Shuffle, stringResource(R.string.action_shuffle), audio::toggleShuffle, active = audio.shuffle)
        RoundIconButton(TvIcons.Previous, stringResource(R.string.now_playing_previous), audio::previous)
        PlayPauseButton(audio, Modifier.focusRequester(play))
        RoundIconButton(TvIcons.Next, stringResource(R.string.now_playing_next), audio::next)
        RoundIconButton(
            icon = if (audio.repeatMode == Player.REPEAT_MODE_ONE) TvIcons.RepeatOne else TvIcons.Repeat,
            contentDescription = stringResource(if (audio.repeatMode == Player.REPEAT_MODE_ONE) TvR.string.now_playing_repeat_one_button else R.string.now_playing_repeat),
            onClick = audio::cycleRepeat,
            active = audio.repeatMode != Player.REPEAT_MODE_OFF,
        )
    }
    SecondaryRow {
        PillButton(
            text = stringResource(if (panel == MusicPanel.Lyrics) R.string.player_up_next else TvR.string.now_playing_lyrics),
            onClick = { onPanel(if (panel == MusicPanel.Lyrics) MusicPanel.UpNext else MusicPanel.Lyrics) },
            icon = if (panel == MusicPanel.Lyrics) TvIcons.Queue else TvIcons.Lyrics,
        )
        val track = audio.currentTrack
        if (track != null) {
            PillButton(
                text = stringResource(if (track.starred) TvR.string.music_in_favorites else TvR.string.music_favorite),
                onClick = viewModel::toggleStar,
                icon = if (track.starred) TvIcons.HeartFilled else TvIcons.Heart,
            )
        }
        SleepButton(audio, isBook = false, onMenu = onMenu, modifier = Modifier.focusRequester(openers.getValue(NowPlayingMenu.Sleep)))
    }
}

@Composable
private fun AudiobookControls(audio: AudioEngine, play: FocusRequester, openers: Map<NowPlayingMenu, FocusRequester>, onMenu: (NowPlayingMenu) -> Unit) {
    LaunchedEffect(Unit) { play.tryRequestFocus() }
    TransportRow {
        RoundIconButton(TvIcons.Previous, stringResource(R.string.now_playing_previous), audio::previous)
        RoundIconButton(TvIcons.SkipBack, stringResource(TvR.string.now_playing_back_15), { audio.skipBy(-AudioEngine.BACK_STEP_MS) })
        PlayPauseButton(audio, Modifier.focusRequester(play))
        RoundIconButton(TvIcons.SkipForward, stringResource(TvR.string.now_playing_forward_30), { audio.skipBy(AudioEngine.FORWARD_STEP_MS) })
        RoundIconButton(TvIcons.Next, stringResource(R.string.now_playing_next), audio::next)
    }
    SecondaryRow {
        PillButton(
            text = stringResource(TvR.string.now_playing_speed) + " · " + speedLabel(audio.speed),
            onClick = { onMenu(NowPlayingMenu.Speed) },
            icon = TvIcons.Speed,
            modifier = Modifier.focusRequester(openers.getValue(NowPlayingMenu.Speed)),
        )
        SleepButton(audio, isBook = true, onMenu = onMenu, modifier = Modifier.focusRequester(openers.getValue(NowPlayingMenu.Sleep)))
    }
}

/** The transport buttons, centred under the seek bar: the middle one (Play/Pause) is on the column's axis. */
@Composable
private fun TransportRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The pills under the transport, on the same axis. */
@Composable
private fun SecondaryRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        content = content,
    )
}

@Composable
private fun PlayPauseButton(audio: AudioEngine, modifier: Modifier = Modifier) {
    RoundIconButton(
        icon = if (audio.playWhenReady) AntresolIcons.Pause else AntresolIcons.Play,
        contentDescription = stringResource(if (audio.playWhenReady) R.string.player_pause else R.string.player_play),
        onClick = { if (audio.error != null) audio.retry() else audio.togglePlayPause() },
        modifier = modifier,
        size = 68.dp,
        primary = true,
    )
}

@Composable
private fun SleepButton(audio: AudioEngine, isBook: Boolean, onMenu: (NowPlayingMenu) -> Unit, modifier: Modifier = Modifier) {
    val state = when (audio.sleepTimer) {
        SleepTimer.Off -> null
        SleepTimer.EndOfItem -> sleepLabel(SleepTimer.EndOfItem, isBook)
        else -> audio.sleepRemainingMs?.let { Durations.clock(it) }
    }
    val name = stringResource(TvR.string.now_playing_sleep)
    // A running timer shows what is left (or «End of Song») beside the moon, not after the words «Sleep Timer»: with those the
    // three pills of the music screen are wider than the column and the last one is cut. A screen reader still hears both.
    PillButton(
        text = state ?: name,
        onClick = { onMenu(NowPlayingMenu.Sleep) },
        icon = TvIcons.Moon,
        modifier = modifier,
        contentDescription = listOfNotNull(name, state).joinToString(" · "),
    )
}

/**
 * Lyrics of the current song; synced lines light up and scroll with the music. Lyrics without times do not follow: longer
 * than the panel, they take focus, and Up and Down scroll them. The panel itself has the focus, not the list, so it stays
 * with a viewer who reads along while the next song's lyrics load; when there is nothing to scroll in them, it goes to [play].
 */
@Composable
private fun LyricsPanel(viewModel: NowPlayingViewModel, play: FocusRequester) {
    PanelTitle(stringResource(TvR.string.now_playing_lyrics))
    val state = viewModel.lyrics
    val lyrics = remember(state) { (state as? LoadState.Ready)?.value?.takeIf { it.rows().isNotEmpty() } }
    // Each song starts at its first line.
    val listState = remember(state) { LazyListState() }
    val scrolls by remember(state) {
        derivedStateOf { lyrics != null && !lyrics.follows && (listState.canScrollForward || listState.canScrollBackward) }
    }
    // Whether the lyrics scroll is known once they are here and laid out.
    val known by remember(state) { derivedStateOf { state != LoadState.Loading && (lyrics == null || listState.layoutInfo.totalItemsCount > 0) } }
    var focused by remember { mutableStateOf(false) }
    val nothingToScroll = focused && known && !scrolls
    LaunchedEffect(nothingToScroll) { if (nothingToScroll) play.tryRequestFocus() }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxSize()
            .then(if (focused) Modifier.focusRing() else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val by = when (event.key) {
                    Key.DirectionDown -> LYRICS_STEP
                    Key.DirectionUp -> -LYRICS_STEP
                    // Left goes back to the controls.
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown && scrolls) {
                    scope.launch { listState.animateScrollBy(by * listState.layoutInfo.viewportSize.height) }
                }
                true
            }
            .focusable(enabled = scrolls || focused),
    ) {
        when {
            state == LoadState.Loading -> PanelMessage(stringResource(TvR.string.lyrics_loading))
            state is LoadState.Failed -> PanelMessage(state.error.userMessage(LocalContext.current.resources))
            lyrics == null -> PanelMessage(stringResource(TvR.string.now_playing_no_lyrics))
            else -> LyricsList(lyrics, positionMs = { viewModel.audio.positionMs }, listState = listState)
        }
    }
}

/** Synced lyrics follow the song. */
private val Lyrics.follows: Boolean get() = synced && lines.isNotEmpty()

/**
 * The lines of [lyrics]: no empty one is drawn, an instrumental stretch is one «♪». Synced lyrics follow the song as
 * in Apple Music: the current line is bold and rests a third of the way down the panel (the lines already sung
 * above it, fading out at the top edge, the lines to come below), also before the first line, so it does not jump.
 * [positionMs] is read where the current line is worked out, so the list does not recompose with every tick.
 */
@Composable
internal fun LyricsList(lyrics: Lyrics, positionMs: () -> Long, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val rows = remember(lyrics) { lyrics.rows() }
    val follows = lyrics.follows
    // Changes with the line, not with every tick of the position.
    val active by remember(lyrics, rows) { derivedStateOf { lyrics.rowIndexAt(rows, positionMs()) } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The room above the first line and below the last one lets any line reach the third: a row scrolled to the
        // start of the content sits at the end of the top padding.
        // The first time (the panel opened in the middle of the song) the list jumps there, then it follows smoothly.
        var placed by remember(listState) { mutableStateOf(false) }
        // Before the first line (the song restarted, or a seek back to its start) the list goes back to the top.
        LaunchedEffect(lyrics, active) {
            val target = active.coerceAtLeast(0)
            if (placed) listState.animateScrollToItem(target) else listState.scrollToItem(target)
            placed = true
        }
        val scrolledDown by remember(listState) { derivedStateOf { listState.canScrollBackward } }
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            contentPadding = if (follows) PaddingValues(top = maxHeight / 3, bottom = maxHeight * 2 / 3) else PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .fadeEdges(top = if (follows || scrolledDown) 36.dp else 0.dp, bottom = 36.dp)
                .testTag("lyrics"),
        ) {
            itemsIndexed(rows) { index, row ->
                val current = index == active
                Text(
                    text = if (row.instrumental) "♪" else row.text,
                    style = Antresol.typography.bodyEmphasis.copy(fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold),
                    color = when {
                        !follows -> AntresolColors.Label.copy(alpha = 0.85f)
                        current -> AntresolColors.Label
                        else -> AntresolColors.LabelTertiary
                    },
                    modifier = if (row.startsStanza) Modifier.padding(top = 14.dp) else Modifier,
                )
            }
        }
    }
}

/** How much of the panel one press scrolls. */
private const val LYRICS_STEP = 0.4f

/** The white ring of a focused card, around text: outside its bounds, so the lines do not move. */
private fun Modifier.focusRing(): Modifier = drawBehind {
    val beside = 14.dp.toPx()
    val above = 6.dp.toPx()
    val outline = AntresolShapes.card.createOutline(Size(size.width + 2 * beside, size.height + 2 * above), layoutDirection, this)
    translate(-beside, -above) { drawOutline(outline, AntresolColors.Label, style = Stroke(FocusLook.CardRing.toPx())) }
}

/** Fades the content out over [top] and [bottom] of its height at the edges, so a line leaving is not cut by a hard edge. */
private fun Modifier.fadeEdges(top: Dp, bottom: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val topFraction = top.toPx() / size.height
        val bottomFraction = bottom.toPx() / size.height
        drawRect(
            brush = Brush.verticalGradient(
                0f to if (top > 0.dp) Color.Transparent else Color.Black,
                topFraction to Color.Black,
                1f - bottomFraction to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** The next songs in play order; OK jumps to one. */
@Composable
private fun UpNextPanel(audio: AudioEngine) {
    PanelTitle(stringResource(R.string.player_up_next))
    // Re-read when the current song or the shuffle order changes.
    val upNext = remember(audio.index, audio.shuffle, audio.content) { audio.upNext() }
    if (upNext.isEmpty()) {
        PanelMessage(stringResource(TvR.string.now_playing_queue_end))
        return
    }
    // Playing a row (or the song ending) removes the focused row from the list: keep focus in the
    // panel on the new first row. Read at the composition that changed the list, before focus moved.
    var panelHasFocus by remember { mutableStateOf(false) }
    val focusedWhenChanged = panelHasFocus
    val firstRow = remember { FocusRequester() }
    LaunchedEffect(upNext) { if (focusedWhenChanged) firstRow.tryRequestFocus() }
    LazyColumn(
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .fillMaxSize()
            .onFocusChanged { panelHasFocus = it.hasFocus },
    ) {
        itemsIndexed(upNext, key = { _, (index, track) -> "$index/${track.id}" }) { position, (index, track) ->
            TrackRow(
                modifier = if (position == 0) Modifier.focusRequester(firstRow) else Modifier,
                leading = (position + 1).toString(),
                title = track.title,
                subtitle = track.artist,
                trailing = Durations.clock(track.durationMs),
                onClick = { audio.playQueueItem(index) },
            )
        }
    }
}

/** Chapters of the audiobook; the current one is marked, OK jumps to one. */
@Composable
private fun ChaptersPanel(audio: AudioEngine, content: AudioContent.Audiobook) {
    val chapters = content.chapters
    PanelTitle(stringResource(R.string.detail_chapters))
    if (chapters.size < 2) {
        PanelMessage(Durations.clock(audio.positionMs) + " / " + Durations.clock(content.durationMs))
        return
    }
    // The position ticks twice a second: the list reads only which chapter it is in.
    val current by remember(chapters) { derivedStateOf { Chapters.indexAt(chapters, audio.positionMs) } }
    val listState = rememberLazyListState()
    LaunchedEffect(current) { if (current > 2) listState.animateScrollToItem(current - 2) }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(chapters, key = { _, chapter -> chapter.idx }) { index, chapter ->
            TrackRow(
                leading = (index + 1).toString(),
                title = chapter.title.ifBlank { stringResource(TvR.string.now_playing_chapter_of, index + 1, chapters.size) },
                trailing = Durations.clock(chapter.startMs),
                playing = index == current,
                onClick = { audio.seekTo(chapter.startMs) },
            )
        }
    }
}

@Composable
private fun PanelTitle(text: String) {
    Text(text, style = Antresol.typography.sectionTitle, modifier = Modifier.height(32.dp))
}

@Composable
private fun PanelMessage(text: String) {
    Text(text, style = Antresol.typography.body, color = AntresolColors.LabelSecondary, modifier = Modifier.padding(top = 16.dp).fillMaxWidth())
}

private fun speedLabel(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().trimEnd('0')) + "×"

@Composable
private fun sleepLabel(option: SleepTimer, isBook: Boolean): String = when (option) {
    SleepTimer.Off -> stringResource(R.string.sleep_off)
    SleepTimer.EndOfItem -> stringResource(if (isBook) TvR.string.sleep_end_of_chapter else TvR.string.sleep_end_of_song)
    else -> stringResource(TvR.string.sleep_minutes, option.minutes)
}

/** Left/Right on the music seek bar move by this much. */
private const val MUSIC_STEP_MS = 10_000L
