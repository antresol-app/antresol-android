package app.antresol.ui.sendto

import app.antresol.core.api.ApiException
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.Offer
import app.antresol.core.model.OfferItem
import app.antresol.core.model.OfferOnline
import app.antresol.core.model.OfferSender
import app.antresol.core.model.RunRequest
import app.antresol.core.model.SendBody
import app.antresol.core.model.SendResult
import app.antresol.core.model.SendTarget
import app.antresol.core.model.WayPlay
import app.antresol.core.sendto.SendToApi
import app.antresol.core.ways.PlaybackDisplay
import app.antresol.core.ways.WayPlayback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [SendToTvModel]: when «Continue on TV» shows, one TV or the picker, and what a send does; and what the player sends. */
class SendToTvModelTest {
    private class FakeSendTo(
        var list: () -> List<SendTarget> = { listOf(tv("k1", "Living Room")) },
        var answer: (SendBody) -> SendResult = { SendResult(id = 1, deviceName = "Living Room") },
    ) : SendToApi {
        val sent = ArrayList<SendBody>()
        override suspend fun pending(): Offer? = null
        override suspend fun accept(id: Long): AcceptedOffer = error("not here")
        override suspend fun decline(id: Long) = Unit
        override suspend fun targets(): List<SendTarget> = list()
        override suspend fun send(body: SendBody): SendResult {
            sent += body
            return answer(body)
        }
    }

    private var pauses = 0

    private fun model(
        api: FakeSendTo,
        payload: SendBody? = SendBody(deviceKey = "", item = OfferItem(7), positionMs = 754_000),
        offline: Boolean = false,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
    ) = SendToTvModel(
        api = api,
        payload = { key -> payload?.copy(deviceKey = key) },
        isOffline = { offline },
        pause = { pauses++ },
        scope = scope,
    )

    // I1: a pick closes the picker at once and the send runs on in the player's scope, past a slow answer.
    @Test
    fun aPickRunsInThePlayersScopeAndOutlivesThePicker() = runTest {
        val answer = CompletableDeferred<Unit>()
        val api = FakeSendTo(list = { listOf(tv("k1", "Living Room"), tv("k2", "Bedroom")) })
        val slow = object : SendToApi by api {
            override suspend fun send(body: SendBody): SendResult {
                api.sent += body
                answer.await()
                return SendResult(id = 1, deviceName = "Bedroom")
            }
        }
        val m = SendToTvModel(
            api = slow,
            payload = { key -> SendBody(deviceKey = key, item = OfferItem(7), positionMs = 1) },
            isOffline = { false },
            pause = { pauses++ },
            scope = backgroundScope,
        )
        m.load()
        m.tap()
        assertTrue(m.picking)
        m.pick(tv("k2", "Bedroom"))
        assertFalse("the picker closes before the answer", m.picking)
        testScheduler.runCurrent()
        assertTrue(m.sending)
        assertEquals(0, pauses)
        answer.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(1, pauses)
        assertEquals(SendToTvNotice.Sent("Bedroom"), m.notice)
    }

    // Review Focus 1: no TV this profile may send to (a kid, or an older server's 404): no button, no error.
    @Test
    fun hiddenWithoutTargets() = runTest {
        val none = model(FakeSendTo(list = { emptyList() }))
        none.load()
        assertFalse(none.visible)
        assertNull(none.notice)
        val failed = model(FakeSendTo(list = { throw ApiException(500, "boom") }))
        failed.load()
        assertFalse(failed.visible)
        assertNull("a list that failed shows nothing either", failed.notice)
    }

    // Review Focus 2: an addon's stream whose play-ref has not come: the button waits for it.
    @Test
    fun hiddenWhileNoRef() = runTest {
        val api = FakeSendTo()
        val m = model(api, payload = null)
        m.load()
        assertFalse(m.visible)
        m.tap()
        assertTrue(api.sent.isEmpty())
    }

