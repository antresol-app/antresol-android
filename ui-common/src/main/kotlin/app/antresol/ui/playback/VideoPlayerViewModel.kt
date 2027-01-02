package app.antresol.ui.playback

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.util.EventLogger
import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.attempt
import app.antresol.core.family.Family
import app.antresol.core.family.OwnMarkReturn
import app.antresol.core.family.OwnMarkStart
import app.antresol.core.family.returnToOwnMark
import app.antresol.core.family.familyApi
import app.antresol.core.model.AudioTrack
import app.antresol.core.model.asChoice
import app.antresol.core.model.TrackPrefs
import app.antresol.core.playback.ChosenTracks
import app.antresol.core.playback.SubtitleChoice
import app.antresol.core.playback.TrackPicker
import app.antresol.core.playback.forInterface
import app.antresol.core.model.DialogueState
import app.antresol.core.model.EnhanceDialogue
import app.antresol.core.model.AutoSkip
import app.antresol.core.model.AutoSkipRequest
import app.antresol.core.model.FamilyMember
import app.antresol.core.playback.AudioMenu
import app.antresol.core.model.EpisodeCard
import app.antresol.core.model.FileInfo
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.model.PlayMode
import app.antresol.core.model.PlayResponse
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.model.Progress
import app.antresol.core.model.Quality
import app.antresol.core.model.QualityInfo
import app.antresol.core.model.SubTrack
import app.antresol.core.playback.CodecSupport
import app.antresol.core.playback.Episodes
import app.antresol.core.playback.PendingWrites
import app.antresol.core.playback.PlaybackReporter
import app.antresol.core.playback.PlaybackTiming
import app.antresol.core.playback.Resume
import app.antresol.core.playback.SkipAction
import app.antresol.core.playback.SkipNote
import app.antresol.core.playback.SkipPill
import app.antresol.core.playback.SkipSegments
import app.antresol.core.playback.SkipTracker
import app.antresol.core.playback.SubtitleFetch
import app.antresol.core.playback.SubtitlePart
import app.antresol.core.playback.VideoSession
import app.antresol.core.playback.VideoSource
import app.antresol.core.playback.WebVtt
import app.antresol.core.playback.playbackApi
import app.antresol.core.playback.videoApi
import app.antresol.core.ways.PlaybackDisplay
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayInstead
import app.antresol.core.ways.WayNext
import app.antresol.core.ways.WayOutcome
import app.antresol.core.ways.WayPlayback
import app.antresol.core.ways.WaysController
import app.antresol.core.ways.WaysSource
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.inputPlaybackApi
import app.antresol.core.ways.inputVideoApi
import app.antresol.core.model.SendBody
import app.antresol.ui.sendto.SendPayload
import app.antresol.core.ways.waysApi
import app.antresol.core.ways.wayPlaybackApi
import app.antresol.ui.R
import app.antresol.ui.family.OwnMarkAddons
import app.antresol.ui.family.FamilyModel
import app.antresol.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/** How the player picks its start position. */
enum class ResumeMode {
    /** Ask "Resume from 12:34?" when there is saved progress (episode cards, detail rows: the person picked this very item). */
    Ask,

    /** Continue from saved progress without asking (Resume buttons, Continue Watching: the app chose what plays). */
    Resume,

    /**
     * Continue from saved progress without asking, as [Resume], but the person picked this very item (an episode's own page):
     * of the family only those who are in it count, not those elsewhere in its series.
     */
    Picked,

    /**
     * Continue from saved progress, the place having been chosen by hand already (a family jump copied it into this profile's
     * own progress): nothing is asked, whoever else of the family is where.
     */
    Chosen,

    /** Start at 0 ("Play from Beginning"). */
    FromStart,
}

/** What the player screen shows. */
sealed interface PlayerPhase {
    data object Loading : PlayerPhase
    /**
     * "Resume from 12:34?" with [positionMs] this profile's own place, and (the TV, [VideoPlayerOptions.familyResume]) the
     * [family] places offered beside it, most recent first: a row each, chosen with [VideoPlayerViewModel.chooseFamily].
     * Without an own place of its own (a first time) the first row just plays and nothing starts over.
     */
    data class AskResume(
        val positionMs: Long,
        val family: List<FamilyMember> = emptyList(),
        /**
         * A Family member whose place the Family's watching moved: its own mark, offered under the Family's place («Моя отметка ·
         * С1, Э2 0:43», chosen with [VideoPlayerViewModel.chooseOwnMark]); null for anyone else.
         */
        val own: OwnMarkReturn? = null,
    ) : PlayerPhase {
        /** This profile has somewhere to continue from (else the first row is a plain «Смотреть» and nothing starts over). */
        val hasOwnPlace: Boolean get() = positionMs >= VideoPlayerViewModel.RESUME_PROMPT_MIN_MS
    }
    data object Playing : PlayerPhase

    /** The next episode; [secondsLeft] counts down to autoplay, null when autoplay is off. */
    data class UpNext(val episode: EpisodeCard, val secondsLeft: Int?) : PlayerPhase
    data class Failed(val error: Throwable) : PlayerPhase

    /** Played to the end with nothing after it: the screen closes. */
    data object Finished : PlayerPhase
}

/** The item has no playable file, or the player gave up on the stream. */
class PlaybackUnavailableException(cause: Throwable? = null) : Exception(cause)

/** `/api/play` answered 429: the profile already streams on as many devices as it may. */
class StreamLimitException(cause: ApiException) : Exception(cause)

/** What differs between the TV and the phone player. */
class VideoPlayerOptions(
    /** `/api/play` quality for the first open (the user's setting). */
    val defaultQuality: String = Quality.AUTO,
    /** ISO 639-1 subtitle language to turn on when a video starts, "" for none. */
    val subtitleLanguage: String = "",
    /** Start the next episode after the Up Next countdown. */
    val autoplayNext: () -> Boolean = { true },
    /**
     * When a film or episode starts and another profile of the family has a place in it that this profile's own is not
     * near, ask where to start, with a row for each (the TV). The phone's player leaves it off and asks only as before.
     */
    val familyResume: Boolean = false,
    /** A kid profile: the server is asked how much of the day is left, and the viewer is told before it runs out. */
    val isKid: Boolean = false,
)

/**
 * Plays one movie or episode (and the following episodes) with ExoPlayer, following the spec's
 * video flow: `/api/play` with the device caps, direct or HLS via `?mk=`, HLS keepalive and stop,
 * progress every 10 s and on every pause/exit, `replaceSession` for seeks before the HLS start, audio
 * track and quality changes, side-loaded WebVTT subtitles shifted to the HLS start, and recovery
 * when the server drops the session or the device fails to decode. ExoPlayer lives here so it
 * survives recomposition. Shared by the TV and phone players; each keeps its own controls.
 *
 * With a [way] (a video an addon serves, see [WayPlayback]) it plays that instead of a library
 * item: an input through the core's input player (the same session, caps, tracks and recovery as a
 * file), a stream the addon serves itself directly, reporting its position to the addon.
 *
 * What it is at is kept in its screen's saved state ([PlayingNow]): made again after the process was killed, it goes on with
 * that from the progress the server has, asking nothing, and what it was launched with no longer counts.
 */
