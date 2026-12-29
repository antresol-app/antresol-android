package app.antresol.core.channels

import app.antresol.core.api.ApiException
import app.antresol.core.model.Channel
import app.antresol.core.model.ChannelProgram
import app.antresol.core.model.PlaybackPrefs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvSessionTest {
    private class FakeApi : LiveApi {
        val channels = mutableListOf(
            Channel(id = 1, number = 1, name = "All", category = "a"),
            Channel(id = 2, number = 10, name = "Comedy", category = "b"),
            Channel(id = 3, number = 5, name = "Kids", category = "c"),
        )
        val opens = mutableListOf<Long>()
        val guides = mutableListOf<Long>()
        var channelLoads = 0

        /** Answers for the next [open] calls; empty = success. */
        val openErrors = ArrayDeque<Exception>()

        override suspend fun channels(): List<Channel> {
            channelLoads++
            // As the server sends them: by number, the favourites first when [favoritesFirst].
            return Channels.ordered(channels, favoritesFirst)
        }

        var favoritesFirst = false

        override suspend fun favoritesFirst() = favoritesFirst

        override suspend fun guide(channelId: Long): List<ChannelProgram> {
            guides += channelId
            return listOf(ChannelProgram(itemId = channelId * 100, title = "On $channelId"))
        }

        override suspend fun open(channelId: Long): String {
            opens += channelId
            openErrors.removeFirstOrNull()?.let { throw it }
            return "live/$channelId"
        }

        val lasts = mutableListOf<Long>()
        val favorites = mutableListOf<Pair<Long, Boolean>>()
        var favoriteFails = false

        override suspend fun setLast(channelId: Long) {
            lasts += channelId
        }

        override suspend fun setFavorite(channelId: Long, favorite: Boolean) {
            favorites += channelId to favorite
            if (favoriteFails) throw ApiException(500, "no")
        }

        override suspend fun prefs() = PlaybackPrefs(audioLangs = listOf("en"))
    }

    private val api = FakeApi()

    private fun TestScope.session(channelId: Long = 1, filter: ChannelFilter = ChannelFilter.All) =
        LiveTvSession(api, backgroundScope, channelId, filter)

    @Test
    fun tuningInMarksTheLastChannelOncePerSwitch() = runTest {
        val session = session()
        session.start()
        runCurrent()
        session.zap(1)
        runCurrent()
        session.retry()
        runCurrent()
        assertEquals(listOf(1L, 3L), api.lasts)
        assertEquals(listOf("en"), session.state.value.prefs?.audioLangs)
    }

    @Test
    fun aRunOfStepsOpensOnlyWhereItStops() = runTest {
        val session = session()
        session.start()
        runCurrent()
        // The first step opens at once: a single press is not slowed.
        session.zap(1)
        runCurrent()
        assertEquals(listOf(1L, 3L), api.opens)
        // The next ones come quickly: the channel changes at once, nothing is asked of the server.
        advanceTimeBy(100)
        session.zap(1)
        advanceTimeBy(100)
        session.zap(1)
        runCurrent()
        assertEquals(1L, session.state.value.channelId)
        assertTrue(session.state.value.stream is LiveStream.Starting)
        advanceTimeBy(LiveTvSession.ZAP_SETTLE_MS - 1)
        assertEquals(listOf(1L, 3L), api.opens)
        assertEquals(listOf(1L, 3L), api.guides)
        advanceTimeBy(2)
        assertEquals(listOf(1L, 3L, 1L), api.opens)
        assertEquals(listOf(1L, 3L, 1L), api.guides)
        assertEquals(listOf(1L, 3L, 1L), api.lasts)
        // After a pause a step is on its own again.
        advanceTimeBy(LiveTvSession.ZAP_STEP_GAP_MS + 1)
        session.zap(1)
        runCurrent()
        assertEquals(listOf(1L, 3L, 1L, 3L), api.opens)
    }

    @Test
    fun zapStaysInTheListItWasOpenedFrom() = runTest {
        api.channels[0] = api.channels[0].copy(favorite = true)
        api.channels[1] = api.channels[1].copy(favorite = true)
        val session = session(filter = ChannelFilter.Favorites)
        session.start()
        runCurrent()
        assertTrue(session.zap(1))
        assertEquals(2L, session.state.value.channelId)
        assertTrue(session.zap(1))
        assertEquals(1L, session.state.value.channelId)
        assertEquals(listOf(1L, 2L), session.state.value.listed.map { it.id })
    }

    @Test
    fun favouriteShowsAtOnceAndIsUndoneWhenRefused() = runTest {
        val session = session()
        session.start()
        runCurrent()
        session.setFavorite(2, true)
        assertTrue(session.state.value.channels.first { it.id == 2L }.favorite)
        runCurrent()
        assertEquals(listOf(2L to true), api.favorites)
        api.favoriteFails = true
        session.setFavorite(3, true)
        runCurrent()
        assertFalse(session.state.value.channels.first { it.id == 3L }.favorite)
    }

    @Test
    fun opensTheStreamAndLoadsTheGuide() = runTest {
        val session = session()
        session.start()
        runCurrent()
        val state = session.state.value
        assertEquals(LiveStream.Ready("live/1", 1), state.stream)
        assertEquals(listOf(1L, 3L, 2L), state.channels.map { it.id })
        assertEquals("All", state.channel?.name)
        assertEquals(listOf(100L), state.programs.map { it.itemId })
    }

    @Test
    fun retriesWhileTheChannelStarts() = runTest {
        api.openErrors += ApiException(503, "Starting", retryAfterSec = 2)
        api.openErrors += ApiException(503, "Starting", retryAfterSec = 2)
        val session = session()
        session.start()
        runCurrent()
        assertEquals(LiveStream.Starting(1), session.state.value.stream)
        advanceTimeBy(2_001)
        assertEquals(LiveStream.Starting(2), session.state.value.stream)
        advanceTimeBy(2_001)
        assertTrue(session.state.value.stream is LiveStream.Ready)
        assertEquals(3, api.opens.size)
    }

    @Test
    fun showsTheServersRefusalAndRetriesOnRequest() = runTest {
        api.openErrors += ApiException(503, "Too many channels", retryAfterSec = 30)
        val session = session()
        session.start()
        runCurrent()
        assertEquals(LiveStream.Failed("Too many channels"), session.state.value.stream)
        advanceTimeBy(60_000)
        assertEquals(1, api.opens.size)
        session.retry()
        runCurrent()
        assertTrue(session.state.value.stream is LiveStream.Ready)
    }

    @Test
    fun zapsByNumberAndWraps() = runTest {
        val session = session(channelId = 2)
        session.start()
        runCurrent()
        assertTrue(session.zap(+1))
        runCurrent()
        assertEquals(1L, session.state.value.channelId)
        assertEquals(LiveStream.Ready("live/1", 2), session.state.value.stream)
        assertEquals(listOf(100L), session.state.value.programs.map { it.itemId })
        advanceTimeBy(LiveTvSession.ZAP_STEP_GAP_MS + 1)
        assertTrue(session.zap(-1))
        runCurrent()
        assertEquals(2L, session.state.value.channelId)
        advanceTimeBy(LiveTvSession.ZAP_STEP_GAP_MS + 1)
        assertTrue(session.zap(-1))
        runCurrent()
        assertEquals(3L, session.state.value.channelId)
        assertEquals(listOf(2L, 1L, 2L, 3L), api.opens)
    }

    @Test
    fun cannotZapWithOneChannel() = runTest {
        api.channels.retainAll { it.id == 1L }
        val session = session()
        session.start()
        runCurrent()
        assertFalse(session.zap(+1))
    }

    @Test
    fun aBrokenStreamIsOpenedAgainUntilTheBudgetRunsOut() = runTest {
        val session = session()
        session.start()
        runCurrent()
        session.streamFailed()
        assertTrue(session.state.value.stream is LiveStream.Starting)
        advanceTimeBy(LiveTvSession.RETRY_AFTER_PLAYER_ERROR_MS + 1)
        assertEquals(LiveStream.Ready("live/1", 2), session.state.value.stream)
        session.streamPlaying()
        repeat(LiveStartPolicy.MAX_ATTEMPTS) {
            session.streamFailed()
            advanceTimeBy(LiveTvSession.RETRY_AFTER_PLAYER_ERROR_MS + 1)
        }
        assertEquals(LiveStream.Failed(null), session.state.value.stream)
    }

    @Test
    fun aStreamThatBreaksAfterItsFirstMomentsEveryTimeIsGivenUp() = runTest {
        val session = session()
        session.start()
        runCurrent()
        repeat(LiveStartPolicy.MAX_ATTEMPTS) {
            session.streamPlaying()
            advanceTimeBy(2_000)
            session.streamFailed()
            advanceTimeBy(LiveTvSession.RETRY_AFTER_PLAYER_ERROR_MS + 1)
        }
        assertEquals(LiveStream.Failed(null), session.state.value.stream)
    }

    @Test
    fun aStreamThatPlayedForAWhileGetsTheWholeBudgetAgain() = runTest {
        val session = session()
        session.start()
        runCurrent()
        repeat(LiveStartPolicy.MAX_ATTEMPTS * 2) {
            // Pauses for data on the way do not start the count over.
            repeat(4) {
                session.streamPlaying()
                advanceTimeBy(LiveTvSession.HEALTHY_AFTER_MS / 4 + 1)
            }
            session.streamFailed()
            advanceTimeBy(LiveTvSession.RETRY_AFTER_PLAYER_ERROR_MS + 1)
        }
        assertTrue(session.state.value.stream is LiveStream.Ready)
    }

    @Test
    fun refreshesEveryThirtySecondsUntilStopped() = runTest {
        val session = session()
        session.start()
        runCurrent()
        assertEquals(1, api.channelLoads)
        assertEquals(1, api.guides.size)
        advanceTimeBy(Channels.REFRESH_MS + 1)
        assertEquals(2, api.channelLoads)
        assertEquals(2, api.guides.size)
        session.stop()
        advanceTimeBy(Channels.REFRESH_MS * 3)
        assertEquals(2, api.channelLoads)
        session.start()
        runCurrent()
        assertEquals(3, api.channelLoads)
        assertEquals(2, api.opens.size)
    }

    @Test
    fun tunesToAChannelFromTheGuide() = runTest {
        val session = session()
        session.start()
        runCurrent()
        assertTrue(session.tune(2))
        runCurrent()
        val state = session.state.value
        assertEquals(2L, state.channelId)
        assertEquals(LiveStream.Ready("live/2", 2), state.stream)
        assertEquals("On 2", state.programs.single().title)
        assertEquals(listOf(1L, 2L), api.opens)
        // Already on: nothing reopens.
        assertFalse(session.tune(2))
        runCurrent()
        assertEquals(listOf(1L, 2L), api.opens)
    }

    @Test
    fun onAirComesFromTheGuideElseFromTheChannelList() {
        val now = ChannelProgram(title = "Now", start = "2026-11-10T22:00:00Z", end = "2026-11-10T22:30:00Z")
        val next = ChannelProgram(title = "Next", start = "2026-11-10T22:30:00Z", end = "2026-11-10T23:00:00Z")
        val later = ChannelProgram(title = "Later", start = "2026-11-10T23:00:00Z", end = "2026-11-10T23:30:00Z")
        val at = java.time.Instant.parse("2026-11-10T22:40:00Z").toEpochMilli()
        val listOnly = LiveTvState(listOf(Channel(id = 1, now = now, next = next)), 1, emptyList(), LiveStream.Starting(0))
        // The list is a refresh behind: "now" ended, so its "next" is on and nothing is known after it.
        assertEquals("Next" to null, listOnly.onAir(at).let { it.first?.title to it.second?.title })
        val withGuide = listOnly.copy(programs = listOf(now, next, later))
        assertEquals("Next" to "Later", withGuide.onAir(at).let { it.first?.title to it.second?.title })
    }

    @Test
    fun theMiniGuideShowsTheGuideOfTheChannelOnScreen() {
        val stale = ChannelProgram(title = "Stale", start = "2026-11-10T22:00:00Z", end = "2026-11-10T22:30:00Z")
        val fresh = ChannelProgram(title = "Fresh", start = "2026-11-10T22:30:00Z", end = "2026-11-10T23:00:00Z")
        val channels = listOf(
            Channel(id = 1, number = 1, category = "a", now = stale),
            Channel(id = 2, number = 2, category = "a", now = stale),
        )
        val at = java.time.Instant.parse("2026-11-10T22:40:00Z").toEpochMilli()
        val guide = liveMiniGuide(LiveTvState(channels, 2, listOf(fresh), LiveStream.Starting(0)), at)
        assertEquals(listOf("Stale", "Fresh"), guide.channels.map { it.now?.title })
        assertEquals(1, guide.currentIndex)
    }

    @Test
    fun withFavouritesFirstAStarInThePlayerMovesTheChannelInTheMiniGuide() = runTest {
        api.favoritesFirst = true
        api.channels[1] = api.channels[1].copy(favorite = true)
        val session = session()
        session.start()
        runCurrent()
        // The server's order is kept: the favourite (10) first, then 1 and 5.
        assertEquals(listOf(2L, 1L, 3L), session.state.value.listed.map { it.id })
        session.setFavorite(3, true)
        assertEquals(listOf(3L, 2L, 1L), session.state.value.listed.map { it.id })
        runCurrent()
        assertEquals(listOf(3L to true), api.favorites)
    }
}