    // Review Focus 3: the server refuses the TV (403): the player keeps playing, the toast says the server's words.
    @Test
    fun forbiddenKeepsPlaying() = runTest {
        val refusal = "На «Проектор» нельзя: фильм 18+"
        val api = FakeSendTo(answer = { throw ApiException(403, refusal) })
        val m = model(api)
        m.load()
        m.tap()
        assertEquals(1, api.sent.size)
        assertEquals(0, pauses)
        val notice = m.notice as SendToTvNotice.Refused
        assertEquals(refusal, notice.error.message)
    }

    // Review Focus 4: offline: no button.
    @Test
    fun hiddenOffline() = runTest {
        val m = model(FakeSendTo(), offline = true)
        m.load()
        assertFalse(m.visible)
    }

    @Test
    fun oneTargetSendsAtOnceAndPauses() = runTest {
        val api = FakeSendTo()
        val m = model(api)
        m.load()
        assertTrue(m.visible)
        m.tap()
        assertFalse(m.picking)
        assertEquals(listOf("k1"), api.sent.map { it.deviceKey })
        assertEquals(7L, api.sent.single().item?.id)
        assertEquals(754_000L, api.sent.single().positionMs)
        assertEquals(1, pauses)
        assertEquals("Living Room", (m.notice as SendToTvNotice.Sent).device)
    }

    @Test
    fun manyTargetsShowPicker() = runTest {
        val api = FakeSendTo(list = { listOf(tv("k2", "Bedroom"), tv("k1", "Living Room")) })
        val m = model(api)
        m.load()
        m.tap()
        assertTrue(m.picking)
        assertTrue(api.sent.isEmpty())
        // the server's order: the one sent to last first
        assertEquals(listOf("k2", "k1"), m.targets.map { it.deviceKey })
        m.send(m.targets[1])
        assertFalse(m.picking)
        assertEquals(listOf("k1"), api.sent.map { it.deviceKey })
        assertEquals(1, pauses)
    }

    // region what the player sends

    @Test
    fun libraryItemSendsItsPlace() {
        val body = SendPayload.body("k1", itemId = 7, way = null, positionMs = 754_400)
        assertEquals(OfferItem(7), body?.item)
        assertNull(body?.online)
        assertEquals(754_400L, body?.positionMs)
        assertNull(SendPayload.body("k1", itemId = 0, way = null, positionMs = 1))
    }

    @Test
    fun inputStreamSendsNothing() {
        // the core's input player has no addon ref: nothing to hand over
        val input = WayPlayback.Input("in1", PlaybackDisplay("File"))
        assertNull(SendPayload.body("k1", itemId = 0, way = input, positionMs = 1))
    }

    @Test
    fun wayStreamSendsItsRef() {
        val request = RunRequest(way = "watch", kind = "series", tmdbId = 1399, season = 2, episode = 3)
        val display = PlaybackDisplay("Show", kind = "series", poster = "/api/images/p.jpg", season = 2, episode = 3)
        val without = WayPlayback.Direct("x-addon", request, WayPlay(url = "/s.mp4"), display)
        assertNull("no play-ref yet: no button", SendPayload.body("k1", itemId = 0, way = without, positionMs = 1))
        val with = without.copy(play = WayPlay(url = "/s.mp4", ref = "r-42"))
        val body = SendPayload.body("k1", itemId = 0, way = with, positionMs = 12_000)
        assertEquals(
            OfferOnline(addon = "x-addon", way = "watch", kind = "series", tmdbId = 1399, season = 2, episode = 3, ref = "r-42", title = "Show", poster = "/api/images/p.jpg"),
            body?.online,
        )
        assertNull(body?.item)
        assertEquals(12_000L, body?.positionMs)
        // a movie's season and episode go as 0
        val movie = WayPlayback.Direct("x-addon", RunRequest(way = "watch", kind = "movie", tmdbId = 603), WayPlay(url = "/m.mp4", ref = "r-1"), PlaybackDisplay("Film"))
        val online = SendPayload.body("k1", itemId = 0, way = movie, positionMs = 0)?.online
        assertEquals(0, online?.season)
        assertEquals(0, online?.episode)
        assertNull("no poster to give", online?.poster)
    }

    // endregion

    companion object {
        fun tv(key: String, name: String) = SendTarget(deviceKey = key, name = name, profile = OfferSender(id = 1, name = "Admin"))
    }
}
