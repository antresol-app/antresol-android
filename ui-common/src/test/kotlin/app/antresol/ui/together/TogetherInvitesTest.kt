package app.antresol.ui.together

import app.antresol.core.events.ServerEvent
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherConfig
import app.antresol.core.together.TogetherItem
import app.antresol.core.together.TogetherJoin
import app.antresol.core.together.TogetherMember
import app.antresol.core.together.TogetherPerson
import app.antresol.core.together.TogetherProfile
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherState
import app.antresol.core.together.TogetherStateResult
import app.antresol.core.together.TogetherStatus
import app.antresol.core.together.VoiceDiag
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [TogetherInvites] (the banner's source) and [TogetherInviteModel] (the sheet that asks others). */
class TogetherInvitesTest {
    private val mama = TogetherProfile(id = 2, name = "Мама")

    private fun session(id: Long, status: String, item: Long = 42) = TogetherSessionView(
        id = id,
        item = TogetherItem(item, "Шрек"),
        host = mama,
        from = mama,
        members = listOf(
            TogetherMember(2, "Мама", status = TogetherStatus.JOINED),
            TogetherMember(3, "Дядя", status = status),
        ),
        state = TogetherState(itemId = item),
    )

    private class FakeApi(var sessions: List<TogetherSessionView> = emptyList()) : TogetherApi {
        var asked = 0
        var declined = ArrayList<Long>()
        var people: List<TogetherPerson> = emptyList()
        var created: List<Long>? = null
        var byId: Map<Long, TogetherSessionView> = emptyMap()
        var joins = 0
        override suspend fun config() = TogetherConfig(available = true)
        override suspend fun people(itemId: Long) = people
        override suspend fun create(itemId: Long, invite: List<Long>): TogetherSessionView {
            created = invite
            return TogetherSessionView(id = 77)
        }
        override suspend fun mine(): List<TogetherSessionView> {
            asked++
            return sessions
        }
        override suspend fun session(id: Long): TogetherSessionView = byId[id] ?: error("not here")
        override suspend fun join(id: Long): TogetherJoin {
            joins++
            error("not here")
        }
        override suspend fun leave(id: Long) = Unit
        override suspend fun decline(id: Long) {
            declined += id
        }
        override suspend fun invite(id: Long, users: List<Long>) = Unit
        override suspend fun putState(id: Long, state: TogetherState): TogetherStateResult = error("not here")
        override suspend fun diag(id: Long, report: VoiceDiag) = Unit
        override suspend fun clock(): Long = 0
    }

    // The banner shows a session this profile is asked to (and none that it is already in or has left).
    @Test
    fun theBannerShowsTheSessionThisProfileIsAskedTo() = runTest {
        val api = FakeApi(listOf(session(9, TogetherStatus.INVITED), session(10, TogetherStatus.JOINED)))
        val invites = TogetherInvites(backgroundScope)
        invites.setApi(api, "token", meId = 3)
        invites.check()
        val shown = invites.current.value
        assertNotNull(shown)
        assertEquals(9L, shown!!.sessionId)
        assertEquals(42L, shown.itemId)
        assertEquals("Шрек", shown.title)
        assertEquals("Мама", shown.from.name)
    }

    // A link (`antresol://together/<id>`, which any app can send) shows the invitation's banner and joins nothing.
    @Test
    fun aLinkOnlyShowsTheBanner() = runTest {
        val api = FakeApi()
        api.byId = mapOf(9L to session(9, TogetherStatus.INVITED))
        val invites = TogetherInvites(backgroundScope)
        invites.setApi(api, "token", meId = 3)
        invites.offerLink(9)
        val shown = invites.current.value
        assertEquals(9L, shown?.sessionId)
        assertEquals("Шрек", shown?.title)
        assertEquals("Мама", shown?.from?.name)
        assertEquals("nothing is joined", 0, api.joins)
    }

    // A link that came before the profile's calls (a cold start) waits for them; one to a session that cannot be read shows nothing.
    @Test
    fun aLinkWaitsForTheProfileAndAnUnreadableOneShowsNothing() = runTest {
        val api = FakeApi()
        api.byId = mapOf(9L to session(9, TogetherStatus.INVITED))
        val invites = TogetherInvites(backgroundScope)
        val waiting = backgroundScope.launch { invites.offerLink(9) }
        runCurrent()
        assertNull(invites.current.value)
        invites.setApi(api, "token", meId = 3)
        runCurrent()
        assertEquals(9L, invites.current.value?.sessionId)
        waiting.cancel()

        invites.later()
        invites.offerLink(77)
        assertNull(invites.current.value)
        // «Позже» does not shut a link out: it is asked for in so many words
        invites.offerLink(9)
        assertEquals(9L, invites.current.value?.sessionId)
    }

    // «Позже» only hides the banner: nothing is declined on the server, and the same invitation does not come back with the next check.
    @Test
    fun laterOnlyHidesAndDoesNotComeBack() = runTest {
        val api = FakeApi(listOf(session(9, TogetherStatus.INVITED)))
        val invites = TogetherInvites(backgroundScope)
        invites.setApi(api, "token", meId = 3)
        invites.check()
        invites.later()
        assertNull(invites.current.value)
        assertTrue("not declined", api.declined.isEmpty())
        invites.check()
        assertNull(invites.current.value)
    }

    // «Смотреть» hands the invitation to the player and hides the banner.
    @Test
    fun acceptHidesTheBannerAndGivesTheInvitation() = runTest {
        val api = FakeApi(listOf(session(9, TogetherStatus.INVITED)))
        val invites = TogetherInvites(backgroundScope)
        invites.setApi(api, "token", meId = 3)
        invites.check()
        val taken = invites.accept()
        assertEquals(9L, taken?.sessionId)
        assertNull(invites.current.value)
        assertNull("nothing twice", invites.accept())
    }

    // `together.invited` shows the banner at once; `together.ended` of that session takes it away; both reach the player's listener.
    @Test
    fun eventsShowAndHideTheBanner() = runTest {
        val invites = TogetherInvites(backgroundScope)
        invites.setApi(FakeApi(), "token", meId = 3)
        val heard = ArrayList<String>()
        invites.sessionEvents = { heard += it.type }
        invites.onEvent(
            ServerEvent(
                ServerEvent.TOGETHER_INVITED,
                """{"sessionId":9,"from":{"id":2,"name":"Мама"},"item":{"id":42,"title":"Шрек"},"userIds":[3]}""",
            ),
        )
        assertEquals(9L, invites.current.value?.sessionId)
        invites.onEvent(ServerEvent(ServerEvent.TOGETHER_CHANGED, """{"sessionId":9,"userIds":[2,3]}"""))
        invites.onEvent(ServerEvent(ServerEvent.TOGETHER_ENDED, """{"sessionId":9,"userIds":[2,3]}"""))
        assertNull(invites.current.value)
        assertEquals(listOf(ServerEvent.TOGETHER_CHANGED, ServerEvent.TOGETHER_ENDED), heard)
    }

    // Another profile on the same device forgets the last one's invitations.
    @Test
    fun aNewProfileForgetsTheOldInvitations() = runTest {
        val invites = TogetherInvites(backgroundScope)
        invites.setApi(FakeApi(listOf(session(9, TogetherStatus.INVITED))), "token-a", meId = 3)
        invites.check()
        assertNotNull(invites.current.value)
        invites.setApi(FakeApi(), "token-b", meId = 4)
        assertNull(invites.current.value)
    }

    // The sheet: a tap ticks and unticks, a grey face says why, a fourth is not taken, «Позвать» asks the ticked.
    @Test
    fun theSheetTicksGreyFacesSayWhyAndCallAsksTheTicked() = runTest {
        val api = FakeApi()
        api.people = listOf(
            TogetherPerson(id = 3, name = "Дядя"),
            TogetherPerson(id = 4, name = "Саша", ok = false, reason = "детский профиль"),
            TogetherPerson(id = 5, name = "Тётя"),
            TogetherPerson(id = 6, name = "Дед"),
            TogetherPerson(id = 7, name = "Баба"),
        )
        val model = TogetherInviteModel(api, itemId = 42, positionSec = 4_360.0) { users ->
            api.create(42, users)
        }
        model.load()
        assertEquals(5, model.people.size)

        model.toggle(model.people[0])
        assertEquals(setOf(3L), model.selected)
        model.toggle(model.people[0])
        assertTrue(model.selected.isEmpty())

        model.toggle(model.people[1])
        assertTrue(model.selected.isEmpty())
        assertEquals(TogetherInviteModel.Reason.Cannot("Саша", "детский профиль"), model.reason)

        model.toggle(model.people[0])
        model.toggle(model.people[2])
        model.toggle(model.people[3])
        assertEquals(3, model.count)
        model.toggle(model.people[4])
        assertEquals(TogetherInviteModel.Reason.Full, model.reason)
        assertEquals(3, model.count)

        val made = model.call()
        assertEquals(77L, made?.id)
        assertEquals(listOf(3L, 5L, 6L), api.created)
    }

    // A refused call keeps the sheet and its ticks, and keeps what the server said.
    @Test
    fun aRefusedCallKeepsTheSheet() = runTest {
        val api = FakeApi()
        api.people = listOf(TogetherPerson(id = 3, name = "Дядя"))
        val model = TogetherInviteModel(api, 42, 0.0) { error("closed") }
        model.load()
        model.toggle(model.people[0])
        assertNull(model.call())
        assertNotNull(model.refusal)
        assertFalse(model.calling)
        assertEquals(setOf(3L), model.selected)
    }

    // Nobody is picked when the sheet opens: the count is 0, there is nothing to call, and «Позвать» refuses to start.
    @Test
    fun nobodyIsPickedWhenTheSheetOpens() = runTest {
        val api = FakeApi()
        api.people = listOf(TogetherPerson(id = 3, name = "Дядя"), TogetherPerson(id = 4, name = "Тётя"))
        var started = 0
        val model = TogetherInviteModel(api, itemId = 42, positionSec = 0.0) { users ->
            started++
            api.create(42, users)
        }
        assertEquals(0, model.count)
        assertTrue(model.selected.isEmpty())
        assertFalse(model.canCall)
        model.load()
        assertEquals(2, model.people.size)
        assertEquals(0, model.count)
        assertTrue(model.selected.isEmpty())
        assertFalse(model.canCall)
        assertNull(model.call())
        assertEquals(0, started)
        assertNull(api.created)

        model.toggle(model.people[0])
        assertEquals(1, model.count)
        assertTrue(model.canCall)
        model.toggle(model.people[0])
        assertEquals(0, model.count)
        assertFalse(model.canCall)
    }

    // A grey face is never picked, so it never makes the call possible.
    @Test
    fun aGreyFaceDoesNotEnableTheCall() = runTest {
        val api = FakeApi()
        api.people = listOf(TogetherPerson(id = 4, name = "Саша", ok = false, reason = "детский профиль"))
        val model = TogetherInviteModel(api, itemId = 42, positionSec = 0.0) { api.create(42, it) }
        model.load()
        model.toggle(model.people[0])
        assertEquals(0, model.count)
        assertFalse(model.canCall)
        assertNull(model.call())
    }

    // The sheet says where the others come in: «С 5:07», «С 1:12:40».
    @Test
    fun theSheetSaysFromWhere() = runTest {
        val short = TogetherInviteModel(FakeApi(), itemId = 42, positionSec = 307.4) { error("n/a") }
        assertEquals("5:07", short.fromClock)
        val long = TogetherInviteModel(FakeApi(), itemId = 42, positionSec = 4_360.0) { error("n/a") }
        assertEquals("1:12:40", long.fromClock)
        val start = TogetherInviteModel(FakeApi(), itemId = 42, positionSec = 0.0) { error("n/a") }
        assertEquals("0:00", start.fromClock)
    }

    // The line under the title: an episode as «Сезон 1, серия 5 · Серия · Сериал», anything else by its title.
    @Test
    fun theLineNamesThePlayingItem() {
        val episode = ItemDetail(id = 7, kind = Kind.EPISODE, title = "The Good Life", subtitle = "Billions · Season 1, episode 5")
        assertEquals("Season 1, episode 5 · The Good Life · Billions", TogetherInviteModel.itemLine(episode))
        val movie = ItemDetail(id = 8, kind = Kind.MOVIE, title = "Dune", subtitle = "Sci-Fi · Adventure")
        assertEquals("Dune", TogetherInviteModel.itemLine(movie))
        // an episode whose series could not be found: the server leaves the subtitle empty
        assertEquals("The Good Life", TogetherInviteModel.itemLine(episode.copy(subtitle = "")))
        // an episode named as its series is not said twice
        assertEquals("Season 1, episode 1 · Billions", TogetherInviteModel.itemLine(episode.copy(title = "Billions", subtitle = "Billions · Season 1, episode 1")))
        assertEquals("", TogetherInviteModel.itemLine(null))
    }
}
