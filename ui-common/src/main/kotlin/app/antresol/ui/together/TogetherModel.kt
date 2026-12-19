package app.antresol.ui.together

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.antresol.core.api.ApiException
import app.antresol.core.together.ClockSample
import app.antresol.core.together.Correction
import app.antresol.core.together.BALANCE_DEFAULT
import app.antresol.core.together.DUCK_LEVEL_THRESHOLD
import app.antresol.core.together.DUCK_REMOTE_SUSTAIN_MS
import app.antresol.core.together.Ducker
import app.antresol.core.together.REACTIONS
import app.antresol.core.together.SYNC_BUFFER_WAIT_SEC
import app.antresol.core.together.SYNC_IGNORE_DRIFT_SEC
import app.antresol.core.together.SYNC_SEEK_DRIFT_SEC
import app.antresol.core.together.SYNC_START_WITHOUT_MS
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherMember
import app.antresol.core.together.TogetherMessage
import app.antresol.core.together.TogetherProfile
import app.antresol.core.together.TogetherProtocol
import app.antresol.core.together.TogetherRtc
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherState
import app.antresol.core.together.TogetherStateResult
import app.antresol.core.together.TogetherStatus
import app.antresol.core.together.VOICE_DIAG_EVERY_MS
import app.antresol.core.together.clampBalance
import app.antresol.core.together.correction
import app.antresol.core.together.estimateOffset
import app.antresol.core.together.expectedPosition
import app.antresol.core.together.sampleClock
import app.antresol.core.together.voiceGain
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** How the voice room is: being joined, up, blinking, or lost (being joined again; the film goes on, in step by the server's snapshots). */
enum class TogetherLink { Connecting, Connected, Reconnecting, Lost }

/** What another profile did, shown for [TogetherModel.CAPTION_MS] («Саша ставит паузу»). */
data class TogetherCaption(val key: Int, val kind: Kind, val name: String) {
    enum class Kind { Pause, Play, Seek, Next }
}

/** A reaction that floats up at the left edge for two seconds. */
data class FloatingReaction(val key: Int, val emoji: String, val name: String)

/** The film is held for [ids] ([names] for show); [canStartWithout] once the wait has lasted 20 seconds («Начать без него»). */
data class TogetherWaiting(val ids: List<Long>, val names: List<String>, val canStartWithout: Boolean)

/** One line over the picture, once: what the server said of a refusal («Дядя не может смотреть следующую серию: …»). */
data class TogetherNotice(val key: Int, val text: String)

/** What the screen shows of the session. A new object whenever anything in it changes. */
data class TogetherView(
    val link: TogetherLink = TogetherLink.Connecting,
    val members: List<TogetherMember> = emptyList(),
    /** Ids of the profiles speaking now (this profile's too): by the room's identity of each voice, never by name. */
    val speaking: List<Long> = emptyList(),
    val micOn: Boolean = false,
    /** The microphone is not allowed or could not be turned on; [micHint] counts the refusals (each one shows the hint again). */
    val micDenied: Boolean = false,
    val micHint: Int = 0,
    /** Who the film waits for (buffering, or not come yet). */
    val waiting: TogetherWaiting? = null,
    val caption: TogetherCaption? = null,
    val reactions: List<FloatingReaction> = emptyList(),
    val notice: TogetherNotice? = null,
    /** «Лучше в наушниках»: the voices come out of the phone's own speaker, the film leaks into the microphone; shown once, at the join. */
    val headphonesHint: Boolean = false,
    /** The server closed the session. */
    val ended: Boolean = false,
) {
    /** The voice room is not there: the capsule says «Нет связи». */
    val offline: Boolean get() = link == TogetherLink.Lost || link == TogetherLink.Reconnecting
}

/**
 * One watched-together session on this device: it keeps the shared place (the server's snapshot, then the data channel's
 * messages), makes the local video follow it by the rules of the core's `SyncRules`, pauses it for somebody who buffers,
 * ducks it for somebody who speaks, and says what the capsule and the captions show. It knows the player only through
 * [TogetherPlayer] and the voice room only through [RoomClient]. A port of the web's `web/src/together/engine.ts`, by the
 * data-channel rules of the server's `docs/together.md`. Used on the main thread.
 *
 * The rules that keep a loop out:
 * - a position is the whole title's, from the player (a stream restarted by a seek included);
 * - the first load (a join, the next episode) is not buffering: nothing is said about it to a film that is under way, and a
 *   newcomer never puts its start position, it follows the server's place once it has a picture; a film not started yet is
 *   waited for instead (the arrival `wait`s);
 * - a client that buffers for over a second says so (`wait`), everyone holds, and when it is ready again it puts a new place
 *   (its own) before it says it is done, so nobody has to seek over the time the wait took;
 * - a corrective seek is made at most every [SEEK_COOLDOWN_MS], and never while the video buffers;
 * - a title that has ended stays at its end unless the room goes somewhere else;
 * - the server is the authority: a state of the same seq as the one held replaces it only from the server, a put it turned
 *   down (409) is passed on to the room as the server's own, and what was done while the server could not be reached uses up
 *   no seq and is put again after the next sync.
 */
class TogetherModel(
    private val session: TogetherSessionView,
    /** This profile. */
    private val me: TogetherProfile,
    private val player: TogetherPlayer,
    private val room: RoomClient,
    private val api: TogetherApi,
    /** Where the loop and the calls run: something that lives as long as the player. */
    private val scope: CoroutineScope,
    /** The device's clock in milliseconds; any monotonic one will do. */
    private val now: () -> Long,
    /** The microphone is allowed to the app (RECORD_AUDIO). */
    private val micAllowed: () -> Boolean = { true },
    /** Where this device keeps the film/voices balance (`together.balance`). */
    private val balanceStore: TogetherBalanceStore = TogetherBalanceStore.Memory(),
    /** When ([now]) the join's answer came in: its `serverMs` was the server's clock then. */
    joinedAt: Long = now(),
) {
    var view: TogetherView by mutableStateOf(TogetherView(members = session.members))
        private set

    /** Asked for when the microphone is turned on without the permission: the screen shows the system's question. */
    var onMicNeeded: () -> Unit = {}

    /** The server says the session is gone (the pass of a lost room was refused as over): the screen goes on without it. */
    var onGone: () -> Unit = {}

    /** The session's id on the server. */
    val sessionId: Long get() = session.id

    /** This profile's id: its face is first in the capsule. */
    val myId: Long get() = me.id

    private val host: Long = session.host.id

    /** The place followed: the server's or a peer's, or this device's own that is on its way to the server. */
    private var shared: TogetherState = session.state

    /** The highest seq the server or a peer is known to hold (this device's own puts count once the server took them). */
    private var seq: Long = session.state.seq

    /** The highest seq this device has put on its way (so that actions made in a row take one seq each). */
    private var outSeq: Long = session.state.seq

    /** This device's last action that the server could not be told of: put again after the next sync. */
    private var pending: TogetherState? = null

    /** The server's clock minus this device's (milliseconds). */
    private var offsetMs: Double = session.serverMs - joinedAt.toDouble()
    private var members: List<TogetherMember> = session.members

    /** Profiles that buffer now (by id), and those the viewer chose to start without. */
    private val waiters = LinkedHashMap<Long, Waiter>()
    private val ignored = HashSet<Long>()

    /** What each profile last said of itself (`wait`): false is «I have a picture». */
    private val lastWait = HashMap<Long, Boolean>()
    private var holdSince = UNSET
    private var heldPause = false

    /** [identity] is empty when its wait came before the room listed it (then it is found by its name). */
    private class Waiter(val name: String, var identity: String)

    /** The film has been started in this session (a playing state was shared): from then on nobody is waited for to «come». */
    private var played: Boolean = session.state.playing || session.state.seq > 1

    /** The ones asked have not all come yet (the film waits for them, once). */
    private var wasGathering = false

    /** This title's first frame was shown here (the next episode starts again from not shown). */
    private var arrived = false

    /** When ([now]) [arrived] came true. */
    private var arrivedAt = NEVER

    /** The title whose load [arrived] is about (0: not known yet). */
    private var watchedItem = 0L

    /** The session was not started when this device came in: the film is waited for to start (and says if it is ready). */
    private val opening: Boolean = !played
    private var reported = Reported.None

    private enum class Reported { None, Loading, Ready }

    private var bufferingSince = UNSET

    /** Others were told this device buffers (so the place is put and «ready» said when it ends). */
    private var sentWait = false

    /** «Ready» is owed to the others (the room was not there to take it). */
    private var owedReady = false
    private var rateActive = false
    private var lastSeekAt = NEVER

    /** When ([now]) this model last seeked to follow the room (not the viewer's seeks). */
    private var ownSeekAt = NEVER
    private var lastPlayTryAt = NEVER
    private var lastSyncAt = NEVER

    /** The title this model sent the player to, until the player has it. */
    private var movingTo = 0L

    /**
     * The viewer's balance of the film and the voices (0..1, [BALANCE_DEFAULT] until moved): how loud the others are and how far
     * the film goes down while somebody speaks. This device's own; the others never hear of it.
     */
    var balance: Double by mutableStateOf(clampBalance(balanceStore.load() ?: BALANCE_DEFAULT))
        private set

    private val ducker = Ducker(DUCK_REMOTE_SUSTAIN_MS, balance) { gain -> player.setGain(gain) }
    private var diagJob: Job? = null

    /** Room identity → profile id (learned from the messages that carry `by`) and → the name in the pass. */
    private val ids = HashMap<String, Long>()
    private val names = HashMap<String, String>()

    /** The identities in the room now (to see who has just come in). */
    private var inRoom: Set<String> = emptySet()
    private val speakUntil = LinkedHashMap<Long, Long>()
    private var nextKey = 1
    private var captionUntil = 0L
    private var noticeUntil = 0L
    private var hintUntil = 0L
    private var hintGiven = false
    private val reactionUntil = HashMap<Int, Long>()

    private var connection: RoomConnection? = null
    private var roomOn = false

    /** The microphone is to be on (the default; the viewer's own choice after that). */
    private var micWanted = true
    private var loop: Job? = null
    private var rejoinJob: Job? = null
    private var stopped = false

    /** Where the app was at the last beat, and whether the others' voices are let through now. */
    private var away = TogetherAway.None
    private var voicesOn = true

    // region Lifecycle

    /**
     * Joins the room at [rtc], learns the server's clock and place, and starts the loop. The data channel is in use as soon
     * as the room is up; the microphone is turned on after it, when it is allowed to the app (the film still plays together
     * without it, and the capsule shows the crossed microphone).
     */
    fun start(rtc: TogetherRtc) {
        if (stopped || loop != null) return
        loop = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                tick()
            }
        }
        watchedItem = player.itemId
        if (!player.loading()) {
            arrived = true
            arrivedAt = now()
        }
        scope.launch { measureClock() }
        // the server's own place and roster: the join's answer is older by now (a newcomer is never ahead of the room)
        scope.launch { resync() }
        // the host's place, paused, so those who come in now arrive where the host is (and wait for the others)
        if (shared.seq == 0L && shared.by == me.id) publish(player.positionSec(), playing = false)
        scope.launch { if (!joinRoom(rtc) && !stopped) rejoin() }
    }

    /** Ends the session on this device: the room, the loop, the film's gain and speed. */
    fun stop() {
        if (stopped) return
        stopped = true
        loop?.cancel()
        loop = null
        rejoinJob?.cancel()
        rejoinJob = null
        diagJob?.cancel()
        diagJob = null
        connection?.disconnect()
        connection = null
        player.setGain(1.0)
        if (rateActive) player.setRate(1.0)
    }

    // endregion

    // region The room

    private val listener = object : RoomListener {
        override fun onMessage(message: TogetherMessage, from: RoomPeer) = this@TogetherModel.onMessage(message, from)

        override fun onLevels(self: Double, others: Map<String, Double>) = this@TogetherModel.onLevels(self, others)

        override fun onPeers(peers: List<RoomPeer>) = this@TogetherModel.onParticipants(peers)

        override fun onLink(link: RoomLink) = this@TogetherModel.onLink(link)
    }

    /** Sends a message to the room; false when the room is not there to take it. */
    private fun send(message: TogetherMessage): Boolean = connection?.send(message) ?: false

    /** Joins the room (the data channel first, the microphone after); false when it could not. */
    private suspend fun joinRoom(rtc: TogetherRtc): Boolean {
        try {
            val joined = room.connect(rtc.url, rtc.token, listener)
            if (stopped) {
                joined.disconnect()
                return false
            }
            connection = joined
            roomOn = true
            joined.setVoices(voicesOn)
            joined.setVoiceGain(voiceGain(balance))
            reportVoice(joined)
            patch { copy(link = TogetherLink.Connected) }
            // the film comes out of the phone's speaker and into its microphone: said once, as the session begins
            if (!joined.withHeadset && !hintGiven) {
                hintGiven = true
                hintUntil = now() + HINT_MS
                patch { copy(headphonesHint = true) }
            }
            // whoever has the place newer than the snapshot says so
            send(TogetherMessage.Hello)
            reportArrival()
            // the system's question may stay open for as long as it likes: the room works meanwhile
            if (micWanted) scope.launch { turnMicOn(joined) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!stopped) patch { copy(link = TogetherLink.Lost) }
            return false
        }
    }

    /**
     * Moves the balance: kept on this device, the voices' gain and the film's dip follow at once, no reconnect. A value outside
     * 0..1 is kept to it.
     */
    fun changeBalance(value: Double) {
        if (stopped) return
        val next = clampBalance(value)
        if (next == balance) return
        balance = next
        balanceStore.save(next)
        ducker.setBalance(next, now())
        connection?.setVoiceGain(voiceGain(next))
    }

    /** Reports the voice to the server every [VOICE_DIAG_EVERY_MS] for as long as [joined] is the room this device is in. */
    private fun reportVoice(joined: RoomConnection) {
        diagJob?.cancel()
        diagJob = scope.launch {
            while (isActive && !stopped && connection === joined && roomOn) {
                delay(VOICE_DIAG_EVERY_MS)
                if (stopped || connection !== joined || !roomOn) return@launch
                try {
                    joined.diagnose()?.let { api.diag(sessionId, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // a report that did not go (too soon, not in, offline) is not worth a word: the next one follows
                }
            }
        }
    }

    private suspend fun turnMicOn(joined: RoomConnection) {
        if (!micAllowed()) {
            // the system's question is on its way (or was refused): crossed out, the hint comes with the answer
            patch { copy(micOn = false, micDenied = true) }
            return
        }
        val ok = try {
            joined.setMic(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (stopped || connection !== joined) return
        if (ok && away == TogetherAway.Background) {
            // the app went to the background while the microphone was coming on: the mute for it found it still off
            muteAgain(joined)
            return
        }
        patch { if (ok) copy(micOn = true, micDenied = false) else copy(micOn = false, micDenied = true, micHint = micHint + 1) }
    }

    /** The microphone came on as the app went away: off again, and it stays off on the way back like any mute for the background. */
    private suspend fun muteAgain(joined: RoomConnection) {
        micWanted = false
        try {
            joined.setMic(false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // the room went away: the microphone with it
        }
        patch { copy(micOn = false) }
    }

    private fun onLink(link: RoomLink) {
        if (stopped) return
        when (link) {
            RoomLink.Reconnecting -> patch { copy(link = TogetherLink.Reconnecting) }
            RoomLink.Connected -> {
                patch { copy(link = TogetherLink.Connected) }
                // the network blinked: what was said meanwhile is lost, the server's snapshot is not
                scope.launch { resync() }
                send(TogetherMessage.Hello)
            }
            RoomLink.Disconnected -> if (roomOn) {
                roomOn = false
                patch { copy(link = TogetherLink.Lost, micOn = false) }
                rejoin()
            }
        }
    }

    /** Joins the room again, with a growing wait between tries, for as long as the session lives. */
    private fun rejoin() {
        if (stopped || rejoinJob?.isActive == true) return
        rejoinJob = scope.launch {
            var attempt = 0
            while (isActive && !stopped && !roomOn) {
                delay(REJOIN_WAITS_MS[min(attempt, REJOIN_WAITS_MS.lastIndex)])
                if (stopped || roomOn) return@launch
                try {
                    val join = api.join(sessionId)
                    if (stopped) return@launch
                    connection?.disconnect()
                    connection = null
                    if (joinRoom(join.rtc)) {
                        resync()
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    // the session is over, or this profile is no longer in it: nothing to join
                    if (e.status in GONE) {
                        gone()
                        return@launch
                    }
                } catch (_: Exception) {
                    // the next try
                }
                attempt++
            }
        }
    }

    private fun gone() {
        if (stopped) return
        patch { copy(ended = true) }
        onGone()
    }

    // endregion

    // region The server's clock

    private suspend fun measureClock() {
        val samples = ArrayList<ClockSample>()
        for (i in 0 until CLOCK_PINGS) {
            if (stopped) return
            try {
                samples += api.sampleClock(now)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the next one
            }
            if (i < CLOCK_PINGS - 1) delay(CLOCK_GAP_MS)
        }
        if (samples.isNotEmpty() && !stopped) offsetMs = estimateOffset(samples)
    }

    private fun serverNow(): Long = (now() + offsetMs).roundToLong()

    // endregion

    // region The shared place

    /** The session's place again from the server (after a blink of the network), and who is in it. */
    suspend fun resync() {
        try {
            val latest = api.session(sessionId)
            if (stopped) return
            members = latest.members
            val st = latest.state
            val intent = pending
            if (intent != null) {
                // an action made while the server could not be reached: put again, unless somebody acted later than it
                pending = null
                if (st.seq > seq && st.atMs > intent.atMs) {
                    adopt(st, fromServer = true)
                } else {
                    if (st.seq > seq) seq = st.seq
                    publish(expectedPosition(intent, serverNow()), intent.playing, intent.itemId)
                }
            } else {
                adopt(st, fromServer = true)
            }
            patch { copy() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status in GONE) gone()
        } catch (_: Exception) {
            // the next poll or event tries again
        }
    }

    /** The roster changed (`together.changed`). */
    fun refresh(latest: TogetherSessionView) {
        if (stopped) return
        members = latest.members
        adopt(latest.state, fromServer = true)
        patch { copy() }
    }

    /** The server closed the session (`together.ended`). */
    fun end() {
        patch { copy(ended = true) }
        stop()
    }

    /**
     * A state from elsewhere (the channel, the server): taken when its seq is above the one held. At the same seq it is taken
     * only when it is the server's own ([fromServer]: a snapshot, or a state the room passed on as the server's): two clients
     * that put the same seq at once are decided by the server, in the same way for everyone. A state that the server has not
     * seen (this device's own, on its way) is not replaced by an older one.
     */
    private fun adopt(s: TogetherState, fromServer: Boolean = false) {
        val newer = s.seq > seq
        val tie = fromServer && s.seq == seq && s.seq >= shared.seq && s != shared
        if (!newer && !tie) return
        val prev = shared
        seq = max(seq, s.seq)
        outSeq = max(outSeq, seq)
        shared = s
        if (s.playing) played = true
        if (s.by != me.id) say(prev, s)
        if (s.itemId > 0 && s.itemId != player.itemId) {
            moveTo(s.itemId)
            return
        }
        lastSeekAt = NEVER
        syncLocal()
    }

    /** The player goes to another title (once while it loads it). */
    private fun moveTo(itemId: Long) {
        if (movingTo == itemId) return
        movingTo = itemId
        player.goToItem(itemId)
    }

    /** The state this device would put next: a seq above every one seen or put, not yet held. */
    private fun stateFor(position: Double, playing: Boolean, itemId: Long? = null) = TogetherState(
        itemId = itemId ?: shared.itemId.takeIf { it > 0 } ?: player.itemId,
        position = max(0.0, position),
        rate = 1.0,
        playing = playing,
        atMs = serverNow(),
        by = me.id,
        seq = max(seq, outSeq) + 1,
    )

    /** Takes a state of this device as the one followed and tells the room (the server's word is still to come). */
    private fun hold(s: TogetherState) {
        outSeq = max(outSeq, s.seq)
        shared = s
        if (s.playing) played = true
        send(TogetherMessage.StateChanged(s))
    }

    /** The server took this device's state: it is the server's now, whatever of the same seq was taken from the room meanwhile. */
    private fun acked(s: TogetherState) {
        seq = max(seq, s.seq)
        pending = null
        if (shared.seq <= s.seq && shared != s) {
            shared = s
            lastSeekAt = NEVER
            syncLocal()
        }
    }

    /** The server turned this device's state down (a stale seq): its own state is the truth, and the room is told so. */
    private fun overruled(theirs: TogetherState) {
        pending = null
        adopt(theirs, fromServer = true)
        send(TogetherMessage.StateChanged(theirs, server = true))
    }

    /** The server could not be reached (or failed): the action is kept to be put again, and uses up no seq meanwhile. */
    private fun unreached(s: TogetherState, e: Exception) {
        // a refusal (not in the session, not allowed) does not get better by trying again
        if (e is ApiException && e.status in 1..499) return
        pending = s
        outSeq = seq
        lastSyncAt = now()
    }

    /** Puts a new place (this device's action): held at once, told on the channel and to the server. */
    private fun publish(position: Double, playing: Boolean, itemId: Long? = null) {
        val s = stateFor(position, playing, itemId)
        hold(s)
        scope.launch {
            try {
                val result = api.putState(sessionId, s)
                if (stopped) return@launch
                when (result) {
                    is TogetherStateResult.Stale -> overruled(result.state)
                    is TogetherStateResult.Accepted -> acked(s)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!stopped) unreached(s, e)
            }
        }
    }

    /** The viewer pressed play or pause or moved the position. */
    fun transport(event: TogetherTransport) {
        // before the first frame the player is loading, not being driven: nothing of it is the viewer's place
        if (stopped || player.loading()) return
        when (event) {
            is TogetherTransport.Seek -> publish(event.toSec, shared.playing)
            TogetherTransport.Play, TogetherTransport.Pause -> {
                // a player stopped by something of its own is not the viewer's either
                if (player.blocked()) return
                publish(player.positionSec(), playing = event == TogetherTransport.Play)
            }
        }
        // a seek in flight is not a drift to correct
        lastSeekAt = now()
    }

    /**
     * The viewer's player goes on to another title (the next episode): everyone does, when the server allows it (a profile in
     * the session may not watch it, or it is no neighbour of the one playing: 403 and why). The server is asked first, so
     * nobody is sent where the session cannot go; only a refusal holds this player back, and then the room stops where it is,
     * at the end of this title, for everyone, and this device says why once.
     */
    fun announceItem(itemId: Long) {
        scope.launch {
            val refusal = announce(itemId)
            if (refusal == null) {
                // the player waited for the server's word
                moveTo(itemId)
            } else if (!stopped) {
                noticeUntil = now() + NOTICE_MS
                patch { copy(notice = TogetherNotice(nextKey++, refusal)) }
            }
        }
    }

    /** Null when the player may go to [itemId]; else what the server said. */
    private suspend fun announce(itemId: Long): String? {
        if (stopped || shared.itemId == itemId) return null
        repeat(ANNOUNCE_TRIES) {
            val s = stateFor(0.0, playing = true, itemId = itemId)
            outSeq = max(outSeq, s.seq)
            try {
                val result = api.putState(sessionId, s)
                if (stopped) return null
                when (result) {
                    is TogetherStateResult.Accepted -> {
                        hold(s)
                        acked(s)
                        return null
                    }
                    is TogetherStateResult.Stale -> {
                        // somebody put a place at the same moment: theirs is the truth; if it already goes there, so does this
                        overruled(result.state)
                        if (result.state.itemId == itemId) return null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.status == 403) {
                    outSeq = seq
                    // the title is over here and the room's place still runs: it stops, so nobody plays or seeks over the end
                    if (!stopped && shared.playing) publish(player.positionSec(), playing = false)
                    return e.message.orEmpty()
                }
                // the server is out of reach: the room still carries it, and the server is told when it is back
                if (!stopped) {
                    hold(s)
                    unreached(s, e)
                }
                return null
            }
        }
        return null
    }

    // endregion

    // region Messages

    private fun onMessage(message: TogetherMessage, from: RoomPeer) {
        if (stopped) return
        // the room may not list a sender that has only just joined yet: no identity, and the profile is in `by`
        if (from.identity.isNotEmpty()) names[from.identity] = from.name
        when (message) {
            is TogetherMessage.StateChanged -> adopt(message.s, fromServer = message.server)
            is TogetherMessage.React -> if (message.by != me.id) {
                if (from.identity.isNotEmpty()) ids[from.identity] = message.by
                showReaction(message.e, nameOf(message.by).ifEmpty { from.name })
            }
            is TogetherMessage.Wait -> {
                if (message.by == me.id) return
                if (from.identity.isNotEmpty()) ids[from.identity] = message.by
                lastWait[message.by] = message.waiting
                if (message.waiting) {
                    waiters[message.by] = Waiter(nameOf(message.by).ifEmpty { from.name }, from.identity)
                } else {
                    waiters.remove(message.by)
                    ignored.remove(message.by)
                }
                syncLocal()
                settle(now())
            }
            TogetherMessage.Hello -> greet()
        }
    }

    /** What a device that has just come in needs: the place held, and whether this device is ready (a film not started is waited for). */
    private fun greet() {
        if (shared.seq > 0) send(TogetherMessage.StateChanged(shared))
        if (opening && !played && reported != Reported.None) send(TogetherMessage.Wait(me.id, waiting = !arrived))
    }

    private fun nameOf(id: Long): String = members.firstOrNull { it.id == id }?.name.orEmpty()

    /**
     * The profile behind a room identity: learned from its messages, else the server's own identity of a profile (`u<id>`),
     * else by its name when only one profile has it.
     */
    private fun idOf(identity: String): Long? {
        ids[identity]?.let { return it }
        // the server says each member's identity in the room (`uid`), when it is a recent one
        if (identity.isNotEmpty()) members.firstOrNull { it.uid == identity }?.let { return it.id }
        if (identity.length > 1 && identity[0] == 'u') {
            identity.substring(1).toLongOrNull()?.let { id -> if (members.any { it.id == id }) return id }
        }
        val name = names[identity]?.takeIf { it.isNotEmpty() } ?: return null
        return members.filter { it.name == name }.singleOrNull()?.id
    }

    private fun onParticipants(list: List<RoomPeer>) {
        if (stopped) return
        val fresh = list.filter { it.identity !in inRoom }
        inRoom = list.mapTo(HashSet()) { it.identity }
        for (p in list) names[p.identity] = p.name
        val left = ArrayList<Long>()
        for ((id, w) in waiters) {
            if (w.identity.isEmpty()) {
                // its wait came before the room listed it: found by its name when only one in the room has it
                list.filter { it.name == w.name }.singleOrNull()?.let { w.identity = it.identity }
            } else if (w.identity !in inRoom) {
                // somebody who left the room is not waited for
                left += id
            }
        }
        for (id in left) {
            waiters.remove(id)
            ignored.remove(id)
        }
        // a device that has just joined may have lost the greeting it asked for: it is told without asking
        if (fresh.isNotEmpty()) greet()
        syncLocal()
        settle(now())
    }

    // endregion

    // region Following the place

    /** Who the film is held for now: (id, name). */
    private fun holders(): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        for ((id, w) in waiters) if (id !in ignored) out += id to w.name
        // the film has not been started: it waits for those asked who have not come
        if (!played) {
            for (m in members) {
                if (m.id == me.id || m.id in ignored || out.any { it.first == m.id }) continue
                if (m.status == TogetherStatus.INVITED) {
                    out += m.id to m.name
                } else if (m.status == TogetherStatus.JOINED && host == me.id && lastWait[m.id] != false) {
                    // the host starts it only for those who have shown a picture: joined on the server is not yet there
                    out += m.id to m.name
                }
            }
        }
        return out
    }

    private fun tryPlay(at: Long) {
        if (at - lastPlayTryAt < PLAY_RETRY_MS) return
        lastPlayTryAt = at
        player.play()
    }

    /** Makes the local video what the shared place says: held, paused, playing in step. */
    private fun syncLocal() {
        if (stopped || player.blocked()) return
        val at = now()
        val s = shared
        // the room is on another title (the next episode) than this player's, which is on its way there: what is shared is
        // that title's place, not this one's, so nothing is done to this one (a seek here would be put as its final progress)
        if (movingTo != 0L || (s.itemId > 0 && player.itemId > 0 && s.itemId != player.itemId)) return
        if (holders().isNotEmpty()) {
            if (!player.paused()) {
                player.pause()
                heldPause = true
            }
            return
        }
        // the room's place runs on past the title's end: held to the title's length
        val duration = player.durationSec()
        var expected = expectedPosition(s, serverNow())
        if (duration > 0) expected = min(expected, max(0.0, duration - END_HOLD_SEC))
        if (player.ended()) {
            // at the end of the title it stays there (playing it would start it over): unless the room has gone back
            if (duration <= 0 || expected > duration - SYNC_SEEK_DRIFT_SEC) return
            lastSeekAt = at
            ownSeekAt = at
            player.seek(expected)
            if (s.playing) tryPlay(at)
            return
        }
        if (heldPause) {
            heldPause = false
            if (s.playing && player.paused()) tryPlay(at)
        }
        // a paused room is not played for, not even by a video that has no picture yet
        if (!s.playing && !player.paused()) player.pause()
        // the first frame, or data, is still on its way: nothing to follow yet
        if (player.loading() || player.buffering()) return
        val local = player.positionSec()
        if (!s.playing) {
            if (rateActive) setRate(1.0)
            if (abs(local - expected) >= SYNC_IGNORE_DRIFT_SEC && at - lastSeekAt >= SEEK_COOLDOWN_MS) {
                lastSeekAt = at
                ownSeekAt = at
                player.seek(expected)
            }
            return
        }
        if (player.paused()) {
            tryPlay(at)
            return
        }
        when (val c = correction(local, expected, rateActive)) {
            Correction.None -> if (rateActive) setRate(1.0)
            is Correction.Rate -> setRate(c.rate)
            is Correction.Seek -> if (at - lastSeekAt >= SEEK_COOLDOWN_MS) {
                lastSeekAt = at
                ownSeekAt = at
                if (rateActive) setRate(1.0)
                player.seek(c.to)
            }
        }
    }

    private fun setRate(rate: Double) {
        rateActive = rate != 1.0
        // the player is asked, not remembered: a new source (a restarted stream) puts its speed back to 1
        if (player.rate() == rate) return
        player.setRate(rate)
    }

    /** «Начать без них»: the film goes on without those it waits for. */
    fun startWithout() {
        if (stopped) return
        for ((id, _) in holders()) ignored += id
        // a new place of this device's own: nobody is to seek over the time the wait took
        publish(player.positionSec(), playing = true)
        syncLocal()
        patch { copy() }
    }

    // endregion

    // region The loop

    /** One beat of the loop (every [TICK_MS] while the session runs; the tests call it by hand). */
    fun tick() {
        if (stopped) return
        val at = now()
        ducker.tick(at)
        watchTitle(at)
        if (!arrived && !player.loading()) {
            arrived = true
            arrivedAt = at
        }
        if (movingTo != 0L && player.itemId == movingTo) movingTo = 0L
        watchAway()
        watchBuffering(at)
        reportArrival()
        startWhenAllCame()
        keepInStep(at)
        syncLocal()
        settle(at)
    }

    /**
     * Another title is on in the player (the next episode): its first load is not a stall either, so [arrived] starts over. A
     * wait told for the title before is taken back.
     */
    private fun watchTitle(at: Long) {
        val item = player.itemId
        if (item == watchedItem) return
        val first = watchedItem == 0L
        watchedItem = item
        if (first) return
        arrived = false
        arrivedAt = NEVER
        ownSeekAt = NEVER
        bufferingSince = UNSET
        if (sentWait) {
            sentWait = false
            owedReady = true
        }
    }

    /**
     * The app is away (another app, the lock screen): the microphone is muted (the system silences it for an app that is not
     * on screen, and the others would hear nothing from a face that looks live; it stays muted on the way back, and the
     * capsule shows it), and the others' voices are held. In a picture-in-picture window they are heard while the film plays.
     */
    private fun watchAway() {
        val now = player.away()
        if (now == TogetherAway.Background && away != TogetherAway.Background) muteForAway()
        away = now
        val voices = when (now) {
            TogetherAway.None -> true
            TogetherAway.PictureInPicture -> !player.paused()
            TogetherAway.Background -> false
        }
        if (voices != voicesOn) {
            voicesOn = voices
            connection?.setVoices(voices)
        }
    }

    private fun muteForAway() {
        micWanted = false
        if (!view.micOn) return
        val joined = connection
        if (joined != null) scope.launch { runCatching { joined.setMic(false) } }
        patch { copy(micOn = false) }
    }

    /** Without the room, or with an action the server has not taken, the server's place is asked for every few seconds. */
    private fun keepInStep(at: Long) {
        if (!view.offline && pending == null) return
        if (at - lastSyncAt < SNAPSHOT_POLL_MS) return
        lastSyncAt = at
        scope.launch { resync() }
    }

    /**
     * The host starts the film once everyone asked has come and shown a picture (theirs is the `wait` that ends): the opening
     * place it put was paused. It starts from where its own player is, with a picture of its own.
     */
    private fun startWhenAllCame() {
        if (played || shared.by != me.id || host != me.id) return
        if (holders().isNotEmpty()) {
            wasGathering = true
            return
        }
        if (wasGathering && arrived) {
            wasGathering = false
            publish(player.positionSec(), playing = true)
        }
    }

    /**
     * A film not started yet is waited for: once in the room a device says it is loading (`wait`) or, if it has its first
     * frame already, that it is ready (`wait` ended), so the host does not start it before this device has a picture. A film
     * under way is not: coming in late is followed (the picture, then the room's place), not announced.
     */
    private fun reportArrival() {
        if (!opening || !roomOn || stopped) return
        val status = if (arrived) Reported.Ready else Reported.Loading
        if (reported == status) return
        // a film under way is not waited for: the next episode's load is told to nobody (only a «loading» already told is ended)
        if (status == Reported.Loading && played) return
        if (send(TogetherMessage.Wait(me.id, waiting = !arrived))) reported = status
    }

    /**
     * This device's own buffering, after its first frame: told to the others after a second (when the room can take it); when
     * it ends, the place is put again. The first load is not buffering, and a wait that went nowhere is not counted as told.
     */
    private fun watchBuffering(at: Long) {
        if (!arrived) return
        // a newcomer's own corrective seek in its first seconds (a stream that is restarted at the room's place) is part of
        // coming in, not a stall that holds everyone: the room does not pause for the joiner's catching up
        val coming = !sentWait && arrivedAt != NEVER && at - arrivedAt < ARRIVAL_GRACE_MS && ownSeekAt >= arrivedAt
        if (player.buffering() && !coming) {
            if (bufferingSince == UNSET) {
                bufferingSince = at
            } else if (!sentWait && at - bufferingSince >= (SYNC_BUFFER_WAIT_SEC * 1000).toLong()) {
                if (send(TogetherMessage.Wait(me.id, waiting = true))) sentWait = true
            }
        } else if (bufferingSince != UNSET) {
            bufferingSince = UNSET
            if (sentWait) {
                sentWait = false
                // the place first, then «ready»: the others take the new place while still held, and go on from it
                publish(player.positionSec(), shared.playing)
                owedReady = true
            }
        }
        if (owedReady && send(TogetherMessage.Wait(me.id, waiting = false))) owedReady = false
    }

    /** Time-driven parts of the view: the wait's button, the speakers' glow, the caption, the reactions, the notice. */
    private fun settle(at: Long) {
        val holders = holders()
        if (holders.isNotEmpty() && holdSince == UNSET) holdSince = at
        if (holders.isEmpty()) holdSince = UNSET
        val reactions = view.reactions.filter { (reactionUntil[it.key] ?: 0L) > at }
        reactionUntil.keys.retainAll(reactions.mapTo(HashSet()) { it.key })
        val caption = view.caption?.takeIf { at < captionUntil }
        val notice = view.notice?.takeIf { at < noticeUntil }
        val speaking = speakingIds(at)
        val hint = hintShown(at)
        val waiting = if (holders.isEmpty()) {
            null
        } else {
            TogetherWaiting(
                holders.map { it.first },
                holders.map { it.second },
                canStartWithout = holdSince != UNSET && at - holdSince >= SYNC_START_WITHOUT_MS,
            )
        }
        val v = view
        if (reactions.size != v.reactions.size || caption != v.caption || notice != v.notice || speaking != v.speaking ||
            waiting != v.waiting || hint != v.headphonesHint
        ) {
            patch { copy(reactions = reactions, caption = caption, notice = notice, speaking = speaking, waiting = waiting, headphonesHint = hint) }
        }
    }

    private fun hintShown(at: Long): Boolean = view.headphonesHint && at < hintUntil

    // endregion

    // region Voices

    /** [others] are the levels of the voices in the room by room identity. */
    private fun onLevels(self: Double, others: Map<String, Double>) {
        if (stopped) return
        val at = now()
        var loudest = 0.0
        for ((identity, level) in others) {
            loudest = max(loudest, level)
            if (level < DUCK_LEVEL_THRESHOLD) continue
            idOf(identity)?.let { speakUntil[it] = at + SPEAK_HOLD_MS }
        }
        val micOn = view.micOn
        if (self >= DUCK_LEVEL_THRESHOLD && micOn) speakUntil[me.id] = at + SPEAK_HOLD_MS
        ducker.remoteLevel(loudest, at)
        ducker.selfLevel(if (micOn) self else 0.0, at)
        settle(at)
    }

    private fun speakingIds(at: Long): List<Long> {
        val out = ArrayList<Long>()
        val voices = speakUntil.entries.iterator()
        while (voices.hasNext()) {
            val (id, until) = voices.next()
            if (until > at) out += id else voices.remove()
        }
        return out.sorted()
    }

    /**
     * Turns the microphone on or off. Without the permission the question is asked ([onMicNeeded]) and the capsule says
     * why the microphone is off; a refusal is told ([TogetherView.micDenied]) and the film goes on.
     */
    suspend fun toggleMic() {
        if (stopped) return
        val joined = connection
        if (view.micOn) {
            micWanted = false
            joined?.setMic(false)
            patch { copy(micOn = false) }
            return
        }
        micWanted = true
        if (!micAllowed()) {
            patch { copy(micOn = false, micDenied = true, micHint = micHint + 1) }
            onMicNeeded()
            return
        }
        if (joined == null || !roomOn) return
        val ok = try {
            joined.setMic(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (stopped) return
        if (ok && away == TogetherAway.Background) {
            muteAgain(joined)
            return
        }
        patch { if (ok) copy(micOn = true, micDenied = false) else copy(micOn = false, micDenied = true, micHint = micHint + 1) }
    }

    /** The system answered the microphone question ([onMicNeeded], or the one asked when the session began): on when it was allowed. */
    suspend fun micPermissionAnswered(granted: Boolean) {
        if (stopped) return
        if (granted) {
            val joined = connection
            if (!view.micOn && joined != null && roomOn) turnMicOn(joined)
        } else {
            patch { copy(micOn = false, micDenied = true, micHint = micHint + 1) }
        }
    }

    // endregion

    // region Reactions and captions

    fun react(emoji: String) {
        if (stopped || emoji !in REACTIONS) return
        send(TogetherMessage.React(emoji, me.id))
        showReaction(emoji, me.name)
    }

    private fun showReaction(emoji: String, name: String) {
        val key = nextKey++
        reactionUntil[key] = now() + TogetherProtocol.REACTION_MS
        patch { copy(reactions = reactions + FloatingReaction(key, emoji, name)) }
    }

    /** Says what another profile did: a pause, a start, a seek, another title. */
    private fun say(prev: TogetherState, s: TogetherState) {
        val name = nameOf(s.by)
        if (name.isEmpty()) return
        val kind = when {
            s.itemId > 0 && prev.itemId > 0 && s.itemId != prev.itemId -> TogetherCaption.Kind.Next
            s.playing != prev.playing -> if (s.playing) TogetherCaption.Kind.Play else TogetherCaption.Kind.Pause
            abs(expectedPosition(s, s.atMs) - expectedPosition(prev, s.atMs)) > SAY_SEEK_SEC -> TogetherCaption.Kind.Seek
            else -> return
        }
        captionUntil = now() + CAPTION_MS
        patch { copy(caption = TogetherCaption(nextKey++, kind, name)) }
    }

    // endregion

    private fun patch(change: TogetherView.() -> TogetherView) {
        view = view.change().copy(members = members)
    }

    companion object {
        /** A corrective seek is made at most this often (milliseconds). */
        const val SEEK_COOLDOWN_MS = 3_000L

        /** What an action's caption stays on screen (milliseconds). */
        const val CAPTION_MS = 2_000L

        /** What a refusal's words stay on screen (milliseconds). */
        const val NOTICE_MS = 5_000L

        /** The loop's period (milliseconds). */
        const val TICK_MS = 100L

        /** While the room is lost or an action is not with the server, the server's place is asked for this often (milliseconds). */
        const val SNAPSHOT_POLL_MS = 5_000L

        /** A play() that did not take is tried again after this (milliseconds). */
        private const val PLAY_RETRY_MS = 1_500L

        /** What «Лучше в наушниках» stays on screen (milliseconds). */
        const val HINT_MS = 7_000L

        /** After coming in, a seek the model makes to follow the room is not counted as a stall for this long (milliseconds). */
        const val ARRIVAL_GRACE_MS = 10_000L

        /** How long a voice counts as speaking after its last loud reading: the capsule's glow does not flicker. */
        private const val SPEAK_HOLD_MS = 300L

        /** A move of the place by more than this (seconds) is told as a seek. */
        private const val SAY_SEEK_SEC = 2.0

        /** The player holds a seek to this much (seconds) before the title's end; the expected place is held to the same. */
        private const val END_HOLD_SEC = 0.5

        /** How many times a move to another title is put again after the server found the place stale. */
        private const val ANNOUNCE_TRIES = 3

        /** Clock pings at the start, and between them (milliseconds). */
        private const val CLOCK_PINGS = 5
        private const val CLOCK_GAP_MS = 150L

        /** The room is joined again after it was lost, for as long as the session lives: the waits between tries, the last repeating (ms). */
        private val REJOIN_WAITS_MS = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000)

        /** What the server answers when the session is over or this profile is not in it any more. */
        private val GONE = listOf(403, 404, 410)

        private const val NEVER = Long.MIN_VALUE / 4
        private const val UNSET = Long.MIN_VALUE
    }
}
