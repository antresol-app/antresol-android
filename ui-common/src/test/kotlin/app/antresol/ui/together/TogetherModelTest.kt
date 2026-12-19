package app.antresol.ui.together

import app.antresol.core.api.ApiException
import app.antresol.core.together.REACTIONS
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherConfig
import app.antresol.core.together.TogetherJoin
import app.antresol.core.together.TogetherMember
import app.antresol.core.together.TogetherMessage
import app.antresol.core.together.TogetherPerson
import app.antresol.core.together.TogetherProfile
import app.antresol.core.together.TogetherRtc
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherState
import app.antresol.core.together.TogetherStateResult
import app.antresol.core.together.TogetherStatus
import app.antresol.core.together.VoiceDiag
import app.antresol.core.together.duckGain
import app.antresol.core.together.voiceGain
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TogetherModel]: the rules that keep a watched-together session in step and out of a loop. The clock is the test's own
 * (`now`), the loop is stepped by hand with `tick()`, the player, the room and the server are fakes.
 */
class TogetherModelTest {
    private val me = TogetherProfile(id = 1, name = "Мама")
    private val dad = TogetherMember(id = 2, name = "Папа", status = TogetherStatus.JOINED)
    private val kid = TogetherMember(id = 3, name = "Саша", status = TogetherStatus.JOINED)

    /** The session's server clock started this far from the device's (the test's `now` starts at 0). */
    private val serverBase = 1_000_000L
    private var t = 0L

    private class FakePlayer : TogetherPlayer {
        override var itemId = 42L
        var position = 0.0
        var duration = 0.0
        var isPaused = false
        var isLoading = false
        var isBuffering = false
        var isEnded = false
        var isBlocked = false
        var awayNow = TogetherAway.None
        var currentRate = 1.0
        var currentGain = 1.0
        val calls = ArrayList<String>()
        override fun positionSec() = position
        override fun durationSec() = duration
        override fun paused() = isPaused
        override fun loading() = isLoading
        override fun buffering() = isBuffering
        override fun ended() = isEnded
        override fun blocked() = isBlocked
        override fun away() = awayNow
        override fun play() {
            calls += "play"
            isPaused = false
        }
        override fun pause() {
            calls += "pause"
            isPaused = true
        }
        override fun seek(toSec: Double) {
            calls += "seek ${String.format(java.util.Locale.ROOT, "%.1f", toSec)}"
            position = toSec
        }
        override fun rate() = currentRate
        override fun setRate(rate: Double) {
            calls += "rate $rate"
            currentRate = rate
        }
        override fun setGain(gain: Double) {
            currentGain = gain
        }
        override fun goToItem(itemId: Long) {
            calls += "item $itemId"
        }
    }

    private class FakeRoom(var micWorks: Boolean = true, val connectFailures: Int = 0, val headset: Boolean = true) : RoomClient {
        lateinit var listener: RoomListener
        val sent = ArrayList<TogetherMessage>()
        var connected: Boolean = false
        var connects = 0

        /** While set, the microphone's answer is not given (the system's question is on screen). */
        var micGate: CompletableDeferred<Boolean>? = null
        var micCalls = 0

        /** What the voices were let through as, in the order it was said. */
        val voices = ArrayList<Boolean>()

        /** The connection made last. */
        var last: Connection? = null

        inner class Connection : RoomConnection {
            override var micOn: Boolean = false
            override val withHeadset: Boolean get() = headset
            override fun setVoices(on: Boolean) {
                voices += on
            }

            /** The gains the voices were set to, in the order it was said. */
            val gains = ArrayList<Double>()
            var diagnosis: VoiceDiag? = VoiceDiag(mode = "in_communication")
            override fun setVoiceGain(gain: Double) {
                gains += gain
            }
            override suspend fun diagnose(): VoiceDiag? = diagnosis
            override fun send(message: TogetherMessage): Boolean {
                sent += message
                return true
            }
            override suspend fun setMic(on: Boolean): Boolean {
                micCalls++
                micGate?.let { if (on && !it.await()) return false }
                if (on && !micWorks) return false
                micOn = on
                return true
            }
            override fun disconnect() {
                connected = false
            }
        }

        override suspend fun connect(url: String, token: String, listener: RoomListener): RoomConnection {
            this.listener = listener
            connects++
            if (connects <= connectFailures) error("down")
            connected = true
            return Connection().also { last = it }
        }
    }

    private inner class FakeApi : TogetherApi {
        val puts = ArrayList<TogetherState>()
        var putAnswer: (TogetherState) -> TogetherStateResult = { TogetherStateResult.Accepted(it) }
        var latest: TogetherSessionView? = null
        var joinAnswer: TogetherJoin? = null
        var clockCalls = 0
        var sessionCalls = 0
        override suspend fun config() = TogetherConfig(available = true)
        override suspend fun people(itemId: Long): List<TogetherPerson> = emptyList()
        override suspend fun create(itemId: Long, invite: List<Long>): TogetherSessionView = error("not here")
        override suspend fun mine(): List<TogetherSessionView> = emptyList()
        override suspend fun session(id: Long): TogetherSessionView {
            sessionCalls++
            return latest ?: error("no session")
        }
        override suspend fun join(id: Long): TogetherJoin = joinAnswer ?: error("not here")
        override suspend fun leave(id: Long) = Unit
        override suspend fun decline(id: Long) = Unit
        override suspend fun invite(id: Long, users: List<Long>) = Unit
        override suspend fun putState(id: Long, state: TogetherState): TogetherStateResult {
            puts += state
            return putAnswer(state)
        }
        val diags = ArrayList<VoiceDiag>()
        var diagRefusals = 0
        override suspend fun diag(id: Long, report: VoiceDiag) {
            if (diagRefusals > 0) {
                diagRefusals--
                throw ApiException(status = 429, message = "too often")
            }
            diags += report
        }
        override suspend fun clock(): Long {
            clockCalls++
            return serverBase + t
        }
    }

    private fun state(
        position: Double,
        playing: Boolean = true,
        seq: Long,
        by: Long = 2,
        itemId: Long = 42,
        atMs: Long = serverBase + t,
    ) = TogetherState(itemId = itemId, position = position, rate = 1.0, playing = playing, atMs = atMs, by = by, seq = seq)