@androidx.annotation.OptIn(UnstableApi::class)
open class VideoPlayerViewModel(
    private val context: Context,
    client: AntresolClient,
    private val appScope: CoroutineScope,
    itemId: Long,
    resume: ResumeMode,
    private val options: VideoPlayerOptions,
    /** Final writes and session stops, awaited by screens that show progress. */
    private val pendingWrites: PendingWrites,
    private val way: WayPlayback? = null,
    /** The addons' ways of the session: with it a way's stream offers «Audio & source…» (its own choice again). */
    waysSource: WaysSource? = null,
    /** Starts there, asking nothing (a place sent to this TV, «Продолжить на TV»). */
    private val firstStartAtMs: Long? = null,
    /** The first start may offer a Family member's own mark: not when the page that started it offered it itself. */
    private val asksOwnMark: Boolean = true,
    /** The addons' ways of the session: «Моя отметка» puts back the history of those that play the title too. */
    private val ownMarkWays: WaysSource? = waysSource,
    /** The saved state of its screen; null: nothing is kept (a test). */
    savedState: SavedStateHandle? = null,
) : ViewModel() {
    /**
     * The client for every call of this player (sessions, keepalives, progress, media key, subtitles),
     * pinned to the profile that started it: stops and final writes after a profile switch still count.
     */
    private val client: AntresolClient = client.pinned()

    val player: ExoPlayer = buildPlayer()

    private val playingNow = savedState?.let(::PlayingNow)

    /** What the player before this one was at when its process was killed; null: this is the first. */
    private val restored = playingNow?.read()

    var phase: PlayerPhase by mutableStateOf(PlayerPhase.Loading)
        private set

    /** The movie or episode being played (after a series id was resolved to its episode). */
    var item: ItemDetail? by mutableStateOf(null)
        private set

    /** The episode after the current one, for the "Next Episode" button and autoplay. */
    var nextEpisode: EpisodeCard? by mutableStateOf(null)
        private set

    var source: VideoSource? by mutableStateOf(null)
        private set

    var isPlaying: Boolean by mutableStateOf(false)
        private set

    var isBuffering: Boolean by mutableStateOf(false)
        private set

    /** Playing or about to play (buffering); false while paused. Drives the Play/Pause button. */
    var playWhenReady: Boolean by mutableStateOf(false)
        private set

    /** A stream is being reopened (seek before the HLS start, audio or quality change). */
    var isSwitching: Boolean by mutableStateOf(false)
        private set

    /** File position shown by the controls; during a pending seek or a preview, its target. */
    var positionMs: Long by mutableLongStateOf(0)
        private set

    var bufferedMs: Long by mutableLongStateOf(0)
        private set

    /**
     * The length of the video the controls show: the answer's or the file's, else what the player reads off the stream
     * ([learnDuration]), else 0 (not known: the controls draw no scale).
     */
    var durationMs: Long by mutableLongStateOf(0)
        private set

    /** The length the answer or the file said (0: it did not, and [learnDuration] takes the player's). */
    private var statedDurationMs = 0L

    var selectedSubtitle: SubTrack? by mutableStateOf(null)
        private set

    /** A string resource to show briefly (subtitle download failed); the screen clears it. */
    var notice: Int? by mutableStateOf(null)

    /**
     * The skip pill of the segment playing (recap, intro, credits; see [SkipTracker]), or null. A
     * [SkipPill.Skip] that is not [SkipPill.Skip.alone] shows only with the controls.
     */
    var skipPill: SkipPill? by mutableStateOf(null)
        private set

    /** A recap or intro skipped by itself («Вступление пропущено · Вернуть»), for a few seconds. */
    var skipNote: SkipNote? by mutableStateOf(null)
        private set

    /** The profile's «Пропускать сам» (`/api/me/playback-prefs`; all off on older servers). */
    var autoSkip: AutoSkip by mutableStateOf(AutoSkip())
        private set

    /** The file has skip segments: the «Пропускать сам» menu is offered. */
    var hasSkipSegments: Boolean by mutableStateOf(false)
        private set

    /**
     * The audio menu: the file's tracks, the voice-over files beside it and the cleaned ones
     * («Очищено», each under its source), as the server lists them (see [AudioMenu.order]).
     */
    val audioTracks: List<AudioTrack> get() = AudioMenu.order(source?.play?.audio.orEmpty())
    val selectedAudioIndex: Int? get() = source?.play?.audioIndex

    /** The audio menu with «Очищенный перевод» as a switch on the chosen voice (see [AudioMenu.cleanedSwitch]). */
    val audioMenu: AudioMenu.CleanedSwitch get() = AudioMenu.cleanedSwitch(source?.play?.audio.orEmpty(), selectedAudioIndex)

    /** «Усиление диалогов» of the track that plays; null: no switch. */
    val dialogue: DialogueState? get() = source?.play?.dialogue
    val subtitleTracks: List<SubTrack> get() = source?.play?.subtitles.orEmpty().filter { it.url != null }
    val quality: String get() = source?.play?.quality?.selected?.ifEmpty { null } ?: Quality.AUTO

    /**
     * «Экономия трафика» is on for this device: the core's qualities are asked at 480p whatever the menu says
     * (see [app.antresol.core.playback.DataSaver]), so the quality menu offers that one only. A stream an addon
     * serves keeps its own menu.
     */
    val dataSaver: Boolean get() = client.dataSaverOn && wayDirect == null

    /**
     * The quality menu has something to choose. A file or an input of the core: always (the core's qualities). A
     * stream the addon serves itself: only the qualities its answer lists ([wayQualities]).
     */
    val canChooseQuality: Boolean get() = wayDirect == null || wayQualities.isNotEmpty()

    /**
     * The qualities of the stream an addon serves itself, by the addon's own names, that it can play again (two
     * or more, and a `ref` to play one with); empty for anything else. [quality] is the one that plays.
     */
    val wayQualities: List<String> get() = wayDirect?.play?.qualityChoice.orEmpty()

    /** The way being played (what `way` was, then what «Audio & source…» replaced it with); null: a library item. */
    var currentWay: WayPlayback? by mutableStateOf(way)
        private set

    /** The way's own step-by-step choice (a way's stream): its picker is [ways]' `picker`; null for a library item. */
    val ways: WaysController? = if ((way?.call != null || restored is PlayingNow.Subject.Way) && waysSource != null) {
        WaysController(this.client.waysApi(), waysSource, viewModelScope, { wayMaxHeight() })
    } else {
        null
    }

    /** The way that plays has drawn its first picture. */
    private var pictureShown by mutableStateOf(false)

    /** The stream offered beside a slow start while it has no picture; null: no button. */
    val instead: WayInstead? get() = currentWay?.call?.instead?.takeIf { !pictureShown }

    /** The stream can offer «Audio & source…»: the choice of the way that made it. */
    val canChooseSource: Boolean get() = ways != null && currentWay?.call != null

    /**
     * Something besides the server's own lists to show in the audio menu: the tracks of an addon's stream that its
     * answer lists none of (ExoPlayer's own), and «Audio & source…».
     */
    val hasExtraAudioMenu: Boolean get() = canChooseSource || (audioTracks.isEmpty() && streamAudio.size > 1)

    /** The same for the subtitle menu: the subtitles inside an addon's stream, when its answer lists none. */
    val hasExtraSubtitleMenu: Boolean get() = subtitleTracks.isEmpty() && streamText.isNotEmpty()

    /** The audio tracks inside the stream an addon serves (ExoPlayer's); [AudioTrack.index] is their order. */
    var streamAudio: List<AudioTrack> by mutableStateOf(emptyList())
        private set

    /** The order of the one of [streamAudio] that plays, or -1. */
    var streamAudioSelected: Int by mutableIntStateOf(-1)
        private set

    /** The subtitles inside the stream an addon serves (ExoPlayer's), [SubTrack.index] their order. */
    var streamText: List<SubTrack> by mutableStateOf(emptyList())
        private set

    /** The order of the one of [streamText] that shows, or -1. */
    var streamTextSelected: Int by mutableIntStateOf(-1)
        private set

    /** A sentence to show briefly (what a way said, or why the choice of one failed); the screen clears it. */
    var noticeText: String? by mutableStateOf(null)

    private var currentItemId = itemId

    private val familyApi = client.familyApi()

    /** «Семья»: where the other profiles are in the item that plays (a library item; an addon's stream is none). */
    val family = FamilyModel(familyApi, viewModelScope)

    /** The profiles that are somewhere in the item that plays (not finished, with a position): the «Семья» menu lists them. */
    val familyHere: List<FamilyMember> get() = family.members.filter { it.itemId == currentItemId && !it.finished && it.positionMs > 0 }

    fun familyPhoto(m: FamilyMember): String? = client.urls.image(m.photo)

    /**
     * Continues from [m]'s place: their position becomes this profile's own first (never the other way round), then the
     * player goes there: a seek in this item, or the next episode / another episode from its start / its saved place.
     */
    fun jumpToFamily(m: FamilyMember) = family.jump(m) { place ->
        if (place.itemId == currentItemId && !place.next) {
            seekTo(place.positionMs)
        } else {
            if (silent == 0 && watcher?.onNextItem(place.itemId) == true) return@jump
            finishCurrent()
            start(place.itemId, if (place.next) ResumeMode.FromStart else ResumeMode.Resume)
        }
    }

    private var wayDirect: WayPlayback.Direct? by mutableStateOf(null)

    /** The quality picked in the menu of an addon's stream: kept when its link is made again (a stale one). */
    private var wayQuality: String? = null
    private var streamAudioChoice: Int? = null
    private var streamTextChoice: Int? = null
    private var endedPlayback = false
    private var pendingFile: FileInfo? = null
    private var session: VideoSession? = null
    private var reporter: PlaybackReporter? = null
    private val rawSubtitles = HashMap<String, String>()

    /** The text of each track in [rawSubtitles] the player was last given (the file written for it): behind [rawSubtitles] while the server delivers a track in parts. */
    private val loadedSubtitles = HashMap<String, String>()

    /** The subtitle URLs whose text in [rawSubtitles] is the whole track (the server may answer with the cues extracted so far). */
    private val wholeSubtitles = HashSet<String>()
    private var skip: SkipTracker? = null
    private var skipNoteJob: Job? = null

    // Per player, so a closing player never deletes the files of the next one.
    private val subtitleDir = File(context.cacheDir, "subtitles/${UUID.randomUUID()}")
    private var pendingSeekMs: Long? = null

    /** A target the controls show without seeking yet (TV scrubbing); the position ticks do not move it. */
    private var previewMs: Long? = null
    private var backgrounded = false
    private var pendingReopen: ReopenRequest? = null
    private var lastFileMs = 0L
    private var suspendedAtMs: Long? = null

    /** Where the player stood on the last return from the background: not news to the server, see [PlaybackReporter.standing]. */
    private var standingMs: Long? = null

    /** The reporter that was to write [standingMs]. */
    private var standingBy: PlaybackReporter? = null
    private var recoveries = 0
    private var released = false
    private var startJob: Job? = null

    /**
     * The start under way, as it was asked (this item or this run, from here): [retry] makes it again when it fails. null once
     * a stream has opened: then that stream is what is tried again.
     */
    private var pendingStart: (() -> Unit)? = null
    private var reopenJob: Job? = null
    private var switchJob: Job? = null
    private var seekJob: Job? = null
    private var subtitleJob: Job? = null
    private var upNextJob: Job? = null

    /** The search for what plays after the current item or way ([nextEpisode]); another start ends it. */
    private var nextWayJob: Job? = null

    /**
     * The run of the episode after the one a way's stream plays ([nextEpisode] is its card): an addon's stream has no
     * library item to ask for its next one, so it is found in the title's episode guide ([findWayNext]).
     */
    private var nextWayCall: WayCall? = null
    private var healthyJob: Job? = null

    /** HLS stops in flight; a new `/api/play` waits for them, so the profile never briefly holds three sessions. */
    private var stopping: Job? = null
    private var remembering: Job? = null

    private val deviceTracks = DeviceTrackChoice(context)

    /** The title (a series, a film, a way's show) [chosenTracks] and the series part of [savedTracks] belong to. */
    private var tracksTitle = ""

    /** What was picked by hand in this player for that title. */
    private var chosenTracks = ChosenTracks()

    /** The server's last `track-prefs` answer: it serves the next episode too when that one's cannot be read. */
    private var savedTracks: TrackPrefs? = null

    /** The answer for the item that starts (its id), waited for before its first stream. */
    private var trackPrefsLoad: Pair<Long, Deferred<TrackPrefs?>>? = null

    /** The subtitles [preselectSubtitle] asked for last: shown, or still on their way. */
    private var autoSubtitle: SubTrack? = null

    /** The finer ticks of a pill that is filling towards an automatic skip. */
    private var fillJob: Job? = null

    /** The final write and stop for this player started ([close]). */
    private var closed = false

    /** The position clock: runs only while the video plays or loads to play in front (see [syncTicker]). */
    private val ticker = Ticker(viewModelScope, TICK_MS, ::tick)

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            pictureShown = true
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            if (playing) pictureShown = true
            isPlaying = playing
        }

        // Any change (play, pause, a seek, buffering) goes through here once the other callbacks are done.
        override fun onEvents(player: Player, events: Player.Events) = syncTicker()

        override fun onPlaybackStateChanged(state: Int) {
            isBuffering = state == Player.STATE_BUFFERING
            when (state) {
                Player.STATE_READY -> markHealthyLater()
                Player.STATE_ENDED -> onEnded()
                else -> Unit
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            this@VideoPlayerViewModel.playWhenReady = playWhenReady
            // Every pause saves: the user's, headphones unplugged, audio focus lost to a call.
            if (!playWhenReady) viewModelScope.launch { reporter?.flush() }
            // The viewer's (or a headset's, a call's): not the end of the file, not the player's own load or switch.
            if (silent == 0 && phase == PlayerPhase.Playing && !isSwitching && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                watcher?.onPlayWhenReady(playWhenReady)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.isUnauthorized) {
                // The media key died: its device session was revoked or deleted. Drop the key, and let
                // an authenticated call report the 401 so the app returns to the profile picker.
                appScope.launch {
                    this@VideoPlayerViewModel.client.mediaKeys.invalidate()
                    attempt { this@VideoPlayerViewModel.client.me() }
                }
            }
            recover(error)
        }

        override fun onTracksChanged(tracks: Tracks) {
            applyTextSelection()
            applyAudioSelection()
            applyStreamAudio()
            refreshStreamTracks(tracks)
        }
    }

    init {
        player.addListener(listener)
        when {
            restored is PlayingNow.Subject.Item -> start(restored.id, ResumeMode.Resume)
            restored is PlayingNow.Subject.Way -> runWay(restored.call)
            way != null -> startWay(way)
            itemId > 0 -> start(itemId, resume, askFamily = options.familyResume, askOwn = true, startAtMs = firstStartAtMs)
            // A way's stream that outlived its process and whose run is not known: there is nothing to play.
            else -> phase = PlayerPhase.Finished
        }
        ways?.let { controller -> viewModelScope.launch { controller.outcomes.collect(::onWayOutcome) } }
        loadAutoSkip()
        if (options.isKid) viewModelScope.launch { warnOfScreenTime() }
    }

    /**
     * «Экранное время» of a kid: while something plays, asks what is left, and says it once when it is little. The end
     * itself is the server's: it refuses the stream, in words of its own.
     */
    private suspend fun warnOfScreenTime() {
        while (true) {
            if (player.playWhenReady && phase == PlayerPhase.Playing) {
                val video = attempt { client.screenTime() }?.takeIf { it.limited }?.video
                val left = video?.remainingSec
                if (video?.allowed == true && left != null && left <= SCREEN_TIME_WARN_SEC) {
                    val minutes = ((left + 59) / 60).toInt().coerceAtLeast(1)
                    noticeText = context.resources.getQuantityString(R.plurals.player_screen_time_left, minutes, minutes)
                    return
                }
                delay(SCREEN_TIME_POLL_MS)
            } else {
                delay(TICK_MS)
            }
        }
    }

    // region Starting

    /**
     * Opens [itemId] (a series or season plays one of its episodes). With [askFamily] (the first start of a TV player) the
     * resume prompt also appears when somebody else of the family is somewhere this profile is not, whether [mode] asks or
     * resumes; never when the place was chosen already ([ResumeMode.FromStart], [ResumeMode.Chosen], [startAtMs]: starts
     * there), and the next episode and a family jump in the player do not pass [askFamily] at all.
     * Family members in another episode count only when the app chose the episode (a series or season, or [ResumeMode.Resume]);
     * an episode the person picked ([ResumeMode.Ask], [ResumeMode.Picked]) has only those who are in that very episode.
     * [askOwn] (the first start of any player, the phone's too) offers a Family member's own mark on the same terms.
     */
    private fun start(itemId: Long, mode: ResumeMode, askFamily: Boolean = false, startAtMs: Long? = null, askOwn: Boolean = askFamily) {
        startJob?.cancel()
        phase = PlayerPhase.Loading
        standingMs = null
        pendingStart = { start(itemId, mode, askFamily, startAtMs, askOwn) }
        playingNow?.keep(itemId)
        startJob = viewModelScope.launch {
            try {
                // Neither depends on the item's details, so both start alongside that request: the
                // codec list (kept after its first use) and the resume point of [itemId] itself.
                launch(Dispatchers.Default) { runCatching { DeviceCaps.current(context) } }
                val early: Deferred<Result<Progress>>? = if (mode == ResumeMode.FromStart || startAtMs != null) {
                    null
                } else {
                    async {
                        try {
                            Result.success(client.progress(itemId))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    }
                }
                var detail = client.item(itemId)
                if (detail.kind == Kind.SERIES || detail.kind == Kind.SEASON) {
                    val episode = Episodes.toPlay(detail) ?: throw PlaybackUnavailableException()
                    detail = client.item(episode.id)
                }
                val file = detail.files.firstOrNull() ?: throw PlaybackUnavailableException()
                item = detail
                currentItemId = detail.id
                playingNow?.keep(detail.id)
                family.load(detail.id)
                tracksFor("item:${detail.seriesId ?: detail.id}")
                trackPrefsLoad = detail.id to viewModelScope.async { loadTrackPrefs(detail.id) }
                val others = if (askFamily && mode != ResumeMode.FromStart && mode != ResumeMode.Chosen && startAtMs == null) {
                    async { familyOnStart(detail, acrossEpisodes = mode == ResumeMode.Resume || detail.id != itemId) }
                } else {
                    null
                }
                findNextEpisode(detail)
                // A series or season plays one of its episodes: the early answer is not that episode's.
                val asked = early?.takeIf { detail.id == itemId }
                if (asked == null) early?.cancel()
                var savedProgress: Progress? = null
                val saved = when {
                    startAtMs != null -> startAtMs
                    mode == ResumeMode.FromStart -> 0L
                    asked != null -> savedPositionMs(detail, file) { asked.await().getOrThrow().also { savedProgress = it } }
                    else -> savedPositionMs(detail, file) { client.progress(detail.id).also { savedProgress = it } }
                }
                val own = if (askOwn && asksOwnMark && mode != ResumeMode.FromStart && mode != ResumeMode.Chosen && startAtMs == null) {
                    ownMarkOnStart(detail, savedProgress, acrossEpisodes = mode == ResumeMode.Resume || detail.id != itemId)
                } else {
                    null
                }
                val offered = others?.await()?.let { Family.resumeCandidates(it, detail.id, saved) }.orEmpty()
                if (offered.isNotEmpty() || own != null) {
                    pendingFile = file
                    phase = PlayerPhase.AskResume(saved, offered, own)
                } else if (mode == ResumeMode.Ask && saved >= RESUME_PROMPT_MIN_MS) {
                    pendingFile = file
                    phase = PlayerPhase.AskResume(saved)
                } else {
                    begin(file, saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            }
        }
    }

    /**
     * Where each other profile is in what starts: in the item itself, and with [acrossEpisodes] (the app chose the episode) for
     * an episode in its series, so another episode of it shows too. Nothing when the call fails or takes over [FAMILY_ASK_MS]:
     * the player never waits long for this.
     */
    private suspend fun familyOnStart(detail: ItemDetail, acrossEpisodes: Boolean): List<FamilyMember> = try {
        val id = if (detail.kind == Kind.EPISODE && acrossEpisodes) detail.seriesId ?: detail.id else detail.id
        withTimeoutOrNull(FAMILY_ASK_MS) { familyApi.members(id) }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * A Family member's own mark in what starts: the movie's or episode's own (from its saved progress), else, when the app chose
     * the episode ([acrossEpisodes]), the series' (the episode it was left at). Null for anyone else; the series' answer is
     * not waited for longer than [FAMILY_ASK_MS].
     */
    private suspend fun ownMarkOnStart(detail: ItemDetail, saved: Progress?, acrossEpisodes: Boolean): OwnMarkReturn? {
        if (detail.kind != Kind.MOVIE && detail.kind != Kind.EPISODE) return null
        OwnMarkReturn.library(saved, detail.id, detail.seriesId)?.let { return it }
        val seriesId = detail.seriesId?.takeIf { acrossEpisodes && detail.kind == Kind.EPISODE } ?: return null
        val series = try {
            withTimeoutOrNull(FAMILY_ASK_MS) { client.progress(seriesId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return OwnMarkReturn.library(series, seriesId, seriesId)
    }

    /**
     * «Моя отметка»: what the Family wrote over this profile's place goes back to its own mark (the library's, and that of the
     * addons that play the title too), then the mark's episode plays from there; a finished one plays the series on. A refusal
     * is the error screen.
     */
    fun chooseOwnMark() {
        val prompt = phase as? PlayerPhase.AskResume ?: return
        val own = prompt.own ?: return
        pendingFile = null
        phase = PlayerPhase.Loading
        startJob = viewModelScope.launch {
            try {
                val back = withOwnAddons(own)
                when (val next = client.returnToOwnMark(back)) {
                    is OwnMarkStart.Item -> start(next.id, ResumeMode.Chosen, startAtMs = next.positionMs)
                    is OwnMarkStart.Series -> start(next.id, ResumeMode.Chosen)
                    is OwnMarkStart.Way -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            }
        }
    }

    /** [own] with the addons that play its title (by the movie's or the series' TMDB id); as it is when none do. */
    private suspend fun withOwnAddons(own: OwnMarkReturn): OwnMarkReturn {
        val addons = OwnMarkAddons(client, ownMarkWays ?: return own)
        val kind = if (own.seriesId == null) Kind.MOVIE else Kind.SERIES
        // the TMDB id is asked for only when an addon plays such titles at all
        if (addons.addonsFor(WayTarget(kind, 0, inLibrary = true)).isEmpty()) return own
        val tmdbId = try {
            (own.seriesId?.let { client.item(it).tmdbId } ?: item?.tmdbId)?.takeIf { it > 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return own
        return addons.withAddons(own, WayTarget(kind, tmdbId, inLibrary = true))
    }

    /**
     * The answer to a family row of the resume prompt: their place becomes this profile's own (the server copies it; theirs
     * is never written), then their item plays from it. When the server refuses (they went on or finished meanwhile) the
     * player goes to their place all the same, with no error.
     */
    fun chooseFamily(member: FamilyMember) {
        val file = pendingFile ?: return
        if (phase !is PlayerPhase.AskResume) return
        pendingFile = null
        phase = PlayerPhase.Loading
        pendingStart = { start(member.itemId, ResumeMode.Resume, startAtMs = member.positionMs) }
        startJob = viewModelScope.launch {
            try {
                try {
                    familyApi.adopt(member.itemId, member.userId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Their place is used anyway.
                }
                if (member.itemId == currentItemId) begin(file, member.positionMs) else start(member.itemId, ResumeMode.Resume, startAtMs = member.positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            }
        }
    }

    /** The answer to the resume prompt. */
    fun chooseResume(resume: Boolean) {
        val prompt = phase as? PlayerPhase.AskResume ?: return
        val file = pendingFile ?: return
        pendingFile = null
        phase = PlayerPhase.Loading
        pendingStart = { start(currentItemId, if (resume) ResumeMode.Resume else ResumeMode.FromStart) }
        startJob = viewModelScope.launch {
            try {
                begin(file, if (resume) prompt.positionMs else 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            }
        }
    }

    /**
     * The resume point from `/api/progress`; if that fails, the watched fraction the item came with.
     * Starting at 0 instead would overwrite the server's resume point with the first progress write.
     */
    private suspend fun savedPositionMs(
        detail: ItemDetail,
        file: FileInfo,
        progress: suspend () -> Progress = { client.progress(detail.id) },
    ): Long = try {
        (Resume.videoStartSec(progress()) * 1000).toLong()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val fraction = detail.progress.takeIf { it > 0.0 && it < 1.0 } ?: 0.0
        (fraction * (file.durationMs ?: 0L)).toLong()
    }

    private fun findNextEpisode(detail: ItemDetail) {
        nextWayJob?.cancel()
        nextWayCall = null
        nextEpisode = null
        val seriesId = detail.seriesId ?: return
        if (detail.kind != Kind.EPISODE) return
        nextWayJob = viewModelScope.launch {
            nextEpisode = try {
                Episodes.after(client.item(seriesId), detail.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    private suspend fun begin(file: FileInfo, startMs: Long) {
        // Before the first stream: it is asked for in the voice it starts with, not opened a second time.
        trackPrefsLoad?.takeIf { it.first == currentItemId }?.second?.await()?.let { savedTracks = it }
        val voice = TrackPicker.startAudio(file.audio, savedTracks, chosenTracks, deviceTracks.audio)
        beginStream(
            startMs = startMs,
            fallbackDurationMs = file.durationMs ?: 0L,
            reportApi = client.playbackApi(),
            reportItemId = currentItemId,
            newSession = { caps ->
                VideoSession(
                    client.videoApi(), file.id, caps,
                    quality = options.defaultQuality, audioIndex = voice?.index, audioSrc = voice?.src?.ifEmpty { null },
                )
            },
        )
    }

    /** A video of [title] starts: what was picked or read for another one does not come along (the profile's languages do). */
    private fun tracksFor(title: String) {
        if (title == tracksTitle) return
        tracksTitle = title
        chosenTracks = ChosenTracks()
        savedTracks = savedTracks?.copy(series = null)
    }

    /**
     * The item's `track-prefs`, asked after the choices still being sent; null when it cannot be read in
     * [TRACK_PREFS_WAIT_MS] (or the server has no such call).
     */
    private suspend fun loadTrackPrefs(itemId: Long): TrackPrefs? = withTimeoutOrNull(TRACK_PREFS_WAIT_MS) {
        remembering?.join()
        attempt { client.trackPrefs(itemId) }
    }?.let { it.copy(prefs = it.prefs.forInterface(client.serverLanguage)) }

    /**
     * Opens a stream through a [VideoSession] built by [newSession] (a library file, or an input of
     * the core's input player), reports to [reportApi], and plays it from [startMs].
     */
    private suspend fun beginStream(
        startMs: Long,
        fallbackDurationMs: Long,
        reportApi: app.antresol.core.playback.PlaybackApi,
        reportItemId: Long,
        newSession: (PlaybackCaps) -> VideoSession,
    ) {
        releaseStream()
        // Enumerating codecs can take hundreds of ms on a slow device: keep it off the main thread.
        val caps = withContext(Dispatchers.Default) { DeviceCaps.current(context) }
        val newSession = newSession(caps)
        session = newSession
        selectedSubtitle = null
        rawSubtitles.clear()
        loadedSubtitles.clear()
        wholeSubtitles.clear()
        var opened = openOrStop(newSession) { newSession.open(startMs) }
        // An addon's input lists its tracks only once opened: the voice picked by hand is asked for before anything plays.
        if (currentWay != null) {
            val voice = TrackPicker.startAudio(opened.play.audio, null, chosenTracks, null)
            if (voice != null && voice.index != opened.play.audioIndex) {
                opened = openOrStop(newSession) { newSession.open(startMs, audioIndex = voice.index, audioSrc = voice.src.ifEmpty { null }) }
            }
        }
        val duration = opened.play.durationMs.takeIf { it > 0 } ?: fallbackDurationMs
        stateDuration(duration)
        reporter = PlaybackReporter(
            api = reportApi,
            scope = viewModelScope,
            itemId = reportItemId,
            durationMs = duration,
            positionMs = ::reportedPositionMs,
            isPlaying = { !released && player.isPlaying },
            onSessionLost = ::onSessionLost,
        ).also {
            standingMs?.let { at -> it.standing(at, standingBy?.unsavedSince) }
            it.start(opened.session)
        }
        preselectSubtitle(opened)
        resetSkip(SkipTracker(opened.play.segments))
        load(opened, opened.timeline.initialPlayerSeekMs, playWhenReady = !backgrounded)
        pendingStart = null
        phase = PlayerPhase.Playing
        // Opened while in the background: give the HLS slot back until the app returns.
        if (backgrounded) suspendStream(resumeAtMs = startMs)
    }

    // region Ways

    /** Plays [way] from [startAtMs], else from where its answer says. */
    private fun startWay(way: WayPlayback, startAtMs: Long? = null) {
        startJob?.cancel()
        phase = PlayerPhase.Loading
        pendingStart = { startWay(way, startAtMs) }
        currentWay = way
        pictureShown = false
        val target = way.call?.target
        tracksFor(target?.let { "way:${it.kind}:${it.tmdbId.takeIf { id -> id > 0 } ?: it.ref ?: it.title}" } ?: "way:${way.display.title}")
        playingNow?.keep(way.call)
        item = way.display.toItem(context)
        findWayNext(way)
        startJob = viewModelScope.launch {
            try {
                when (way) {
                    is WayPlayback.Input -> startInput(way, startAtMs)
                    is WayPlayback.Direct -> openDirect(way, startMs = startAtMs ?: (way.play.startSec * 1000).toLong())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            }
        }
    }

    /**
     * The episode after the one [way] plays, when it plays an episode of a series: the next aired one of the title's
     * episode guide. Its card is [nextEpisode] (the player's «Next Episode» and «Up Next»); [playNext] runs the way
     * for it. Nothing for a film, and nothing when the guide cannot be read.
     */
    private fun findWayNext(way: WayPlayback) {
        nextWayJob?.cancel()
        nextWayCall = null
        nextEpisode = null
        // Without a TMDB id (a catalogue title) there is no episode guide to find the next one in.
        val call = way.call?.takeIf { it.target.kind == Kind.SERIES && it.target.tmdbId > 0 } ?: return
        nextWayJob = viewModelScope.launch {
            val entry = try {
                // A way that asks for the season and the episode in its own steps runs without them: the input says.
                val input = if (WayNext.episodeOf(call) == null && way is WayPlayback.Input) client.inputInfo(way.id).title else null
                val (season, episode) = WayNext.episodeOf(call, input) ?: return@launch
                playingNow?.keep(call.copy(season = season, episode = episode))
                WayNext.after(client.episodeGuide(Kind.SERIES, call.target.tmdbId).episodes, season, episode, LocalDate.now())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(PLAYER_LOG, "No next episode for the way's stream: ${e.message}")
                null
            } ?: return@launch
            nextWayCall = WayNext.callFor(call, entry)
            val code = context.getString(R.string.way_episode_code, entry.season, entry.number)
            nextEpisode = EpisodeCard(
                id = 0,
                title = entry.name.ifBlank { code },
                subtitle = if (entry.name.isBlank()) call.target.title else code,
                poster = call.target.poster,
                backdrop = call.target.backdrop,
                seasonNo = entry.season,
                episodeNo = entry.number,
            )
        }
    }

    /**
     * Plays [call] (the episode after a way's stream that ended, or what a killed player was at): a quick run, the release
     * the addon picks (this profile's or the household's choice when it holds the episode, else its best). An answer with
     * nothing to play (the addon cannot pick by itself) ends the player as a stream without a next one does. With [ref]
     * that offer is run, and nothing to play is a failure.
     */
    private fun runWay(call: WayCall, ref: String? = null) {
        startJob?.cancel()
        phase = PlayerPhase.Loading
        pendingStart = { runWay(call, ref) }
        playingNow?.keep(call)
        streamAudioChoice = null
        streamTextChoice = null
        wayQuality = null
        startJob = viewModelScope.launch {
            val next = try {
                WayNext.run(client.waysApi(), call, wayMaxHeight(), ref)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
                return@launch
            }
            if (next == null) {
                phase = if (ref == null) PlayerPhase.Finished else PlayerPhase.Failed(PlaybackUnavailableException())
                return@launch
            }
            startWay(next)
        }
    }

    /**
     * «Play online»: the slow start is given up, its stream let go, and the offered one is run in its place. It is the
     * viewer's pick.
     */
    fun playInstead() {
        val other = instead ?: return
        if (closed || released) return
        startJob?.cancel()
        reopenJob?.cancel()
        switchJob?.cancel()
        finishCurrent()
        isSwitching = false
        currentWay = null
        wayDirect = null
        nextWayJob?.cancel()
        nextEpisode = null
        nextWayCall = null
        runWay(other.call, other.ref)
    }

    /**
     * «Audio & source…»: opens the choice of the way that made this stream, step by step ([ways]' picker), from the
     * position the video is at, so what it picks resumes there ([onWayOutcome]). Nothing happens without a way.
     */
    fun openSourceChoice() {
        val controller = ways ?: return
        val call = currentWay?.call ?: return
        if (phase != PlayerPhase.Playing) return
        controller.start(call.copy(startSec = currentFileMs() / 1000.0), choose = true)
    }

    /** What the choice made: a stream replaces this one where it is; a sentence or a failure is shown. */
    private fun onWayOutcome(outcome: WayOutcome) {
        when (outcome) {
            is WayOutcome.Play -> switchWay(outcome.playback)
            is WayOutcome.Done -> noticeText = outcome.text
            is WayOutcome.Failed -> noticeText = outcome.error.userMessage(context.resources)
        }
    }

    /**
     * Plays [next] (another source, another voice-over: what the way's choice made) in place of the stream that
     * plays, from where that one is. The old one is saved and let go as the new one opens.
     */
    private fun switchWay(next: WayPlayback) {
        if (closed || released) return
        val at = reportedPositionMs()
        // Another voice-over may be what was just chosen in the way's sheet: the one picked before does not override it.
        chosenTracks = chosenTracks.copy(audio = null)
        currentWay = next
        pictureShown = false
        playingNow?.keep(next.call)
        findWayNext(next)
        streamAudioChoice = null
        streamTextChoice = null
        wayQuality = null
        isSwitching = true
        pendingStart = { startWay(next, startAtMs = at) }
        player.pause()
        startJob?.cancel()
        reopenJob?.cancel()
        switchJob?.cancel()
        switchJob = viewModelScope.launch {
            try {
                when (next) {
                    is WayPlayback.Input -> startInput(next, startAtMs = at)
                    is WayPlayback.Direct -> openDirect(next, startMs = at)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            } finally {
                isSwitching = false
            }
        }
    }

    /** The tallest picture this device shows, for a way that picks a quality by it (null: no limit). */
    private suspend fun wayMaxHeight(): Int? = withContext(Dispatchers.Default) {
        runCatching { DeviceCaps.current(context).maxHeight }.getOrNull()
    }

    /** The core's input player: the same session as a file's, with the file's caps, tracks and quality. */
    private suspend fun startInput(input: WayPlayback.Input, startAtMs: Long? = null) {
        wayDirect = null
        val startMs = startAtMs ?: (client.inputInfo(input.id).startSec * 1000).toLong()
        beginStream(
            startMs = startMs,
            fallbackDurationMs = 0L,
            reportApi = client.inputPlaybackApi(input.id),
            reportItemId = 0L,
            // Given up (another stream in its place, the player closed): the server is asked about it no more.
            newSession = { caps ->
                VideoSession(client.inputVideoApi(input.id) { !closed && currentWay === input }, 0L, caps, quality = options.defaultQuality)
            },
        )
    }

    /**
     * A stream the addon serves itself: its URL (and its subtitles) get the media key, the position
     * goes to the addon every few seconds, and the addon's session is closed with the player.
     */
    private suspend fun openDirect(direct: WayPlayback.Direct, startMs: Long) {
        releaseStream()
        val play = direct.play
        wayDirect = direct
        endedPlayback = false
        selectedSubtitle = null
        rawSubtitles.clear()
        loadedSubtitles.clear()
        wholeSubtitles.clear()
        val key = client.mediaKeys.get(Duration.ofMillis((play.durationMs - startMs).coerceAtLeast(0) + DIRECT_KEY_MARGIN_MS))
        val subtitles = play.subtitles.filter { it.url.isNotBlank() }.map { track ->
            SubTrack(
                index = track.index,
                codec = track.codec,
                lang = track.lang,
                title = track.label.ifBlank { track.title },
                external = true,
                url = client.urls.playback(track.url, key),
            )
        }
        // Played like a file the server does not transcode: the player's position is the file's.
        val response = PlayResponse(
            mode = PlayMode.DIRECT,
            url = play.url,
            startSec = startMs / 1000.0,
            durationMs = play.durationMs,
            subtitles = subtitles,
            quality = QualityInfo(selected = play.quality.current, applied = play.quality.current),
        )
        val opened = VideoSource(response, client.urls.playback(play.url, key), playlist = play.isPlaylist)
        stateDuration(play.durationMs)
        reporter = PlaybackReporter(
            api = client.wayPlaybackApi(direct.addonId, direct.request, play.session, direct.call) { endedPlayback },
            scope = viewModelScope,
            itemId = 0L,
            durationMs = play.durationMs,
            positionMs = ::reportedPositionMs,
            isPlaying = { !released && player.isPlaying },
            timing = PlaybackTiming(progressInterval = play.progress.every.coerceAtLeast(MIN_PROGRESS_EVERY_SEC).seconds),
        ).also {
            standingMs?.let { at -> it.standing(at, standingBy?.unsavedSince) }
            it.start(play.session.takeIf { id -> id.isNotBlank() })
        }
        preselectSubtitle(opened)
        resetSkip(null)
        load(opened, opened.timeline.initialPlayerSeekMs, playWhenReady = !backgrounded)
        pendingStart = null
        phase = PlayerPhase.Playing
    }

    /**
     * The media link of a direct stream went stale (410), or «Try Again» after a failure: run the
     * way again with `refresh` and carry on from where it was.
     */
    private fun reopenDirect(direct: WayPlayback.Direct, quality: String? = null) {
        val at = currentFileMs()
        isSwitching = true
        player.pause()
        reopenJob?.cancel()
        reopenJob = viewModelScope.launch {
            try {
                // The ref the last answer gave plays the same stream again, in the quality chosen in the menu
                // (kept for the next stale link); an answer without one is run as it was asked.
                val ref = direct.play.ref?.takeIf { it.isNotBlank() }
                val chosen = (quality ?: wayQuality)?.takeIf { it in direct.play.qualityChoice }
                val request = direct.request.copy(
                    ref = ref ?: direct.request.ref,
                    quick = if (ref != null) null else direct.request.quick,
                    quality = if (ref != null) chosen else null,
                    refresh = true,
                    startSec = at / 1000.0,
                )
                val play = client.wayRun(direct.addonId, request).play ?: throw PlaybackUnavailableException()
                wayQuality = chosen
                openDirect(direct.copy(play = play), startMs = at)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = PlayerPhase.Failed(e)
            } finally {
                isSwitching = false
            }
        }
    }

    /**
     * What «Continue on TV» hands to the TV [deviceKey] ("" asks only whether there is anything): the library title
     * and its place, or the addon's stream with the play-ref of its last answer. null: nothing a TV could play (the
     * core's input player, an addon's stream before its ref came, nothing loaded).
     */
    suspend fun sendPayload(deviceKey: String = ""): SendBody? = withContext(Dispatchers.Main.immediate) {
        // The player is read here (its position): on the main thread whatever thread the caller's coroutine was resumed on
        // (a UI test's effect context resumes it on the thread of the network call that answered).
        val way = when (val current = currentWay) {
            null, is WayPlayback.Input -> current
            // the stream that plays now (its last answer), once it opened: none while another source opens in its place
            is WayPlayback.Direct -> wayDirect?.takeIf { it.addonId == current.addonId && !isSwitching } ?: return@withContext null
        }
        val itemId = if (way == null) item?.id ?: 0L else 0L
        SendPayload.body(deviceKey, itemId, way, reportedPositionMs())
    }

    /** A 410 from the media server: its link is stale. */
    private fun PlaybackException.isStaleMedia(): Boolean =
        generateSequence<Throwable>(this) { it.cause }.any { it is HttpDataSource.InvalidResponseCodeException && it.responseCode == HTTP_GONE }

    // endregion

    /** Stops the reporter and HLS session of a previous attempt (retry after a failed start). */
    private fun releaseStream() {
        if (source != null) lastFileMs = reportedPositionMs()
        val oldReporter = reporter
        val oldSession = session
        reporter = null
        session = null
        source = null
        // A track still on its way belongs to the stream being replaced.
        subtitleJob?.cancel()
        forgetSeek()
        resetSkip(null)
        val orphan = oldSession?.detachSession()?.takeIf { it != oldReporter?.hlsSession }
        if (oldReporter == null && orphan == null) return
        stopInBackground {
            oldReporter?.stop()
            if (orphan != null && oldSession != null) oldSession.stopSession(orphan)
        }
    }

    /**
     * Runs a session stop (or a final write plus stop) on the app scope, so it survives the player,
     * and registers it: the next `/api/play` waits for it and screens refresh after it.
     */
    private fun stopInBackground(block: suspend () -> Unit) {
        val previous = stopping
        val job = appScope.launch {
            previous?.join()
            block()
        }
        stopping = job
        pendingWrites.track(job)
    }

    /**
     * Runs [open] to completion even if the caller is cancelled: a cancelled HTTP call does not undo
     * `/api/play` on the server. When the result is no longer wanted, its HLS session is stopped so
     * it does not hold one of the profile's two slots.
     */
    private suspend fun openOrStop(target: VideoSession, open: suspend () -> VideoSource): VideoSource {
        val opened = withContext(NonCancellable) {
            stopping?.join()
            try {
                open()
            } catch (e: ApiException) {
                throw if (e.isTooManySessions) StreamLimitException(e) else e
            }
        }
        if (!currentCoroutineContext().isActive || released || closed || session !== target) {
            target.detachSession()?.let { id -> stopInBackground { target.stopSession(id) } }
            throw CancellationException("Stream no longer wanted")
        }
        return opened
    }

    // endregion

    // region Watching together

    /** Told what the viewer does, while a watch-together session is on (see [PlayerWatcher]); null: nobody listens. */
    var watcher: PlayerWatcher? = null

    /** Above 0 while the player's own logic (or a session's command) changes things: what it does is not the viewer's, so [watcher] is not told. */
    private var silent = 0

    /** Runs [block] without telling [watcher] of what it does to the player. */
    internal fun <T> silently(block: () -> T): T {
        silent++
        try {
            return block()
        } finally {
            silent--
        }
    }

    /** Where the video is on the whole file in milliseconds, as exactly as the player knows it; a seek or a restart of the stream under way counts as done. */
    fun positionNowMs(): Long = reportedPositionMs()

    /** A seek or a restart of the stream is under way. */
    val isSeeking: Boolean get() = pendingSeekMs != null || isSwitching

    /** The app is not on screen: the stream is given back and the player is held until it returns. */
    val isInBackground: Boolean get() = backgrounded || suspendedAtMs != null

    /**
     * Another title is on in a watch-together session (the next episode, chosen by somebody else): plays it from its start,
     * as the next episode does. The viewer's own choice goes through [playNext] and tells [watcher].
     */
    internal fun playItemTogether(itemId: Long) {
        if (itemId <= 0 || itemId == currentItemId && phase == PlayerPhase.Playing) return
        nextEpisode = null
        nextWayCall = null
        upNextJob?.cancel()
        upNextJob = null
        finishCurrent()
        silently { start(itemId, ResumeMode.FromStart) }
    }

    /** The title's length in milliseconds as the player knows it; 0 until it is. */
    internal fun durationNowMs(): Long = knownDurationMs()

    /** The title has played to its end. */
    internal val isEnded: Boolean get() = player.playbackState == Player.STATE_ENDED

    // endregion

    // region Player control

    /** Whether seeks are possible now (a stream is loaded and not being reopened). */
    val canSeek: Boolean get() = source != null && !isSwitching

    fun togglePlayPause() {
        if (player.playbackState == Player.STATE_ENDED) return
        player.playWhenReady = !player.playWhenReady
    }

    /** Seeks by [deltaMs] on the file timeline (skip buttons, double taps, remote keys). */
    fun seekBy(deltaMs: Long) {
        if (!canSeek) return
        seekTo((pendingSeekMs ?: currentFileMs()) + deltaMs)
    }

    /** Seeks to [fileMs] on the file timeline; before the HLS start this reopens the stream. */
    fun seekTo(fileMs: Long) {
        previewMs = null
        val current = source ?: return
        if (isSwitching) return
        val target = clampTarget(fileMs)
        positionMs = target
        if (silent == 0) watcher?.onSeek(target)
        seekJob?.cancel()
        val available = player.duration.takeIf { it != C.TIME_UNSET }
        if (current.timeline.needsNewSession(target, available)) {
            pendingSeekMs = target
            // Wait for repeated skips to settle so one reopen covers several of them.
            seekJob = viewModelScope.launch {
                delay(SEEK_SETTLE_MS)
                reopen(target)
            }
        } else {
            pendingSeekMs = null
            player.seekTo(current.timeline.playerMs(target))
        }
    }

    /** Drops a seek that has not run yet: it belongs to the stream being left, never to the one that comes. */
    private fun forgetSeek() {
        seekJob?.cancel()
        seekJob = null
        pendingSeekMs = null
        previewMs = null
    }

    /** Shows [fileMs] (clamped) as the position without seeking; [seekTo] commits it. Returns the shown target. */
    protected fun preview(fileMs: Long): Long {
        val target = clampTarget(fileMs)
        previewMs = target
        positionMs = target
        return target
    }

    /** Where a relative move starts: the preview, a pending seek, or the playing position. */
    protected fun targetBaseMs(): Long = previewMs ?: pendingSeekMs ?: currentFileMs()

    /** The duration from `/api/play` or the file, else what the player knows (file time). */
    protected fun knownDurationMs(): Long {
        if (durationMs > 0) return durationMs
        val timeline = source?.timeline ?: return 0
        val playerDuration = player.duration
        return if (playerDuration == C.TIME_UNSET) 0 else timeline.fileMs(playerDuration)
    }

    /** A new stream's length as its answer or file said it (0: not said); [learnDuration] fills in what is not. */
    private fun stateDuration(ms: Long) {
        statedDurationMs = ms
        durationMs = ms
    }

    /**
     * A stream whose answer gave no length (what an addon serves: its length is in its own playlist or file) shows the
     * length the player reads off it as soon as the player knows one, so the bar, the times and the seeks follow the
     * position. A playlist without an end tag ([Player.isCurrentMediaItemDynamic]) is only as long as it is so far: that
     * is shown, but it is not the video's length that the progress writes carry.
     */
    private fun learnDuration() {
        if (statedDurationMs > 0) return
        val playerMs = player.duration.takeIf { it != C.TIME_UNSET }
        val learned = source?.timeline?.durationFromPlayer(playerMs) ?: return
        if (learned != durationMs) durationMs = learned
        if (!player.isCurrentMediaItemDynamic) reporter?.durationMs = learned
    }

    private fun clampTarget(targetMs: Long): Long {
        val duration = knownDurationMs()
        val upper = if (duration > 0) (duration - END_GUARD_MS).coerceAtLeast(0) else Long.MAX_VALUE
        return targetMs.coerceIn(0, upper)
    }

    /** Plays [track]: a new stream at the current position (external tracks carry their `src`). */
    fun selectAudio(track: AudioTrack) {
        if (track.index == selectedAudioIndex) return
        rememberAudio(track)
        reopen(currentFileMs(), audioIndex = track.index, audioSrc = track.src.ifEmpty { null })
    }

    /** A voice picked in the menu. */
    private fun rememberAudio(track: AudioTrack) {
        val choice = track.asChoice()
        chosenTracks = chosenTracks.copy(audio = choice)
        TrackPicker.langKey(track.lang).takeIf { it.isNotEmpty() }?.let { deviceTracks.audio = it }
        remember { client.rememberAudio(it, choice) }
    }

    /** Subtitles picked in the menu, null for «off». */
    private fun rememberSubtitle(track: SubTrack?) {
        val choice = track?.asChoice()
        chosenTracks = chosenTracks.copy(subtitle = choice?.let(SubtitleChoice::Track) ?: SubtitleChoice.Off)
        val language = track?.let { TrackPicker.langKey(it.lang) }
        // "" is «off»: a track of no known language is not that.
        if (track == null || !language.isNullOrEmpty()) deviceTracks.subtitle = language.orEmpty()
        remember { client.rememberSubtitle(it, choice) }
    }

    /** A choice in a library video is told to the server, as the web player does: it is kept for the series. */
    private fun remember(send: suspend (itemId: Long) -> Unit) {
        val id = currentItemId.takeIf { currentWay == null && it > 0 } ?: return
        val before = remembering
        // One after another: the last pick wins there too.
        remembering = appScope.launch {
            before?.join()
            attempt { send(id) }
        }
    }

    /** «Усиление диалогов» on or off: the same place, mixed anew. */
    fun changeDialogue(on: Boolean) {
        val current = session ?: return
        current.dialogue = if (on) EnhanceDialogue.ON else EnhanceDialogue.OFF
        reopen(currentFileMs())
    }

    fun selectQuality(value: String) {
        if (value == quality || dataSaver) return
        // A stream an addon serves: one of its own names, the addon plays it again from where this one is.
        wayDirect?.let { direct ->
            if (value in wayQualities) reopenDirect(direct, quality = value)
            return
        }
        reopen(currentFileMs(), quality = value)
    }

    /** The subtitles the video starts with: picked by hand, remembered for the series, the profile's or the device's setting. */
    private fun startSubtitle(play: PlayResponse): SubTrack? {
        val playing = play.audio.firstOrNull { it.index == play.audioIndex }
            ?: play.audio.firstOrNull { it.isDefault }
            ?: play.audio.firstOrNull()
        val saved = savedTracks.takeIf { currentWay == null }
        return TrackPicker.startSubtitle(play.subtitles, playing, saved, chosenTracks, deviceTracks.subtitle, options.subtitleLanguage)
    }

    /** Another voice plays: forced lines and «foreign speech» subtitles go with it (only while none was picked by hand). */
    private suspend fun followAudio(opened: VideoSource) {
        if (currentWay != null || savedTracks == null || chosenTracks.subtitle != null) return
        // Against what was asked for, not what shows: the old voice's text may still be on its way.
        if (startSubtitle(opened.play)?.url == autoSubtitle?.url) return
        subtitleJob?.cancel()
        selectedSubtitle = null
        preselectSubtitle(opened)
    }

    /**
     * Turns on the subtitles of [startSubtitle]. The start waits [SUBTITLE_WAIT_MS] at most
     * for the text (the server may still be extracting it, which takes minutes): a later one is attached once it arrives.
     */
    private suspend fun preselectSubtitle(opened: VideoSource) {
        val track = startSubtitle(opened.play)
        autoSubtitle = track
        val url = track?.url ?: return
        subtitleJob?.cancel()
        val picked = chosenTracks.subtitle
        val fetch = viewModelScope.async { runCatching { firstSubtitles(url) } }
        val early = try {
            withTimeoutOrNull(SUBTITLE_WAIT_MS) { fetch.await() }
        } catch (e: CancellationException) {
            fetch.cancel()
            throw e
        }
        // «Off» or another track picked while this waited (after a voice change the menu is open to it): that stays.
        if (chosenTracks.subtitle != picked) {
            fetch.cancel()
            return
        }
        if (early != null) early.onSuccess { selectedSubtitle = track }
        // Choosing another track (or none) ends this, and the asking with it.
        subtitleJob = viewModelScope.launch {
            try {
                val first = (early ?: fetch.await()).getOrElse {
                    if (it is CancellationException) throw it
                    notice = R.string.player_subtitles_failed
                    return@launch
                }
                if (early == null) attachLate(track, url)
                if (first.partial) followSubtitles(url, first)
            } finally {
                fetch.cancel()
            }
        }
    }

    /**
     * A track whose text came after the video started. ExoPlayer takes a side-loaded track only with the media item, so the
     * stream is loaded again where it is, once; not while the video is paused, seeking or in the background, where the
     * viewer would see it happen.
     */
    private suspend fun attachLate(track: SubTrack, url: String) {
        selectedSubtitle = track
        while (!player.playWhenReady || isSeeking || previewMs != null || backgrounded) delay(LATE_SUBTITLE_POLL_MS)
        // A load in the meantime (another quality or audio track) took the text with it; an ended video stays ended.
        if (released || url in loadedSubtitles || player.playbackState == Player.STATE_ENDED) return
        val current = source ?: return
        load(current, player.currentPosition, player.playWhenReady)
    }

    fun selectSubtitle(track: SubTrack?) {
        subtitleJob?.cancel()
        streamTextChoice = null
        if (track == null) {
            rememberSubtitle(null)
            selectedSubtitle = null
            applyTextSelection()
            return
        }
        val url = track.url ?: return
        rememberSubtitle(track)
        subtitleJob = viewModelScope.launch {
            try {
                // a track that was only partly there when it was last asked for is asked for again
                val first = if (url in wholeSubtitles) null else firstSubtitles(url)
                selectedSubtitle = track
                val before = source
                awaitStream()
                val current = source ?: return@launch
                // a stream opened again meanwhile took the track with it
                if (current === before) load(current, player.currentPosition, player.playWhenReady)
                if (first != null) followSubtitles(url, first)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = R.string.player_subtitles_failed
            }
        }
    }

    /** The first answer for [url] (waiting out the 503s), kept as the text of the track. */
    private suspend fun firstSubtitles(url: String): SubtitlePart {
        val first = SubtitleFetch.first({ client.subtitlePart(url) })
        rawSubtitles[url] = first.text
        if (!first.partial) wholeSubtitles += url
        return first
    }

    /**
     * A track the server has extracted only in part (the first extraction of a file reads all of it,
     * minutes) is asked for again until it is whole. The stream is loaded again with the new text when
     * the current position has cues in it and the text the player holds has none there
     * ([loadedSubtitles], not the answer before), and with the whole track; not in the background or while it is being
     * opened again ([awaitStream]), which takes the newest text itself. Runs in [subtitleJob]:
     * choosing another track ends it, and what is shown stays when asking fails.
     */
    private suspend fun followSubtitles(url: String, first: SubtitlePart) {
        try {
            val whole = SubtitleFetch.whole(first, { client.subtitlePart(url) }, { text ->
                rawSubtitles[url] = text
                // against what the player holds, not the answer before: that one may be ahead of it
                if (!isInBackground && !isSeeking && WebVtt.reloadHelps(loadedSubtitles[url], text, currentFileMs())) reloadSubtitles(url)
            })
            rawSubtitles[url] = whole
            wholeSubtitles += url
            // a direct stream is not opened again on return: the track is loaded then
            awaitStream()
            if (loadedSubtitles[url] != whole) reloadSubtitles(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // given up (or the track is gone): what is shown stays; choosing the track again asks again
        }
    }

    /**
     * Until the stream may be loaded again where it is. In the background its session is stopped (a load of it fails, and the
     * recovery opens a new one that nobody watches), and while it is being opened again [source] is the one that goes away.
     */
    private suspend fun awaitStream() {
        while (isInBackground || isSeeking) delay(LATE_SUBTITLE_POLL_MS)
    }

    /** The stream again, from where it is, with the text of the selected track [url] as it is now. */
    private fun reloadSubtitles(url: String) {
        if (released || selectedSubtitle?.url != url) return
        if (phase != PlayerPhase.Playing || player.playbackState == Player.STATE_ENDED) return
        val current = source ?: return
        viewModelScope.launch { load(current, player.currentPosition, player.playWhenReady) }
    }

    /** «Try Again»: a start that came to no stream is made again; a stream that failed is opened again where it was. */
    fun retry() {
        pendingStart?.let { start ->
            start()
            return
        }
        val direct = wayDirect
        if (direct != null) {
            phase = PlayerPhase.Playing
            reopenDirect(direct)
            return
        }
        if (session != null && source != null) {
            phase = PlayerPhase.Playing
            reopen(lastFileMs)
        } else {
            start(currentItemId, ResumeMode.Resume)
        }
    }

    // endregion

    // region Episodes

    /** "Cancel" on the Up Next prompt: stay on the last frame with the controls. */
    fun cancelUpNext() {
        if (phase !is PlayerPhase.UpNext) return
        upNextJob?.cancel()
        upNextJob = null
        phase = PlayerPhase.Playing
        val way = currentWay
        if (way != null) playingNow?.keep(way.call) else playingNow?.keep(currentItemId)
    }

    /** "Play Now", "Next Episode", the remote's Next key and the end of the countdown; a second call is ignored. */
    fun playNext() {
        // Loading (a second press) is ignored: it would skip another episode.
        if (phase != PlayerPhase.Playing && phase !is PlayerPhase.UpNext) return
        val next = nextEpisode ?: return
        val wayCall = nextWayCall
        nextEpisode = null
        nextWayCall = null
        upNextJob?.cancel()
        upNextJob = null
        if (wayCall == null && silent == 0 && watcher?.onNextItem(next.id) == true) {
            // a session decides: this stays on its last frame until the server took the move ([playItemTogether]); refused, it stays
            phase = PlayerPhase.Playing
            return
        }
        finishCurrent()
        if (wayCall != null) runWay(wayCall) else start(next.id, ResumeMode.Resume)
    }

    private fun onEnded() {
        if (phase != PlayerPhase.Playing) return
        endedPlayback = true
        viewModelScope.launch { reporter?.flush() }
        val next = nextEpisode
        if (next == null) {
            phase = PlayerPhase.Finished
            return
        }
        startUpNext(next)
    }

    /** Shows Up Next for [next]; with autoplay on, it counts down and then plays it. */
    private fun startUpNext(next: EpisodeCard) {
        upNextJob?.cancel()
        upNextJob = null
        // The one that plays has ended: a player killed at this prompt goes on, it does not start that one over.
        val wayCall = nextWayCall
        if (wayCall != null) playingNow?.keep(wayCall) else playingNow?.keep(next.id)
        if (!options.autoplayNext()) {
            phase = PlayerPhase.UpNext(next, null)
            return
        }
        upNextJob = viewModelScope.launch {
            for (seconds in UP_NEXT_SECONDS downTo 1) {
                phase = PlayerPhase.UpNext(next, seconds)
                delay(1_000)
            }
            playNext()
        }
    }

    /** Final progress write and session stop for the item that is ending (the next `/api/play` waits for it). */
    private fun finishCurrent() {
        // A seek made just before counts as done: the final write says where the viewer went.
        lastFileMs = reportedPositionMs()
        standingMs = null
        val ending = reporter
        reporter = null
        session = null
        source = null
        forgetSeek()
        resetSkip(null)
        pendingReopen = null
        player.stop()
        player.clearMediaItems()
        if (ending != null) stopInBackground { ending.stop() }
    }

    // endregion

    // region Skip segments

    /** Runs the action of the pill on screen, [skipPill] (a tap, or OK on the TV). */
    fun pressSkip() {
        when (val pill = skipPill ?: return) {
            is SkipPill.Next -> if (skip?.takeNext() == true) playNext()
            is SkipPill.Skip -> {
                skip?.pressed()
                runSkip(pill.action)
            }
        }
    }

    /** «Смотреть титры»: no «Следующая серия» and no automatic next for this file. */
    fun watchCredits() {
        skip?.creditsDismissed = true
        skipPill = null
    }

    /** «Вернуть» on the note of an automatic skip: back to where the segment started. */
    fun undoSkip() {
        val note = skipNote ?: return
        skipNote = null
        skipNoteJob?.cancel()
        seekTo(note.backMs)
    }

    /** «Пропускать сам»: [value] for this player at once, and the profile's on the server (only what changed). */
    fun changeAutoSkip(value: AutoSkip) {
        val old = autoSkip
        if (value == old) return
        autoSkip = value
        val request = AutoSkipRequest(
            recap = value.recap.takeIf { it != old.recap },
            intro = value.intro.takeIf { it != old.intro },
            credits = value.credits.takeIf { it != old.credits },
        )
        appScope.launch {
            try {
                client.setAutoSkip(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An older server or a locked kid profile: the choice holds for this player only.
            }
        }
    }

    private fun loadAutoSkip() {
        viewModelScope.launch {
            try {
                autoSkip = client.playbackPrefs().autoSkip
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No prefs: nothing is skipped by itself.
            }
        }
    }

    private fun resetSkip(tracker: SkipTracker?) {
        skip = tracker
        hasSkipSegments = tracker?.hasSegments == true
        skipPill = null
        skipNote = null
        skipNoteJob?.cancel()
        fillJob?.cancel()
    }

    /** On a position tick: the pill of the segment playing, and what «Пропускать сам» does by itself. */
    private fun updateSkip(fileMs: Long) {
        val tracker = skip ?: return
        if (phase != PlayerPhase.Playing || isSwitching || pendingSeekMs != null || previewMs != null) return
        val step = tracker.step(
            timeSec = fileMs / 1000.0,
            nowMs = SystemClock.uptimeMillis(),
            playing = player.isPlaying,
            durationSec = knownDurationMs() / 1000.0,
            hasNext = nextEpisode != null,
            autoplayNext = options.autoplayNext(),
            autoSkip = autoSkip,
        )
        skipPill = step.pill
        if (step.waiting && player.isPlaying && fillJob?.isActive != true) {
            fillJob = viewModelScope.launch {
                delay(FILL_TICK_MS)
                fillJob = null
                updateSkip(currentFileMs())
            }
        }
        when (val auto = step.auto) {
            is SkipTracker.Auto.Skipped -> {
                showSkipNote(auto.note)
                seekTo(auto.toMs)
            }
            SkipTracker.Auto.Next -> playNext()
            SkipTracker.Auto.End -> runSkip(SkipAction.End)
            null -> Unit
        }
    }

    private fun runSkip(action: SkipAction) {
        when (action) {
            is SkipAction.Seek -> seekTo(action.toMs)
            // Played on to the end (its last second): the end of the file, Up Next or the end of the film.
            SkipAction.End -> seekTo(knownDurationMs().takeIf { it > 0 } ?: Long.MAX_VALUE)
            SkipAction.Next -> playNext()
        }
        skipPill = null
    }

    private fun showSkipNote(note: SkipNote) {
        skipNote = note
        skipNoteJob?.cancel()
        skipNoteJob = viewModelScope.launch {
            delay(SkipSegments.SKIPPED_NOTE_MS)
            skipNote = null
        }
    }

    // endregion

    // region Lifecycle

    /**
     * The app went to background: pause, save, and give the HLS slot back to the profile. The Up
     * Next countdown stops (it restarts on return). A reopen in flight suspends its stream once loaded.
     */
    fun onBackground() {
        backgrounded = true
        if (released || closed) return
        Log.i(PLAYER_LOG, "background at ${currentFileMs()} ms, phase $phase")
        silently { player.pause() }
        if (source == null || isSwitching) return
        if (phase is PlayerPhase.UpNext) {
            upNextJob?.cancel()
            upNextJob = null
        }
        // Only a playing stream reopens on return; at Up Next or after an error there is nothing to resume.
        suspendStream(resumeAtMs = if (phase == PlayerPhase.Playing) currentFileMs() else null)
    }

    /**
     * Back from background: restart the Up Next countdown, or reopen the suspended stream, paused, where it was. A file
     * played as it is has no stream to reopen and is sought to its place ([seekToWhereItStands]).
     */
    fun onForeground() {
        val returned = backgrounded
        backgrounded = false
        (phase as? PlayerPhase.UpNext)?.let { if (it.secondsLeft != null && upNextJob?.isActive != true) startUpNext(it.episode) }
        val at = suspendedAtMs
        // The place left behind was written then; here it is not news, and another device may have gone on from it.
        if (returned && !closed && !released) {
            standingMs = at ?: reportedPositionMs()
            standingBy = reporter
            standingMs?.let { reporter?.standing(it) }
        }
        if (at == null) {
            if (returned && !closed && !released && phase == PlayerPhase.Playing && source != null && !isSwitching) player.seekToWhereItStands()
            return
        }
        suspendedAtMs = null
        Log.i(PLAYER_LOG, "foreground: reopening at $at ms")
        reopen(at, playWhenReady = false)
    }

    /** Stops keepalives and the HLS session; [resumeAtMs] is where [onForeground] reopens (null: it does not). */
    private fun suspendStream(resumeAtMs: Long?) {
        val current = session ?: return
        // Detach now, so a quick return (which opens a new session) is never stopped by this.
        val toStop = current.detachSession() ?: return
        suspendedAtMs = resumeAtMs
        val active = reporter
        active?.attachSession(null)
        stopInBackground {
            active?.flush()
            current.stopSession(toStop)
        }
    }

    /**
     * The player is closing: the final progress write and the session stop start now (before the
     * previous screen resumes and refreshes) and are tracked in [pendingWrites]. Called by the
     * screen when it finishes, and at the latest when the ViewModel is cleared.
     */
    fun close() {
        if (closed || released) return
        // A seek made just before counts as done, also one whose stream has not opened: the final write says where the viewer went.
        lastFileMs = reportedPositionMs()
        closed = true
        silently { player.pause() }
        startJob?.cancel()
        reopenJob?.cancel()
        switchJob?.cancel()
        upNextJob?.cancel()
        healthyJob?.cancel()
        forgetSeek()
        pendingReopen = null
        val ending = reporter
        reporter = null
        val stream = session
        session = null
        val orphan = stream?.detachSession()?.takeIf { it != ending?.hlsSession }
        if (ending == null && orphan == null) return
        stopInBackground {
            ending?.stop()
            if (orphan != null && stream != null) stream.stopSession(orphan)
        }
    }

    override fun onCleared() {
        close()
        released = true
        player.removeListener(listener)
        player.release()
        stopInBackground { withContext(Dispatchers.IO) { subtitleDir.deleteRecursively() } }
    }

    // endregion

    // region Streams

    private data class ReopenRequest(
        val fileMs: Long,
        val quality: String?,
        val audioIndex: Int?,
        val audioSrc: String?,
        val playWhenReady: Boolean,
    )

    /**
     * Opens the stream again at [fileMs] (new session replacing the current one). Requests made while
     * one is in flight are merged and run after it, never cancelling an `/api/play` that may already
     * have created a session on the server.
     */
    private fun reopen(
        fileMs: Long,
        quality: String? = null,
        audioIndex: Int? = null,
        audioSrc: String? = null,
        playWhenReady: Boolean = player.playWhenReady,
    ) {
        if (session == null || closed) return
        isSwitching = true
        // The session being replaced gets no more keepalives: a late 404 for it means nothing.
        reporter?.attachSession(null)
        pendingSeekMs = fileMs
        positionMs = fileMs
        val queued = pendingReopen
        pendingReopen = if (audioIndex != null) {
            ReopenRequest(fileMs, quality ?: queued?.quality, audioIndex, audioSrc, playWhenReady)
        } else {
            ReopenRequest(fileMs, quality ?: queued?.quality, queued?.audioIndex, queued?.audioSrc, playWhenReady)
        }
        if (reopenJob?.isActive == true) return
        reopenJob = viewModelScope.launch {
            try {
                runReopens()
            } finally {
                pendingSeekMs = null
                isSwitching = false
            }
        }
    }

    private suspend fun runReopens() {
        while (true) {
            val request = pendingReopen ?: return
            pendingReopen = null
            val current = session ?: return
            try {
                val opened = openOrStop(current) {
                    if (request.audioIndex != null) {
                        current.open(request.fileMs, request.quality ?: current.quality, request.audioIndex, request.audioSrc)
                    } else {
                        current.open(request.fileMs, request.quality ?: current.quality)
                    }
                }
                if (pendingReopen != null) continue // Superseded: the next open replaces this session.
                reporter?.attachSession(opened.session)
                if (request.audioIndex != null) followAudio(opened)
                val playerMs = if (opened.isHls) (request.fileMs - opened.timeline.startMs).coerceAtLeast(0) else request.fileMs
                load(opened, playerMs, request.playWhenReady && !backgrounded)
                // Went to background meanwhile (onBackground skipped the switch): give the slot back now.
                if (backgrounded) suspendStream(resumeAtMs = request.fileMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pendingReopen != null) continue
                player.pause()
                // Nothing keeps the old session alive any more; stop it if the server still has it.
                reporter?.attachSession(null)
                current.detachSession()?.let { id -> stopInBackground { current.stopSession(id) } }
                phase = PlayerPhase.Failed(e)
                return
            }
        }
    }

    /** Hands [opened] to ExoPlayer at [playerStartMs], with the selected subtitle side-loaded. */
    private suspend fun load(opened: VideoSource, playerStartMs: Long, playWhenReady: Boolean) {
        val subtitle = subtitleConfiguration(opened)
        source = opened
        val mediaItem = MediaItem.Builder()
            .setUri(opened.url)
            .apply { if (opened.playlist) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(listOfNotNull(subtitle))
            .build()
        // The audio override of a previous direct stream refers to tracks of another file.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .build()
        player.setMediaItem(mediaItem, playerStartMs)
        silently { player.playWhenReady = playWhenReady }
        player.prepare()
        applyTextSelection()
    }

    /** Writes the selected subtitle, shifted to the stream's start, to a cache file. */
    private suspend fun subtitleConfiguration(opened: VideoSource): MediaItem.SubtitleConfiguration? {
        val track = selectedSubtitle ?: return null
        val raw = rawSubtitles[track.url] ?: return null
        track.url?.let { loadedSubtitles[it] = raw }
        val file = File(subtitleDir, "${session?.fileId}-${track.index}-${opened.timeline.startMs}.vtt")
        withContext(Dispatchers.IO) {
            subtitleDir.mkdirs()
            file.writeText(WebVtt.shift(raw, opened.timeline.subtitleOffsetMs))
        }
        return MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
            .setId(SUBTITLE_ID)
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage(track.lang.ifBlank { null })
            .setLabel(track.title.ifBlank { null })
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
    }

    /** Shows only the side-loaded subtitle (never tracks embedded in a direct-play MKV). */
    private fun applyTextSelection() {
        if (released) return
        // The subtitles inside a stream an addon serves are offered only when its answer lists none (then it is the choice).
        val own = streamTextChoice?.takeIf { selectedSubtitle == null && wayDirect != null }
        val builder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, selectedSubtitle == null && own == null)
        if (selectedSubtitle != null) {
            val group = player.currentTracks.groups.firstOrNull { group ->
                group.type == C.TRACK_TYPE_TEXT &&
                    (0 until group.length).any { group.getTrackFormat(it).id?.contains(SUBTITLE_ID) == true }
            }
            if (group != null) builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0))
        } else if (own != null) {
            ownGroups(player.currentTracks, C.TRACK_TYPE_TEXT).getOrNull(own)?.let { builder.addOverride(TrackSelectionOverride(it.mediaTrackGroup, 0)) }
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun ownGroups(tracks: Tracks, type: Int): List<Tracks.Group> = OwnTracks.groups(tracks, type, SUBTITLE_ID)

    /** Plays the audio track of the stream an addon serves that was picked in the menu, as the player re-reads its tracks. */
    private fun applyStreamAudio() {
        if (released || wayDirect == null) return
        val wanted = streamAudioChoice ?: return
        val group = ownGroups(player.currentTracks, C.TRACK_TYPE_AUDIO).getOrNull(wanted) ?: return
        if (group.isSelected) return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    /** What the stream an addon serves holds itself (audio and subtitles), for the menus when its answer lists none. */
    private fun refreshStreamTracks(tracks: Tracks) {
        if (wayDirect == null) {
            streamAudio = emptyList()
            streamText = emptyList()
            streamAudioSelected = -1
            streamTextSelected = -1
            return
        }
        val audio = ownGroups(tracks, C.TRACK_TYPE_AUDIO)
        streamAudio = OwnTracks.audio(audio)
        streamAudioSelected = OwnTracks.selected(audio)
        val text = ownGroups(tracks, C.TRACK_TYPE_TEXT)
        streamText = OwnTracks.text(text)
        streamTextSelected = OwnTracks.selected(text)
        carryStreamChoice()
    }

    /** The next episode of an addon's stream: what was picked by hand, when the tracks inside it have it. */
    private fun carryStreamChoice() {
        val audio = chosenTracks.audio
        if (streamAudioChoice == null && audio != null) {
            TrackPicker.matchAudio(streamAudio, audio)?.let {
                streamAudioChoice = it.index
                applyStreamAudio()
            }
        }
        val subtitle = (chosenTracks.subtitle as? SubtitleChoice.Track)?.track ?: return
        // Tracks inside the stream are offered only when its answer lists none.
        if (streamTextChoice != null || source?.play?.subtitles?.isNotEmpty() != false) return
        TrackPicker.matchSubtitle(streamText, subtitle)?.let {
            streamTextChoice = it.index
            applyTextSelection()
        }
    }

    /** Plays [track] of [streamAudio]: the stream itself switches, nothing is asked of the server. */
    fun selectStreamAudio(track: AudioTrack) {
        rememberAudio(track)
        streamAudioChoice = track.index
        applyStreamAudio()
    }

    /** Shows [track] of [streamText], or none ([track] null). */
    fun selectStreamText(track: SubTrack?) {
        rememberSubtitle(track)
        subtitleJob?.cancel()
        selectedSubtitle = null
        streamTextChoice = track?.index
        applyTextSelection()
    }

    /**
     * Direct play keeps ExoPlayer's own audio choice from following the server's: select the audio
     * track the server reports as playing (`audioIndex`, by its order among the file's audio streams).
     */
    private fun applyAudioSelection() {
        if (released) return
        val play = source?.play ?: return
        if (play.isHls) return
        val wanted = play.audioIndex ?: return
        // Voice-over files beside the video are never in a direct stream: only the file's own count.
        val ordinal = play.audio.filter { it.index < AudioTrack.EXTERNAL_BASE }.sortedBy { it.index }.indexOfFirst { it.index == wanted }
        val group = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(ordinal) ?: return
        if (group.isSelected || !group.isTrackSupported(0)) return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    /** A keepalive got 404 for [lost]. Ignored unless it is the session this player still holds. */
    private fun onSessionLost(lost: String) {
        val current = session ?: return
        if (current.session != lost) return
        current.sessionLost()
        if (phase != PlayerPhase.Playing || backgrounded || reopenJob?.isActive == true) return
        reopen(currentFileMs())
    }

    /** The recovery budget refills only after a stretch of healthy playback, not on every READY. */
    private fun markHealthyLater() {
        healthyJob?.cancel()
        healthyJob = viewModelScope.launch {
            delay(HEALTHY_PLAYBACK_MS)
            recoveries = 0
        }
    }

    /**
     * Playback errors: reopen the stream (a new session) a couple of times, then give up. When the
     * device failed to decode what it claimed to support, the reopen asks for smaller caps, so the
     * server remuxes or transcodes instead of answering with the same direct stream.
     */
    private fun recover(error: PlaybackException) {
        healthyJob?.cancel()
        wayDirect?.let { direct ->
            if (closed) return
            // (a size the decoder only seemed to take is not chosen the second time: UnstatedSizes)
            if ((error.isStaleMedia() || UnstatedSizes.takeFailure()) && recoveries < MAX_RECOVERIES) {
                recoveries++
                reopenDirect(direct)
            } else {
                phase = PlayerPhase.Failed(PlaybackUnavailableException(error))
            }
            return
        }
        val current = session
        if (current == null || closed) {
            phase = PlayerPhase.Failed(PlaybackUnavailableException(error))
            return
        }
        val reduced = reducedCaps(current.caps, error)
        if (reduced == null && recoveries >= MAX_RECOVERIES) {
            // Giving up: nothing may keep the broken session (and its transcode) alive.
            detachAndStop(current)
            phase = PlayerPhase.Failed(PlaybackUnavailableException(error))
            return
        }
        if (reduced != null) current.caps = reduced else recoveries++
        val at = currentFileMs()
        detachAndStop(current)
        reopen(at)
    }

    /** Stops keepalives first (a 404 for the stopped session must not start a reopen), then the session. */
    private fun detachAndStop(current: VideoSession) {
        reporter?.attachSession(null)
        val broken = current.detachSession() ?: return
        stopInBackground { current.stopSession(broken) }
    }

    /** Smaller caps after a decoder or audio output failure, or null for other errors (or nothing left to drop). */
    private fun reducedCaps(caps: PlaybackCaps, error: PlaybackException): PlaybackCaps? {
        val format = (error as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.rendererFormat
        val audio = format?.sampleMimeType?.let(MimeTypes::isAudio) ?: false
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            -> CodecSupport.withoutFailingAudio(caps)
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> if (audio) CodecSupport.withoutFailingAudio(caps) else CodecSupport.withoutFailingVideo(caps)
            else -> null
        }
    }

    private fun currentFileMs(): Long {
        if (released || closed) return lastFileMs
        val timeline = source?.timeline ?: return lastFileMs
        return timeline.fileMs(player.currentPosition)
    }

    private fun reportedPositionMs(): Long = pendingSeekMs ?: currentFileMs()

    /**
     * The clock ticks while the video plays, buffers to play or loads, and the app is in front. Otherwise
     * (paused with a full buffer, ended, in the background, closing) it sleeps and any change reads the position once,
     * so a paused seek or the final position of a pause is still shown.
     */
    private fun syncTicker() {
        ticker.set(!backgrounded && !released && !closed && videoClockRuns(player.playWhenReady, player.playbackState, player.isLoading))
        if (!ticker.running) tick()
    }

    private fun tick() {
        if (released || source == null) return
        learnDuration()
        val position = currentFileMs()
        lastFileMs = position
        if (pendingSeekMs == null && previewMs == null) positionMs = position
        bufferedMs = source?.timeline?.fileMs(player.bufferedPosition) ?: 0L
        updateSkip(position)
    }

    private fun buildPlayer(): ExoPlayer = buildVideoPlayer(context, client)

    // endregion

    companion object {
        const val SEEK_STEP_MS = 10_000L
        const val RESUME_PROMPT_MIN_MS = 10_000L

        /** How long the start waits for the family's places before it plays without them. */
        private const val FAMILY_ASK_MS = 2_500L
        const val UP_NEXT_SECONDS = 10

        /** How often a kid's screen time is asked for, and how much of it left is worth a word. */
        private const val SCREEN_TIME_POLL_MS = 30_000L
        private const val SCREEN_TIME_WARN_SEC = 5 * 60L
        private const val TICK_MS = 500L
        private const val FILL_TICK_MS = 100L

        /** How long the start waits for the item's track choices before it plays without them. */
        private const val TRACK_PREFS_WAIT_MS = 4_000L
        private const val SEEK_SETTLE_MS = 700L

        /** How long the start waits for the subtitles before it plays without them. */
        private const val SUBTITLE_WAIT_MS = 1_500L
        private const val LATE_SUBTITLE_POLL_MS = 250L
        private const val END_GUARD_MS = 1_000L
        private const val MAX_RECOVERIES = 2
        private const val HEALTHY_PLAYBACK_MS = 30_000L
        private const val SUBTITLE_ID = "antresol-subtitle"
        private const val HTTP_GONE = 410
        private const val DIRECT_KEY_MARGIN_MS = 60 * 60 * 1000L
        private const val MIN_PROGRESS_EVERY_SEC = 3
    }
}

/** The item the player screens show for a video of a way: its title, and «S1 · E3» for an episode. */
private fun PlaybackDisplay.toItem(context: Context): ItemDetail {
    val episode = if (season != null && episode != null) {
        context.getString(R.string.way_episode_code, season, episode)
    } else {
        ""
    }
    return ItemDetail(
        id = 0,
        kind = if (episode.isNotEmpty()) Kind.EPISODE else Kind.MOVIE,
        title = title,
        subtitle = episode,
        poster = poster,
        backdrop = backdrop,
    )
}

/**
 * The logcat tag of the video players: their lifecycle and ExoPlayer's [EventLogger] (decoders,
 * surface sizes, first frames, errors), so `adb logcat -s AntresolPlayer` tells what a device did.
 */
const val PLAYER_LOG = "AntresolPlayer"

/**
 * The ExoPlayer of the app's video players (films, episodes, trailers, live): media through [client]'s
 * HTTP client, decoder fallback, a new decoder for a new surface ([FreshCodecVideoRenderer]), movie
 * audio focus, paused when headphones are unplugged, logged under [PLAYER_LOG].
 */
@androidx.annotation.OptIn(UnstableApi::class)
fun buildVideoPlayer(context: Context, client: AntresolClient, live: Boolean = false): ExoPlayer {
    // Stream and segment URLs carry ?mk=; the shared client adds Bearer only where there is none.
    val http = OkHttpDataSource.Factory(client.httpClient)
    val dataSources = DefaultDataSource.Factory(context, http)
    return ExoPlayer.Builder(context)
        .setRenderersFactory(VideoRenderersFactory(context, DolbyVision.plays(context)))
        // A decoder that turns out too slow for a size says so while it plays (UnstatedSizes): the tracks are chosen again.
        .setTrackSelector(DefaultTrackSelector(context).apply { setParameters(buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)) })
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources))
        .setLoadControl(videoLoadControl(context, live))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()
        .also { it.addAnalyticsListener(EventLogger(PLAYER_LOG)) }
        .also { PlayerCensus.attach(it, PlayerCensus.VIDEO) }
}

/**
 * ExoPlayer's default load control, with the buffer's size bound by the app's heap: the default holds
 * up to about 138 MB of a high-bitrate file in the Java heap, more than most devices give an app.
 * A [live] channel starts on less media than a film, so that a switch shows its picture sooner.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun videoLoadControl(context: Context, live: Boolean = false): LoadControl {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    val builder = DefaultLoadControl.Builder()
    if (live) {
        builder.setBufferDurationsMs(
            DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
            DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
            LIVE_START_BUFFER_MS,
            LIVE_REBUFFER_BUFFER_MS,
        )
    }
    videoBufferBytes(manager.isLowRamDevice, memory.totalMem, manager.memoryClass)?.let {
        builder.setTargetBufferBytes(it).setPrioritizeTimeOverSizeThresholds(false)
    }
    return builder.build()
}

private const val LIVE_START_BUFFER_MS = 1_000
private const val LIVE_REBUFFER_BUFFER_MS = 2_000

/**
 * The video buffer's size: a third of the heap [memoryClassMb] on every device, since the buffer is
 * `byte[]` in that heap whatever memory the device has (a 3 GB TV box gives an app 128–192 MB and
 * plays a 60–80 Mbit/s remux). At least [MIN_BUFFER_MB] (under it nothing of such a file is left to
 * play from: 16 MB is 2 s at 60 Mbit/s; a heap that makes this more than a third is 48 MB or less),
 * and null (ExoPlayer's default) where a third is the default's [DEFAULT_BUFFER_MB] or more. A
 * low-RAM device (the system says so, or it has at most [LOW_RAM_TOTAL_BYTES] of memory) gets no
 * more than [LOW_RAM_MAX_BUFFER_MB] whatever its heap.
 *
 * Heap → buffer (at 60 / 80 Mbit/s): 48 → 16 MB (2.2 / 1.7 s), 64 → 21 (2.9 / 2.2 s), 128 → 42
 * (5.9 / 4.4 s), 192 → 64 (8.9 / 6.7 s), 256 → 85 (11.9 / 8.9 s; low-RAM 64), 512 → the default
 * 138 (19 / 14 s; low-RAM 64).
 */
internal fun videoBufferBytes(lowRamDevice: Boolean, totalRamBytes: Long, memoryClassMb: Int): Int? {
    val lowRam = lowRamDevice || totalRamBytes <= LOW_RAM_TOTAL_BYTES
    val megabytes = (memoryClassMb / 3).coerceAtLeast(MIN_BUFFER_MB).let { if (lowRam) minOf(it, LOW_RAM_MAX_BUFFER_MB) else it }
    return if (megabytes >= DEFAULT_BUFFER_MB) null else megabytes * 1024 * 1024
}

/**
 * Must stay above 10 MB. `DefaultLoadControl` (Media3 1.5.1) stops loading once the target is
 * allocated however little is buffered in time, and a track that got no sample by then leaves its
 * renderer not ready: «Playback stuck buffering and not loading» 4 s later. An MP4 cannot get
 * there with more than 10 MB: `Mp4Extractor` reads no track further than that ahead of another
 * (`MAXIMUM_READ_AHEAD_BYTES_STREAM`). Matroska is read as it lies, with no such bound: a file
 * whose sound lies more than the target behind its picture stalls with any target (16 MB is 1.6 s
 * at 80 Mbit/s, 6.4 s at 20; ExoPlayer's own 138 MB is 13.8 s at 80); muxers interleave within a second.
 */
private const val MIN_BUFFER_MB = 16
private const val LOW_RAM_MAX_BUFFER_MB = 64

/** `DefaultLoadControl`'s own target for a video with sound: 2000 + 200 segments of 64 KB, and a little for text. */
private const val DEFAULT_BUFFER_MB = 138

/** A device sold as «2 GB» reports a little less than that. */
private const val LOW_RAM_TOTAL_BYTES = 2L * 1024 * 1024 * 1024
