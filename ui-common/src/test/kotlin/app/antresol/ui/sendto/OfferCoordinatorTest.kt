package app.antresol.ui.sendto

import app.antresol.core.api.ApiException
import app.antresol.core.events.ServerEvent
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.Offer
import app.antresol.core.model.OfferItem
import app.antresol.core.model.OfferOnline
import app.antresol.core.model.SendBody
import app.antresol.core.model.SendResult
import app.antresol.core.model.SendTarget
import app.antresol.core.model.OfferSender
import app.antresol.core.model.RunRequest
import app.antresol.core.sendto.SendToApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
import java.io.IOException
import java.time.Instant

/** [OfferCoordinator] against a fake server and a fake player, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class OfferCoordinatorTest {
    private class FakeSendTo : SendToApi {
        var offer: Offer? = null
        var acceptAnswer: () -> AcceptedOffer = { error("no accept") }
        var acceptGate: CompletableDeferred<Unit>? = null
        var pendingCalls = 0
        var inFlight = 0
        var maxInFlight = 0
        var gate: CompletableDeferred<Unit>? = null
        val accepted = ArrayList<Long>()
        val declined = ArrayList<Long>()

        override suspend fun pending(): Offer? {
            pendingCalls++
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            try {
                gate?.await()
                return offer
            } finally {
                inFlight--
            }
        }

        override suspend fun accept(id: Long): AcceptedOffer {
            accepted += id
            acceptGate?.await()
            return acceptAnswer()
        }

        override suspend fun decline(id: Long) {
            declined += id
        }

        // The TV only receives; sending is the phone's.
        override suspend fun targets(): List<SendTarget> = emptyList()

        override suspend fun send(body: SendBody): SendResult = error("a TV does not send")
    }

    private class FakePlayer : OfferPlayer {
        val items = ArrayList<Pair<Long, Long>>()
        val online = ArrayList<Pair<String, RunRequest>>()

        override suspend fun playItem(id: Long, startAtMs: Long, offer: Offer) {
            items += id to startAtMs
        }

        override suspend fun runOnline(addon: String, request: RunRequest, offer: Offer) {
            online += addon to request
        }
    }

    private val base = 1_800_000_000_000L
    private val api = FakeSendTo()
    private val player = FakePlayer()

    private fun TestScope.clock() = object : OfferClock {
        override fun nowMs() = base + testScheduler.currentTime
        override suspend fun sleep(ms: Long) = kotlinx.coroutines.delay(ms)
    }

    private fun TestScope.coordinator() = OfferCoordinator(backgroundScope, clock()).apply { setApi(api, "anna-token") }

    private fun offer(id: Long = 5, positionMs: Long = 43_000, ttlMs: Long = 120_000, online: OfferOnline? = null) = Offer(
        id = id,
        from = OfferSender(2, "Boris", "grad-2"),
        title = "Arrival",
        item = if (online == null) OfferItem(19) else null,
        online = online,
        positionMs = positionMs,
        expiresAt = Instant.ofEpochMilli(base + ttlMs).toString(),
    )

    @Test
    fun launchThenEventShowsOnce() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.gate = CompletableDeferred()
        val shown = ArrayList<Long?>()
        backgroundScope.launch { offers.current.collect { shown += it?.id } }
        // The launch's check and the event of the same send come together: one request at a time.
        launch { offers.check(OfferCheckReason.LAUNCH) }
        runCurrent()
        offers.onEvent(ServerEvent(ServerEvent.SENDTO_OFFERED, """{"deviceKey":"tv","id":5}"""))
        runCurrent()
        api.gate!!.complete(Unit)
        runCurrent()
        assertEquals(1, api.maxInFlight)
        assertEquals(5L, offers.current.value?.id)
        // Answered: asked again, the same id is not shown a second time.
        offers.notNow()
        offers.check(OfferCheckReason.EVENT)
        assertNull(offers.current.value)
        assertEquals(listOf(null, 5L, null), shown)
    }

    @Test
    fun clearedHides() = runTest {
        val offers = coordinator()
        api.offer = offer()
        offers.check(OfferCheckReason.LAUNCH)
        assertNotNull(offers.current.value)
        offers.onEvent(ServerEvent(ServerEvent.SENDTO_CLEARED, """{"deviceKey":"tv","id":4}"""))
        assertNotNull("another offer's clear hid this one", offers.current.value)
        offers.onEvent(ServerEvent(ServerEvent.SENDTO_CLEARED, """{"deviceKey":"tv","id":5}"""))
        assertNull(offers.current.value)
        offers.check(OfferCheckReason.RESUME)
        assertNull("a cleared offer came back", offers.current.value)
    }

    @Test
    fun watchItemStartsAtPosition() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptAnswer = { AcceptedOffer(item = OfferItem(19), positionMs = 43_000) }
        offers.check(OfferCheckReason.LAUNCH)
        assertNotNull(offers.watch(player))
        assertEquals(listOf(5L), api.accepted)
        assertEquals(listOf(19L to 43_000L), player.items)
        assertEquals(43.0, player.items.single().second / 1000.0, 0.0)
        assertNull(offers.current.value)
    }

    @Test
    fun watchOnlineRunsWithRefAndStartSec() = runTest {
        val offers = coordinator()
        val online = OfferOnline(addon = "addon-7", way = "watch", kind = "tv", tmdbId = 1399, season = 2, episode = 3, ref = "play:abc")
        api.offer = offer(online = online)
        api.acceptAnswer = { AcceptedOffer(online = online, positionMs = 61_500) }
        offers.check(OfferCheckReason.LAUNCH)
        offers.watch(player)
        val (addon, request) = player.online.single()
        assertEquals("addon-7", addon)
        assertEquals(RunRequest(way = "watch", kind = "tv", tmdbId = 1399, season = 2, episode = 3, ref = "play:abc", startSec = 61.5), request)
        assertNull("no chooser: the ref plays as it is", request.quick)
        assertTrue(player.items.isEmpty())
    }

    @Test
    fun forbiddenClosesWithServerText() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptAnswer = { throw ApiException(403, "Этот фильм недоступен профилю") }
        val failures = ArrayList<Throwable>()
        offers.onFailure = { failures += it }
        offers.check(OfferCheckReason.LAUNCH)
        assertNull(offers.watch(player))
        assertNull(offers.current.value)
        assertEquals("Этот фильм недоступен профилю", failures.single().message)
        assertTrue(player.items.isEmpty() && player.online.isEmpty())
        assertFalse(offers.answering.value)
    }

    @Test
    fun addonRefusalClosesWithItsText() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptAnswer = { throw ApiException(409, "Addon refused") }
        val failures = ArrayList<Throwable>()
        offers.onFailure = { failures += it }
        offers.check(OfferCheckReason.LAUNCH)
        offers.watch(player)
        assertNull(offers.current.value)
        assertEquals("Addon refused", failures.single().message)
    }

    @Test
    fun unreachableKeepsTheBanner() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptAnswer = { throw IOException("no route") }
        var failed = 0
        offers.onFailure = { failed++ }
        offers.check(OfferCheckReason.LAUNCH)
        offers.watch(player)
        assertEquals(5L, offers.current.value?.id)
        assertEquals(1, failed)
    }

    @Test
    fun noBannerWhilePickingProfile() = runTest {
        val offers = coordinator()
        api.offer = offer()
        offers.check(OfferCheckReason.LAUNCH)
        assertNotNull(offers.current.value)
        offers.picking = true
        assertNull(offers.current.value)
        offers.check(OfferCheckReason.EVENT)
        assertNull(offers.current.value)
        assertEquals("no request while «Кто смотрит?» is open", 1, api.pendingCalls)
        // The pick asks again, and the offer hidden unanswered shows for the profile picked.
        offers.picking = false
        offers.setApi(api, "boris-token")
        offers.check(OfferCheckReason.PROFILE_CHOSEN)
        assertEquals(5L, offers.current.value?.id)
    }

    @Test
    fun answerForTheLastProfileIsDropped() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.gate = CompletableDeferred()
        launch { offers.check(OfferCheckReason.LAUNCH) }
        runCurrent()
        offers.setApi(api, "boris-token")
        api.gate!!.complete(Unit)
        runCurrent()
        assertNull(offers.current.value)
    }

    @Test
    fun checkOnAutostart() = runTest {
        val offers = coordinator()
        api.offer = offer()
        offers.check(OfferCheckReason.AUTOSTART)
        assertEquals(1, api.pendingCalls)
        assertEquals(5L, offers.current.value?.id)
        assertTrue("nothing plays by itself", player.items.isEmpty() && api.accepted.isEmpty())
    }

    @Test
    fun hidesAtExpiresAt() = runTest {
        val offers = coordinator()
        api.offer = offer(ttlMs = 60_000)
        offers.check(OfferCheckReason.LAUNCH)
        advanceTimeBy(59_000)
        assertNotNull(offers.current.value)
        advanceTimeBy(2_000)
        assertNull(offers.current.value)
        // The server keeps answering it until it drops it: an expired one never shows.
        offers.check(OfferCheckReason.EVENT)
        assertNull(offers.current.value)
    }

    @Test
    fun serverFaultKeepsTheBannerToTryAgain() = runTest {
        val offers = coordinator()
        api.offer = offer()
        var answer: () -> AcceptedOffer = { throw ApiException(502, "Расширение не ответило") }
        api.acceptAnswer = { answer() }
        val failures = ArrayList<Throwable>()
        offers.onFailure = { failures += it }
        offers.check(OfferCheckReason.LAUNCH)
        assertNull(offers.watch(player))
        assertEquals("a 502 closed the offer for good", 5L, offers.current.value?.id)
        assertEquals("Расширение не ответило", failures.single().message)
        answer = { throw ApiException(503, "Сервис названий недоступен") }
        offers.watch(player)
        assertEquals(5L, offers.current.value?.id)
        // Pressed again once the server is back: it plays.
        answer = { AcceptedOffer(item = OfferItem(19), positionMs = 43_000) }
        offers.watch(player)
        assertEquals(listOf(19L to 43_000L), player.items)
        assertNull(offers.current.value)
    }

    @Test
    fun aSecondPressWhileWatchingNeverDeclines() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptGate = CompletableDeferred()
        api.acceptAnswer = { AcceptedOffer(item = OfferItem(19), positionMs = 43_000) }
        offers.check(OfferCheckReason.LAUNCH)
        launch { offers.watch(player) }
        runCurrent()
        assertTrue(offers.answering.value)
        offers.notNow()
        assertTrue("«Не сейчас» declined while «Смотреть» waited", api.declined.isEmpty())
        api.acceptGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf(19L to 43_000L), player.items)
    }

    @Test
    fun backWhileWatchingGivesTheWaitUp() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptGate = CompletableDeferred()
        api.acceptAnswer = { AcceptedOffer(item = OfferItem(19), positionMs = 43_000) }
        offers.check(OfferCheckReason.LAUNCH)
        val watching = launch { offers.watch(player) }
        runCurrent()
        assertTrue(offers.answering.value)
        offers.abandonWatch()
        runCurrent()
        assertTrue("the caller was cancelled with the wait", watching.isCompleted && !watching.isCancelled)
        assertFalse(offers.answering.value)
        assertNull("the banner is still there", offers.current.value)
        assertEquals("closed as «Не сейчас»", listOf(5L), api.declined)
        // The server's answer, had it come, plays nothing.
        api.acceptGate!!.complete(Unit)
        runCurrent()
        assertTrue(player.items.isEmpty() && player.online.isEmpty())
        // The same offer is not shown again.
        offers.check(OfferCheckReason.EVENT)
        assertNull(offers.current.value)
    }

    @Test
    fun backWithTheAnswerOnItsWayPlaysNothing() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptGate = CompletableDeferred()
        api.acceptAnswer = { AcceptedOffer(item = OfferItem(19), positionMs = 43_000) }
        offers.check(OfferCheckReason.LAUNCH)
        launch { offers.watch(player) }
        runCurrent()
        // The answer is on its way (not yet taken up by «Смотреть») when Back comes.
        api.acceptGate!!.complete(Unit)
        offers.abandonWatch()
        runCurrent()
        assertTrue("it played after Back", player.items.isEmpty() && player.online.isEmpty())
        assertFalse(offers.answering.value)
        assertNull(offers.current.value)
    }

    @Test
    fun backWithNoWaitIsNotNow() = runTest {
        val offers = coordinator()
        api.offer = offer()
        offers.check(OfferCheckReason.LAUNCH)
        offers.abandonWatch()
        assertNull(offers.current.value)
        assertEquals(listOf(5L), api.declined)
        // A later «Смотреть» on another offer is not mistaken for an abandoned one.
        api.offer = offer(id = 6)
        api.acceptAnswer = { AcceptedOffer(item = OfferItem(19), positionMs = 43_000) }
        offers.check(OfferCheckReason.EVENT)
        assertNotNull(offers.watch(player))
        assertEquals(listOf(19L to 43_000L), player.items)
    }

    @Test
    fun aCancelledCallerStillCancels() = runTest {
        val offers = coordinator()
        api.offer = offer()
        api.acceptGate = CompletableDeferred()
        offers.check(OfferCheckReason.LAUNCH)
        val watching = launch { offers.watch(player) }
        runCurrent()
        watching.cancel()
        runCurrent()
        assertTrue(watching.isCancelled)
        assertFalse(offers.answering.value)
        assertEquals("the banner stays for another try", 5L, offers.current.value?.id)
        assertTrue(api.declined.isEmpty())
    }
}