    private fun sessionOf(state: TogetherState, vararg others: TogetherMember, hostId: Long = 1) = TogetherSessionView(
        id = 9,
        host = TogetherProfile(hostId),
        members = listOf(TogetherMember(1, "Мама", status = TogetherStatus.JOINED)) + others,
        state = state,
        serverMs = serverBase,
    )

    private class Rig(val model: TogetherModel, val player: FakePlayer, val room: FakeRoom, val api: FakeApi)

    /** A joined session, the room up. */
    private fun TestScope.rig(
        initial: TogetherState = state(position = 0.0, playing = true, seq = 1),
        others: List<TogetherMember> = listOf(dad),
        room: FakeRoom = FakeRoom(),
        player: FakePlayer = FakePlayer(),
        micAllowed: () -> Boolean = { true },
        /** The player shows its first frame at once (false: it is still loading). */
        loaded: Boolean = true,
        hostId: Long = 1,
        balanceStore: TogetherBalanceStore = TogetherBalanceStore.Memory(),
    ): Rig {
        val api = FakeApi()
        val model = TogetherModel(
            session = sessionOf(initial, *others.toTypedArray(), hostId = hostId),
            me = me,
            player = player,
            room = room,
            api = api,
            scope = backgroundScope,
            now = { t },
            micAllowed = micAllowed,
            balanceStore = balanceStore,
        )
        // where the others are, as a player that has loaded would be
        if (loaded) player.position = initial.position else player.isLoading = true
        model.start(TogetherRtc("https://x/rtc", "token"))
        runCurrent()
        player.calls.clear()
        return Rig(model, player, room, api)
    }

    private fun Rig.fromRoom(message: TogetherMessage, who: TogetherMember = dad) =
        room.listener.onMessage(message, RoomPeer("u${who.id}", who.name))

    private fun Rig.step(ms: Long) {
        t += ms
        model.tick()
    }

    /** A voice at [level] for [ms] milliseconds, a reading every 50 ms as the room gives them. */
    private fun Rig.voice(identity: String, level: Double, ms: Long) {
        var spent = 0L
        while (spent < ms) {
            room.listener.onLevels(0.0, mapOf(identity to level))
            step(50)
            spent += 50
        }
    }

