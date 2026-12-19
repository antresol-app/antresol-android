package app.antresol.mobile.together

import app.antresol.core.api.ApiException
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherConfig
import app.antresol.core.together.TogetherJoin
import app.antresol.core.together.TogetherPerson
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherState
import app.antresol.core.together.TogetherStateResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The follower asks the server once whether it has the voice service; on a server that has none it follows nothing. */
@OptIn(ExperimentalCoroutinesApi::class)
class TogetherFollowerTest {
    private class ConfigApi(private val answers: MutableList<() -> TogetherConfig>) : TogetherApi {
        var asked = 0
        override suspend fun config(): TogetherConfig {
            asked++
            return answers.removeAt(0)()
        }
        override suspend fun people(itemId: Long): List<TogetherPerson> = error("not asked")
        override suspend fun create(itemId: Long, invite: List<Long>): TogetherSessionView = error("not asked")
        override suspend fun mine(): List<TogetherSessionView> = error("not asked")
        override suspend fun session(id: Long): TogetherSessionView = error("not asked")
        override suspend fun join(id: Long): TogetherJoin = error("not asked")
        override suspend fun leave(id: Long) = error("not asked")
        override suspend fun decline(id: Long) = error("not asked")
        override suspend fun invite(id: Long, users: List<Long>) = error("not asked")
        override suspend fun putState(id: Long, state: TogetherState): TogetherStateResult = error("not asked")
        override suspend fun diag(id: Long, report: app.antresol.core.together.VoiceDiag) = Unit
        override suspend fun clock(): Long = error("not asked")
    }

    // «available: false» (an admin's answer with the setup block included) is final: asked once, nothing follows.
    @Test
    fun aServerWithoutTheVoiceServiceIsAskedOnceAndFollowedNever() = runTest {
        val api = ConfigApi(mutableListOf({ TogetherConfig(available = false, admin = app.antresol.core.together.TogetherAdmin("block", "off")) }))
        assertFalse(awaitAvailable(api, retryMs = 30_000))
        assertEquals(1, api.asked)
        assertEquals(0, currentTime)
    }

    @Test
    fun aServerWithTheVoiceServiceIsFollowed() = runTest {
        val api = ConfigApi(mutableListOf({ TogetherConfig(available = true) }))
        assertTrue(awaitAvailable(api, retryMs = 30_000))
        assertEquals(1, api.asked)
    }

    // A call that could not be made (offline, a failing server) is asked again; only a real answer ends it.
    @Test
    fun aCallThatFailedIsAskedAgainAfterTheWait() = runTest {
        val api = ConfigApi(
            mutableListOf(
                { throw java.io.IOException("offline") },
                { throw ApiException(500, "boom") },
                { TogetherConfig(available = true) },
            ),
        )
        assertTrue(awaitAvailable(api, retryMs = 30_000))
        assertEquals(3, api.asked)
        assertEquals(60_000, currentTime)
    }
}