    // A state with a higher seq moves the player: far off, a seek to where the others are; a little off, a nudge of the speed.
    @Test
    fun aNewerStateFarFromHereSeeksAndNearOnlyNudgesTheSpeed() = runTest {
        val r = rig()
        r.player.position = 5.0
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 2)))
        assertTrue(r.player.calls.toString(), "seek 100.0" in r.player.calls)

        r.player.calls.clear()
        r.player.position = 100.6 // half a second ahead of where they are
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 3)))
        assertEquals(listOf("rate 0.95"), r.player.calls)
        assertEquals(0.95, r.player.currentRate, 0.0)
    }

    // A stale state (the same or a lower seq) is dropped: it neither moves the player nor puts back an older place.
    @Test
    fun aStaleStateIsIgnored() = runTest {
        val r = rig()
        r.player.position = 0.0
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 5)))
        r.player.calls.clear()
        r.fromRoom(TogetherMessage.StateChanged(state(position = 300.0, seq = 4)))
        r.fromRoom(TogetherMessage.StateChanged(state(position = 300.0, seq = 5)))
        assertEquals(emptyList<String>(), r.player.calls)
    }

    // Somebody who buffers says `wait`: the player pauses at once, «Ждём Папу…» shows, and when he is ready it plays on.
    @Test
    fun aWaitFromAnotherPausesAndNamesHim() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 2))
        r.player.position = 10.0
        r.fromRoom(TogetherMessage.Wait(by = 2, waiting = true))
        assertTrue(r.player.isPaused)
        r.step(100)
        assertEquals(listOf("Папа"), r.model.view.waiting?.names)
        assertFalse(r.model.view.waiting!!.canStartWithout)

        r.fromRoom(TogetherMessage.Wait(by = 2, waiting = false))
        assertNull(r.model.view.waiting)
        assertFalse("it plays on", r.player.isPaused)
    }

    // «Начать без него» is offered after 20 s of waiting, and starts the film for everyone with a place of this device's own.
    @Test
    fun startWithoutComesAfterTwentySecondsAndPublishesAPlace() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 2))
        r.fromRoom(TogetherMessage.Wait(by = 2, waiting = true))
        r.step(100)
        r.step(19_000)
        assertFalse(r.model.view.waiting!!.canStartWithout)
        r.step(1_000)
        assertTrue(r.model.view.waiting!!.canStartWithout)

        r.model.startWithout()
        runCurrent()
        r.step(100)
        assertNull(r.model.view.waiting)
        val sent = r.room.sent.filterIsInstance<TogetherMessage.StateChanged>().last().s
        assertTrue(sent.playing)
        assertEquals(1L, sent.by)
        assertTrue("a newer seq than the one held", sent.seq > 2)
        assertEquals(sent, r.api.puts.last())
    }

    // `hello` from somebody who came in: this device answers with the place it holds, when it holds one.
    @Test
    fun aHelloIsAnsweredWithTheHeldState() = runTest {
        val r = rig()
        val held = state(position = 50.0, seq = 7)
        r.fromRoom(TogetherMessage.StateChanged(held))
        r.room.sent.clear()
        r.fromRoom(TogetherMessage.Hello, kid)
        assertEquals(listOf<TogetherMessage>(TogetherMessage.StateChanged(held)), r.room.sent)
    }

    // This device says `hello` once it is in the room, and answers nothing while it has no place at all (seq 0).
    @Test
    fun itSaysHelloWhenItJoinsAndHoldsBackWithoutAPlace() = runTest {
        val r = rig(initial = state(position = 0.0, playing = false, seq = 0, by = 2))
        assertTrue(r.room.sent.first() is TogetherMessage.Hello)
        r.room.sent.clear()
        r.fromRoom(TogetherMessage.Hello, kid)
        assertTrue(r.room.sent.none { it is TogetherMessage.StateChanged })
    }

    // A voice of somebody else ducks the film (-20 dB at the middle balance, 0.1) within 150 ms, and it comes back after the silence.
    @Test
    fun aVoiceDucksTheFilmAndItComesBack() = runTest {
        val r = rig()
        r.voice("u2", 0.3, 400)
        r.step(160)
        assertTrue("ducked, gain ${r.player.currentGain}", r.player.currentGain < 0.3)
        assertEquals(listOf(2L), r.model.view.speaking)

        // silence: the hold, 0.8 s, and the release
        r.room.listener.onLevels(0.0, mapOf("u2" to 0.0))
        r.step(2_500)
        assertEquals(1.0, r.player.currentGain, 0.0001)
        assertTrue(r.model.view.speaking.isEmpty())
    }

    // Own voice ducks the film less (the film is only a little quieter while you speak), and only while the microphone is on.
    @Test
    fun ownVoiceDucksOnlyWithTheMicrophoneOn() = runTest {
        val r = rig()
        assertTrue(r.model.view.micOn)
        r.room.listener.onLevels(0.3, emptyMap())
        r.step(120)
        assertTrue("the microphone is on: ${r.player.currentGain}", r.player.currentGain < 1.0 && r.player.currentGain > 0.3)
        assertEquals(listOf(1L), r.model.view.speaking)
    }

    // The microphone refused when joining: crossed out, the hint counts once, and the film plays on in step.
    @Test
    fun aRefusedMicrophoneIsToldAndTheFilmPlaysOn() = runTest {
        val r = rig(room = FakeRoom(micWorks = false))
        assertFalse(r.model.view.micOn)
        assertTrue(r.model.view.micDenied)
        assertEquals(1, r.model.view.micHint)
        assertEquals(TogetherLink.Connected, r.model.view.link)

        // a tap tries again: refused again, the hint shows again
        r.model.toggleMic()
        assertTrue(r.model.view.micDenied)
        assertEquals(2, r.model.view.micHint)

        // the film still follows the others
        r.fromRoom(TogetherMessage.StateChanged(state(position = 90.0, seq = 3)))
        assertTrue("seek 90.0" in r.player.calls)
    }

    // No permission for the microphone: joining goes on without it; a tap asks the system, and an answer turns it on.
    @Test
    fun withoutThePermissionATapAsksAndAnAnswerTurnsItOn() = runTest {
        var allowed = false
        val r = rig(micAllowed = { allowed })
        assertFalse(r.model.view.micOn)
        assertEquals(TogetherLink.Connected, r.model.view.link)
        assertEquals("the room did not wait for the microphone", 0, r.room.micCalls)

        var asked = 0
        r.model.onMicNeeded = { asked++ }
        r.model.toggleMic()
        assertEquals(1, asked)
        assertTrue(r.model.view.micDenied)

        allowed = true
        r.model.micPermissionAnswered(granted = true)
        assertTrue(r.model.view.micOn)
        assertFalse(r.model.view.micDenied)

        // and off again by a tap
        r.model.toggleMic()
        assertFalse(r.model.view.micOn)
    }

    // The viewer's own play, pause and seek become a newer place, told on the channel and put to the server.
    @Test
    fun theViewersOwnActionsArePublished() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        r.player.position = 12.0
        r.model.transport(TogetherTransport.Pause)
        runCurrent()
        val paused = r.api.puts.last()
        assertFalse(paused.playing)
        assertEquals(12.0, paused.position, 0.0)
        assertEquals(4L, paused.seq)
        assertEquals(1L, paused.by)
        assertEquals(TogetherMessage.StateChanged(paused), r.room.sent.last())

        r.model.transport(TogetherTransport.Seek(300.0))
        runCurrent()
        val moved = r.api.puts.last()
        assertEquals(300.0, moved.position, 0.0)
        assertEquals(5L, moved.seq)
        assertFalse("a seek keeps what it was: paused", moved.playing)
    }

    // The server's answer to a stale put is the truth: it is adopted (the player goes there), even at the same seq.
    @Test
    fun aStalePutAdoptsTheServersState() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        val theirs = state(position = 500.0, seq = 4, by = 2)
        r.api.putAnswer = { TogetherStateResult.Stale(theirs) }
        r.model.transport(TogetherTransport.Pause) // seq 4 of this device, refused
        runCurrent()
        assertTrue("went to the server's place: ${r.player.calls}", "seek 500.0" in r.player.calls)
    }

    // Loop guard: after a corrective seek the next one waits three seconds, and there is none while the video buffers.
    @Test
    fun aCorrectiveSeekWaitsItsCooldownAndNeverWhileBuffering() = runTest {
        val r = rig()
        r.player.position = 0.0
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 2)))
        assertEquals(listOf("seek 100.0"), r.player.calls)

        // the player lands wrong again at once (the stream restarted somewhere else): not seeked again for 3 s
        r.player.calls.clear()
        r.player.position = 20.0
        r.step(100)
        r.step(1_000)
        assertTrue(r.player.calls.toString(), r.player.calls.none { it.startsWith("seek") })
        r.step(2_500)
        assertTrue(r.player.calls.toString(), r.player.calls.any { it.startsWith("seek") })

        // buffering: nothing is followed
        r.player.calls.clear()
        r.player.isBuffering = true
        r.player.position = 0.0
        r.step(5_000)
        assertTrue(r.player.calls.toString(), r.player.calls.none { it.startsWith("seek") })
    }

    // A client that buffers for over a second says so; when it is ready it puts its place first, then says it is done.
    @Test
    fun ownBufferingIsToldAfterASecondAndTheNewPlaceComesBeforeDone() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 2))
        r.player.position = 10.0
        r.player.isBuffering = true
        r.step(100)
        r.step(900)
        assertTrue("not yet a second", r.room.sent.none { it is TogetherMessage.Wait })
        r.step(200)
        assertEquals(TogetherMessage.Wait(1, true), r.room.sent.filterIsInstance<TogetherMessage.Wait>().single())

        r.room.sent.clear()
        r.player.isBuffering = false
        r.player.position = 12.0
        r.step(100)
        assertEquals(2, r.room.sent.size)
        assertTrue(r.room.sent[0] is TogetherMessage.StateChanged)
        assertEquals(TogetherMessage.Wait(1, false), r.room.sent[1])
        assertEquals(12.0, (r.room.sent[0] as TogetherMessage.StateChanged).s.position, 0.0)
    }

    // A short stall (under a second) is nobody else's business.
    @Test
    fun aShortStallIsNotTold() = runTest {
        val r = rig()
        r.player.isBuffering = true
        r.step(100)
        r.step(500)
        r.player.isBuffering = false
        r.step(100)
        assertTrue(r.room.sent.none { it is TogetherMessage.Wait })
        assertNull(r.api.puts.lastOrNull { it.by == 1L && it.seq > 1 })
    }

    // The host's opening place is paused, and the film waits for those asked who have not come and for those who have not shown a
    // picture; it starts when every one of them has said so.
    @Test
    fun theHostWaitsForTheAskedAndStartsWhenTheyHaveAPicture() = runTest {
        val invitedDad = dad.copy(status = TogetherStatus.INVITED)
        val opening = TogetherState(itemId = 42, position = 0.0, playing = false, atMs = serverBase, by = 1, seq = 0)
        val r = rig(initial = opening, others = listOf(invitedDad))
        assertEquals(false, r.api.puts.first().playing)
        assertEquals(1L, r.api.puts.first().seq)
        r.step(100)
        assertEquals(listOf("Папа"), r.model.view.waiting?.names)
        assertTrue(r.player.isPaused)

        // he came in, but has no picture yet: joined on the server is not yet there
        r.model.refresh(sessionOf(r.api.puts.first(), dad))
        r.fromRoom(TogetherMessage.Wait(by = 2, waiting = true))
        r.step(100)
        assertEquals(listOf("Папа"), r.model.view.waiting?.names)
        assertEquals("not started yet", 1, r.api.puts.size)

        // his picture
        r.fromRoom(TogetherMessage.Wait(by = 2, waiting = false))
        r.step(100)
        runCurrent()
        assertNull(r.model.view.waiting)
        val started = r.api.puts.last()
        assertTrue(started.playing)
        assertEquals(2L, started.seq)
    }

    // A guest of a film not started says it is loading, and that it is ready at its first frame; a newcomer's hello hears it again.
    @Test
    fun aGuestSaysItIsLoadingAndThenReady() = runTest {
        val opening = state(position = 0.0, playing = false, seq = 1, by = 2)
        val r = rig(initial = opening, others = listOf(dad), loaded = false, hostId = 2)
        assertEquals(listOf<TogetherMessage>(TogetherMessage.Hello, TogetherMessage.Wait(1, true)), r.room.sent.toList())
        r.player.isLoading = false
        r.step(100)
        assertEquals(TogetherMessage.Wait(1, false), r.room.sent.last())

        r.room.sent.clear()
        r.fromRoom(TogetherMessage.Hello, kid)
        assertTrue(TogetherMessage.Wait(1, false) in r.room.sent)
    }

    // What somebody else does is said for two seconds: «Папа ставит паузу».
    @Test
    fun whatAnotherDoesIsCaptionedForTwoSeconds() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 2))
        r.fromRoom(TogetherMessage.StateChanged(state(position = 11.0, playing = false, seq = 3, by = 2)))
        r.step(100)
        val caption = r.model.view.caption
        assertNotNull(caption)
        assertEquals(TogetherCaption.Kind.Pause, caption!!.kind)
        assertEquals("Папа", caption.name)
        r.step(2_100)
        assertNull(r.model.view.caption)
    }

    // A reaction floats for two seconds, own and others'.
    @Test
    fun reactionsFloatForTwoSeconds() = runTest {
        val r = rig()
        val heart = REACTIONS.first()
        r.fromRoom(TogetherMessage.React(REACTIONS.last(), by = 2))
        r.model.react(heart)
        assertEquals(2, r.model.view.reactions.size)
        assertEquals("Папа", r.model.view.reactions.first().name)
        assertTrue(r.room.sent.any { it == TogetherMessage.React(heart, 1) })
        r.step(2_100)
        assertTrue(r.model.view.reactions.isEmpty())
    }

    // The next episode: an announcement carries the title; a place for another title sends the player there once.
    @Test
    fun anotherTitleMovesEveryone() = runTest {
        val r = rig()
        r.fromRoom(TogetherMessage.StateChanged(state(position = 0.0, seq = 5, itemId = 43)))
        assertEquals(listOf("item 43"), r.player.calls.filter { it.startsWith("item") })
        // the player takes a moment to load it: not asked twice
        r.step(100)
        r.step(100)
        assertEquals(1, r.player.calls.count { it.startsWith("item") })
        // it is there
        r.player.itemId = 43
        r.step(100)

        // the viewer chose the next one here: the room and this device hear of it once the server took it
        r.player.calls.clear()
        r.room.sent.clear()
        r.model.announceItem(44)
        assertTrue("not before the server answered", r.player.calls.none { it.startsWith("item") })
        assertTrue(r.room.sent.none { it is TogetherMessage.StateChanged })
        runCurrent()
        val announced = r.api.puts.last()
        assertEquals(44L, announced.itemId)
        assertEquals(0.0, announced.position, 0.0)
        assertTrue(announced.playing)
        assertEquals(TogetherMessage.StateChanged(announced), r.room.sent.last())
        assertEquals(listOf("item 44"), r.player.calls.filter { it.startsWith("item") })
    }

    // The player is held by something of its own (a question, an error): the session leaves it be.
    @Test
    fun aBlockedPlayerIsLeftBe() = runTest {
        val r = rig()
        r.player.isBlocked = true
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 3)))
        r.fromRoom(TogetherMessage.Wait(by = 2, waiting = true))
        assertEquals(emptyList<String>(), r.player.calls)
    }

    // Leaving gives the film back as the viewer set it: full volume, normal speed.
    @Test
    fun stoppingRestoresVolumeAndSpeed() = runTest {
        val r = rig()
        r.voice("u2", 0.5, 400)
        r.player.position = 100.6
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 3)))
        assertEquals(0.95, r.player.currentRate, 0.0)
        r.model.stop()
        assertEquals(1.0, r.player.currentGain, 0.0)
        assertEquals(1.0, r.player.currentRate, 0.0)
        assertFalse(r.room.connected)
    }

    // The voice room that cannot be reached leaves the film in step by the server's snapshots; the link says so.
    @Test
    fun anUnreachableRoomIsLost() = runTest {
        val failing = FakeRoom(connectFailures = 1_000)
        val api = FakeApi()
        val model = TogetherModel(sessionOf(state(0.0, seq = 1), dad), me, FakePlayer(), failing, api, backgroundScope, { t })
        model.start(TogetherRtc("u", "t"))
        runCurrent()
        assertEquals(TogetherLink.Lost, model.view.link)
        assertTrue(model.view.offline)
    }

    // The loop runs by itself once started: a beat every 100 ms.
    @Test
    fun theLoopTicksOnItsOwn() = runTest {
        val r = rig()
        r.room.listener.onLevels(0.0, mapOf("u2" to 0.3))
        t += 100
        advanceTimeBy(150)
        assertEquals(listOf(2L), r.model.view.speaking)
    }

    // Loading a title is not buffering: before the first frame nothing is told or put, and the viewer's taps are not a place.
    @Test
    fun loadingATitleIsNotBuffering() = runTest {
        val r = rig(loaded = false)
        r.player.isBuffering = true
        r.step(100)
        r.step(5_000)
        assertTrue("loading", r.room.sent.none { it is TogetherMessage.Wait })
        r.model.transport(TogetherTransport.Pause)
        runCurrent()
        assertTrue("a tap before the first frame is not a place", r.api.puts.isEmpty())

        // the first frame (where the room is by now, so no corrective seek is made): from now on a stall of over a second is told
        r.player.isLoading = false
        r.player.isBuffering = false
        r.player.position = 5.2
        r.step(100)
        r.player.isBuffering = true
        r.step(100)
        r.step(1_100)
        assertEquals(1, r.room.sent.count { it is TogetherMessage.Wait })
    }

    // A joiner follows the snapshot it joined with (it seeks to where the others are) and puts nothing of its own.
    @Test
    fun aJoinerSeeksToTheSnapshotAndPutsNothingOfItsOwn() = runTest {
        val r = rig(initial = state(position = 100.0, seq = 5), loaded = false)
        r.player.position = 3.0 // its own resume point
        r.player.isLoading = false
        r.step(100)
        assertTrue(r.player.calls.toString(), r.player.calls.any { it.startsWith("seek 100") })
        runCurrent()
        assertTrue(r.api.puts.isEmpty())
        assertTrue(r.room.sent.none { it is TogetherMessage.StateChanged })
    }

    // The room and its data channel are in use before the microphone is: the system's question may be on screen for long.
    @Test
    fun theRoomDoesNotWaitForTheMicrophone() = runTest {
        val room = FakeRoom().apply { micGate = CompletableDeferred() }
        val r = rig(room = room)
        assertEquals(TogetherLink.Connected, r.model.view.link)
        assertTrue(room.sent.first() is TogetherMessage.Hello)
        r.fromRoom(TogetherMessage.StateChanged(state(position = 90.0, seq = 3)))
        assertTrue("followed with the question open", "seek 90.0" in r.player.calls)
        assertFalse(r.model.view.micOn)

        room.micGate!!.complete(true)
        runCurrent()
        assertTrue(r.model.view.micOn)
    }

    // The room is lost: «Нет связи», the server's place is asked for every 5 s, and the film goes on by it.
    @Test
    fun aLostRoomPollsTheServersPlace() = runTest {
        val r = rig(room = FakeRoom(connectFailures = 1_000))
        assertEquals(TogetherLink.Lost, r.model.view.link)
        assertTrue(r.model.view.offline)
        runCurrent() // the first look at the server's place, at the start
        r.api.sessionCalls = 0

        r.api.latest = sessionOf(state(position = 100.0, seq = 9), dad)
        t += 5_100
        advanceTimeBy(200)
        assertTrue(r.player.calls.toString(), r.player.calls.any { it.startsWith("seek 10") })
        assertEquals(1, r.api.sessionCalls)

        r.player.calls.clear()
        r.api.latest = sessionOf(state(position = 300.0, seq = 10, atMs = serverBase + t), dad)
        t += 5_100
        advanceTimeBy(200)
        assertEquals(2, r.api.sessionCalls)
        assertTrue(r.player.calls.toString(), r.player.calls.any { it.startsWith("seek 30") })
    }

    // The room is joined again for as long as the session lives, with a fresh pass each time, and the place is read again.
    @Test
    fun aLostRoomIsJoinedAgain() = runTest {
        val room = FakeRoom(connectFailures = 1)
        val r = rig(room = room)
        assertEquals(TogetherLink.Lost, r.model.view.link)
        r.api.joinAnswer = TogetherJoin(sessionOf(state(0.0, seq = 1), dad), TogetherRtc("u", "fresh"))
        r.api.latest = sessionOf(state(0.0, seq = 1), dad)
        advanceTimeBy(2_100)
        assertEquals(TogetherLink.Connected, r.model.view.link)
        assertEquals(2, room.connects)
        assertFalse(r.model.view.offline)
    }

    // At the same seq the server's place is the one; an older one is ignored.
    @Test
    fun theServersSnapshotWinsAtTheSameSeq() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        r.model.refresh(sessionOf(state(position = 500.0, seq = 3, by = 2), dad))
        assertTrue(r.player.calls.toString(), "seek 500.0" in r.player.calls)
        r.player.calls.clear()
        r.model.refresh(sessionOf(state(position = 5.0, seq = 2), dad))
        assertTrue(r.player.calls.isEmpty())
    }

    // At the same seq a peer's own state is not taken (the server decides); the server's own, passed on by the loser, is.
    @Test
    fun aPeersStateOfTheSameSeqWaitsForTheServersWord() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        r.fromRoom(TogetherMessage.StateChanged(state(position = 500.0, seq = 3, by = 2)))
        assertTrue(r.player.calls.toString(), r.player.calls.isEmpty())
        r.fromRoom(TogetherMessage.StateChanged(state(position = 500.0, seq = 3, by = 2), server = true))
        assertTrue(r.player.calls.toString(), "seek 500.0" in r.player.calls)
    }

    // The one whose put the server refused (409) tells the room the server's place, so those who took the refused one come back to it.
    @Test
    fun theLoserOfAPutTellsTheRoomTheServersPlace() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        val theirs = state(position = 500.0, seq = 4, by = 2)
        r.api.putAnswer = { TogetherStateResult.Stale(theirs) }
        r.model.transport(TogetherTransport.Pause)
        runCurrent()
        assertEquals(TogetherMessage.StateChanged(theirs, server = true), r.room.sent.last())
    }

    // An action the server did not hear does not use up a seq, and its place is put again once the server answers.
    @Test
    fun anActionThatDidNotReachTheServerIsPutAgain() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        r.api.putAnswer = { throw java.io.IOException("offline") }
        r.model.transport(TogetherTransport.Pause)
        runCurrent()
        r.model.transport(TogetherTransport.Play)
        runCurrent()
        assertEquals(listOf(4L, 4L), r.api.puts.map { it.seq })

        r.api.putAnswer = { TogetherStateResult.Accepted(it) }
        r.api.latest = sessionOf(state(position = 10.0, seq = 3), dad)
        t += 5_100
        r.model.tick()
        runCurrent()
        assertEquals(3, r.api.puts.size)
        assertTrue(r.api.puts.last().playing)
        assertEquals(4L, r.api.puts.last().seq)
    }

    // The next episode refused for somebody of the session: nobody goes, the room stops at the end, this device says why once; no loop.
    @Test
    fun aRefusedNextEpisodeStopsTheRoomAtItsEndOnce() = runTest {
        val r = rig(initial = state(position = 1_000.0, seq = 3))
        r.api.putAnswer = { throw ApiException(403, "Саша не может смотреть следующую серию") }
        r.room.sent.clear()
        r.model.announceItem(43)
        runCurrent()
        assertEquals("Саша не может смотреть следующую серию", r.model.view.notice?.text)
        assertTrue("the room is told only what the server took", r.room.sent.none { it is TogetherMessage.StateChanged && it.s.itemId == 43L })
        // the title is over here: the room's place stops there, for everyone
        val stop = r.api.puts.last()
        assertFalse(stop.playing)
        assertEquals(42L, stop.itemId)
        r.step(100)
        r.step(1_000)
        assertTrue(r.player.calls.toString(), r.player.calls.none { it.startsWith("item") || it.startsWith("seek") })
        assertEquals(2, r.api.puts.size)
        r.step(5_000)
        assertNull(r.model.view.notice)
    }

    // A title that has ended stays at its end (never played again, never sought) unless the room goes back.
    @Test
    fun anEndedTitleStaysAtItsEndUnlessTheRoomGoesBack() = runTest {
        val r = rig(initial = state(position = 99.0, seq = 3))
        r.player.duration = 100.0
        r.player.position = 100.0
        r.player.isEnded = true
        r.step(100)
        r.step(5_000)
        assertTrue(r.player.calls.toString(), r.player.calls.isEmpty())
        r.fromRoom(TogetherMessage.StateChanged(state(position = 10.0, seq = 4)))
        assertTrue(r.player.calls.toString(), "seek 10.0" in r.player.calls && "play" in r.player.calls)
    }

    // A new media source may put the speed back: the session's speed is given again.
    @Test
    fun theSpeedIsGivenAgainAfterANewSource() = runTest {
        val r = rig(initial = state(position = 100.0, seq = 2))
        r.player.position = 100.6
        r.fromRoom(TogetherMessage.StateChanged(state(position = 100.0, seq = 3)))
        assertEquals(0.95, r.player.currentRate, 0.0)
        r.player.currentRate = 1.0
        r.step(100)
        assertEquals(0.95, r.player.currentRate, 0.0)
    }

    // Speakers and waiters are told apart by the room's identity: two profiles with one name are not mixed up, and one who left is not waited for.
    @Test
    fun speakersAndWaitersAreMatchedByIdentityNotByName() = runTest {
        val twin = TogetherMember(id = 4, name = "Папа", status = TogetherStatus.JOINED)
        val r = rig(others = listOf(dad, twin))
        r.room.listener.onPeers(listOf(RoomPeer("x-4", "Папа")))
        r.room.listener.onMessage(TogetherMessage.Wait(by = 4, waiting = true), RoomPeer("x-4", "Папа"))
        r.step(100)
        assertEquals(listOf(4L), r.model.view.waiting?.ids)

        // its voice is known by what its message said
        r.room.listener.onLevels(0.0, mapOf("x-4" to 0.3))
        r.step(100)
        assertEquals(listOf(4L), r.model.view.speaking)

        // a voice that only has the name of two profiles is nobody's
        r.room.listener.onPeers(listOf(RoomPeer("x-4", "Папа"), RoomPeer("y", "Папа")))
        r.room.listener.onLevels(0.0, mapOf("y" to 0.3))
        r.step(100)
        assertFalse(2L in r.model.view.speaking)

        // it left the room: nobody holds the film for it
        r.room.listener.onPeers(listOf(RoomPeer("y", "Папа")))
        r.step(100)
        assertNull(r.model.view.waiting)
    }

    // Somebody who has just come into the room is told the place without asking (its hello may have been lost).
    @Test
    fun aNewcomerInTheRoomIsGreetedWithThePlace() = runTest {
        val r = rig(initial = state(position = 10.0, seq = 3))
        r.room.sent.clear()
        r.room.listener.onPeers(listOf(RoomPeer("u2", "Папа")))
        assertEquals(listOf<TogetherMessage>(TogetherMessage.StateChanged(state(position = 10.0, seq = 3))), r.room.sent.toList())
        // the same list again: nobody new
        r.room.sent.clear()
        r.room.listener.onPeers(listOf(RoomPeer("u2", "Папа")))
        assertTrue(r.room.sent.isEmpty())
    }

    // A wait of somebody the room has not listed yet is heard (no identity); the room's list then tells whose it is, and who left is let go.
    @Test
    fun aWaitFromAnUnlistedSenderIsHeardAndFoundByName() = runTest {
        val r = rig()
        r.room.listener.onMessage(TogetherMessage.Wait(by = 2, waiting = true), RoomPeer("", ""))
        r.step(100)
        assertEquals(listOf(2L), r.model.view.waiting?.ids)
        r.room.listener.onPeers(listOf(RoomPeer("x-2", "Папа")))
        r.step(100)
        assertEquals(listOf(2L), r.model.view.waiting?.ids)
        r.room.listener.onPeers(emptyList())
        r.step(100)
        assertNull(r.model.view.waiting)
    }

    // The next episode is announced: the server's word makes the shared place the next title's, and the title that is still
    // playing is not touched meanwhile (a seek to 0 there would be saved as its final progress).
    @Test
    fun anAnnouncedNextEpisodeDoesNotSeekTheTitleJustFinished() = runTest {
        val r = rig(initial = state(position = 1_000.0, seq = 3))
        r.player.duration = 1_200.0
        r.model.announceItem(43)
        runCurrent()
        r.step(100)
        r.step(4_000)
        assertEquals(listOf("item 43"), r.player.calls.filter { it.startsWith("item") })
        assertTrue(r.player.calls.toString(), r.player.calls.none { it.startsWith("seek") })
    }

    // The same when the title had played to its end: it is not sought back to 0 nor played again.
    @Test
    fun anAnnouncedNextEpisodeDoesNotRestartAnEndedTitle() = runTest {
        val r = rig(initial = state(position = 1_199.0, seq = 3))
        r.player.duration = 1_200.0
        r.player.position = 1_200.0
        r.player.isEnded = true
        r.model.announceItem(43)
        runCurrent()
        r.step(100)
        r.step(4_000)
        assertEquals(listOf("item 43"), r.player.calls)
    }

    // The next episode's first load is not a stall: nobody says «wait», nobody is held; a stall after its first frame is told again.
    @Test
    fun theNextEpisodesFirstLoadIsNotAStall() = runTest {
        val r = rig(initial = state(position = 100.0, seq = 3))
        r.model.announceItem(43)
        runCurrent()
        r.player.itemId = 43
        r.player.position = 0.0
        r.player.isLoading = true
        r.player.isBuffering = true
        r.room.sent.clear()
        r.step(100)
        r.step(5_000)
        assertTrue(r.room.sent.toString(), r.room.sent.none { it is TogetherMessage.Wait })
        assertNull(r.model.view.waiting)

        // the first frame is there (where the room is by now); a later stall of over a second is told
        r.player.isLoading = false
        r.player.isBuffering = false
        r.player.position = 5.2
        r.step(100)
        r.player.isBuffering = true
        r.step(100)
        r.step(1_200)
        assertEquals(TogetherMessage.Wait(1, true), r.room.sent.filterIsInstance<TogetherMessage.Wait>().single())
    }

    // A late joiner's own corrective seek in its first seconds may restart the stream: that buffering is not a stall that
    // holds the room; after the grace it is one.
    @Test
    fun aNewcomersOwnSeekIsNotAStallForTheFirstSeconds() = runTest {
        val r = rig(initial = state(position = 100.0, seq = 2))
        r.player.position = 10.0
        r.step(100)
        assertTrue(r.player.calls.toString(), r.player.calls.any { it.startsWith("seek") })
        r.player.isBuffering = true
        r.room.sent.clear()
        r.step(100)
        r.step(5_000)
        assertTrue(r.room.sent.toString(), r.room.sent.none { it is TogetherMessage.Wait })
        assertNull(r.model.view.waiting)

        // still buffering after the grace: now it is a stall
        r.step(5_000)
        r.step(1_200)
        assertEquals(TogetherMessage.Wait(1, true), r.room.sent.filterIsInstance<TogetherMessage.Wait>().single())
    }

    // The app goes away (another app, the lock screen): the microphone is muted and stays muted on the way back; the voices
    // are held and come back with the app.
    @Test
    fun awayMutesTheMicrophoneAndHoldsTheVoices() = runTest {
        val r = rig()
        assertTrue(r.model.view.micOn)
        assertEquals(listOf(true), r.room.voices.toList())
        r.player.awayNow = TogetherAway.Background
        r.step(100)
        runCurrent()
        assertFalse(r.model.view.micOn)
        assertFalse("the room's microphone is off", r.room.last!!.micOn)
        assertEquals(false, r.room.voices.last())

        r.player.awayNow = TogetherAway.None
        r.step(100)
        runCurrent()
        assertEquals(true, r.room.voices.last())
        assertFalse("it stays muted, and says so", r.model.view.micOn)
        assertFalse(r.model.view.micDenied)
        // a tap turns it on again
        r.model.toggleMic()
        assertTrue(r.model.view.micOn)
    }

    // The microphone comes on (the system's question was open) as the app goes to the background: the mute for it found the
    // microphone still off, so it is turned off again when it comes on, and stays off on the way back.
    @Test
    fun aMicrophoneThatComesOnInTheBackgroundIsMutedAgain() = runTest {
        val room = FakeRoom().apply { micGate = CompletableDeferred() }
        val r = rig(room = room)
        assertFalse(r.model.view.micOn)

        r.player.awayNow = TogetherAway.Background
        r.step(100)
        runCurrent()
        assertFalse(r.model.view.micOn)

        room.micGate!!.complete(true)
        runCurrent()
        assertFalse("not on in the background", r.model.view.micOn)
        assertFalse("the room's microphone is off", room.last!!.micOn)
        assertEquals("on, then off again", 2, room.micCalls)
        assertFalse(r.model.view.micDenied)

        // back in front: it stays muted, and a tap turns it on
        r.player.awayNow = TogetherAway.None
        r.step(100)
        runCurrent()
        assertFalse(r.model.view.micOn)
        assertFalse(room.last!!.micOn)
        r.model.toggleMic()
        assertTrue(r.model.view.micOn)
        assertTrue(room.last!!.micOn)
    }

    // In a picture-in-picture window the voices are heard while the film plays, and held while it does not; the microphone is the viewer's.
    @Test
    fun inAPictureInPictureWindowTheVoicesFollowTheFilm() = runTest {
        val r = rig()
        r.room.voices.clear()
        r.player.awayNow = TogetherAway.PictureInPicture
        r.step(100)
        assertTrue("the film plays: the voices go on", r.room.voices.isEmpty())
        assertTrue(r.model.view.micOn)

        r.player.isPaused = true
        r.fromRoom(TogetherMessage.StateChanged(state(position = 5.0, playing = false, seq = 3)))
        r.step(100)
        assertEquals(listOf(false), r.room.voices.toList())

        r.player.isPaused = false
        r.step(100)
        assertEquals(listOf(false, true), r.room.voices.toList())
    }

    // On the phone's own speaker the film leaks into the microphone: «Лучше в наушниках» is said once, at the join; with a headset never.
    @Test
    fun theHeadphonesHintComesOnceWithoutAHeadset() = runTest {
        val r = rig(room = FakeRoom(headset = false))
        assertTrue(r.model.view.headphonesHint)
        r.step(TogetherModel.HINT_MS + 100)
        assertFalse(r.model.view.headphonesHint)
        // the room is joined again: not said again
        r.room.listener.onLink(RoomLink.Disconnected)
        r.api.joinAnswer = TogetherJoin(sessionOf(state(0.0, seq = 1), dad), TogetherRtc("u", "t"))
        r.api.latest = sessionOf(state(0.0, seq = 1), dad)
        advanceTimeBy(2_100)
        assertEquals(2, r.room.connects)
        assertFalse(r.model.view.headphonesHint)

        val quiet = rig(room = FakeRoom(headset = true))
        assertFalse(quiet.model.view.headphonesHint)
    }

    // A voice has to last 200 ms before it ducks the film (a short leak of the film through somebody's microphone is no speech).
    @Test
    fun aShortLeakInAnotherVoiceDoesNotDuckTheFilm() = runTest {
        val r = rig()
        r.voice("u2", 0.3, 150)
        r.step(100)
        assertEquals(1.0, r.player.currentGain, 0.0)
        r.voice("u2", 0.0, 300)
        r.voice("u2", 0.3, 300)
        r.step(200)
        assertTrue("ducked: ${r.player.currentGain}", r.player.currentGain < 0.3)
    }

    // A member's room identity that the server states (`uid`) tells two profiles of one name apart.
    @Test
    fun aMembersUidFindsItsVoiceEvenAmongTwoOfOneName() = runTest {
        val papa2 = TogetherMember(id = 4, name = "Папа", status = TogetherStatus.JOINED, uid = "x-4")
        val r = rig(others = listOf(dad, papa2))
        r.room.listener.onPeers(listOf(RoomPeer("x-2", "Папа"), RoomPeer("x-4", "Папа")))
        r.voice("x-4", 0.3, 100)
        assertEquals(listOf(4L), r.model.view.speaking)
    }

    // The balance starts in the middle (+4 dB for the voices) and is what the device kept.
    @Test
    fun theBalanceStartsAtTheMiddleOrWhereTheDeviceKeptIt() = runTest {
        val r = rig()
        assertEquals(0.5, r.model.balance, 0.0)
        assertEquals(voiceGain(0.5), r.room.last!!.gains.last(), 1e-12)

        val kept = rig(balanceStore = TogetherBalanceStore.Memory(0.0))
        assertEquals(0.0, kept.model.balance, 0.0)
        assertEquals(voiceGain(0.0), kept.room.last!!.gains.last(), 1e-12)
    }

    // The slider is live: the voices' gain changes at once on the connection, the choice is kept, no reconnect.
    @Test
    fun movingTheBalanceSetsTheVoiceGainAtOnceAndKeepsIt() = runTest {
        val store = TogetherBalanceStore.Memory()
        val r = rig(balanceStore = store)
        val connects = r.room.connects
        r.model.changeBalance(1.0)
        assertEquals(1.0, r.model.balance, 0.0)
        assertEquals(voiceGain(1.0), r.room.last!!.gains.last(), 1e-12)
        assertEquals(1.0, store.load()!!, 0.0)
        r.model.changeBalance(7.0)
        assertEquals(1.0, r.model.balance, 0.0)
        r.model.changeBalance(-1.0)
        assertEquals(0.0, r.model.balance, 0.0)
        assertEquals(voiceGain(0.0), r.room.last!!.gains.last(), 1e-12)
        assertEquals(connects, r.room.connects)
    }

    // The film's dip follows the balance: -6 dB at the left end, -34 dB at the right, while another member speaks.
    @Test
    fun theBalanceSetsHowFarTheFilmGoesWhileSomebodySpeaks() = runTest {
        val low = rig(balanceStore = TogetherBalanceStore.Memory(0.0))
        low.voice("u2", 0.3, 600)
        low.step(200)
        assertEquals(duckGain(0.0), low.player.currentGain, 1e-9)

        val high = rig(balanceStore = TogetherBalanceStore.Memory(1.0))
        high.voice("u2", 0.3, 600)
        high.step(200)
        assertEquals(duckGain(1.0), high.player.currentGain, 1e-9)
    }

    // Moved while somebody speaks, the film follows to the new dip.
    @Test
    fun theFilmFollowsTheSliderWhileSomebodySpeaks() = runTest {
        val r = rig()
        r.voice("u2", 0.3, 600)
        assertEquals(duckGain(0.5), r.player.currentGain, 1e-9)
        r.model.changeBalance(1.0)
        r.voice("u2", 0.3, 300)
        assertEquals(duckGain(1.0), r.player.currentGain, 1e-9)
    }

    // The voice's diagnostics go every 5 s while in the room, and only then.
    @Test
    fun theVoiceIsReportedEveryFiveSecondsWhileInTheRoom() = runTest {
        val r = rig()
        assertTrue(r.api.diags.isEmpty())
        advanceTimeBy(4_900)
        assertTrue(r.api.diags.isEmpty())
        advanceTimeBy(200)
        assertEquals(1, r.api.diags.size)
        assertEquals("in_communication", r.api.diags.single().mode)
        advanceTimeBy(5_000)
        assertEquals(2, r.api.diags.size)

        r.model.stop()
        advanceTimeBy(20_000)
        assertEquals(2, r.api.diags.size)
    }

    // Nothing to say (the room cannot be read) is no report; a refused one does not end the reports.
    @Test
    fun anUnreadVoiceIsNotReportedAndARefusalDoesNotStopTheReports() = runTest {
        val r = rig()
        r.room.last!!.diagnosis = null
        advanceTimeBy(5_100)
        assertTrue(r.api.diags.isEmpty())
        r.room.last!!.diagnosis = VoiceDiag(vp = "hw")
        r.api.diagRefusals = 1
        advanceTimeBy(5_000)
        assertTrue(r.api.diags.isEmpty())
        advanceTimeBy(5_000)
        assertEquals(1, r.api.diags.size)
    }
}
