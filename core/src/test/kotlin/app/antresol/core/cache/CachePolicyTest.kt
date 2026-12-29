package app.antresol.core.cache

import app.antresol.core.cache.CachePolicy.Change
import app.antresol.core.cache.CachePolicy.Kind
import app.antresol.core.cache.CachePolicy.Shown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {
    @Test
    fun theMainScreensAreKept() {
        listOf(
            "api/home", "api/items", "api/items/12", "api/progress/12", "api/tracking/series/1399/episodes",
            "api/music/home", "api/music/genres", "api/music/albums", "api/music/albums/3", "api/music/artists/4",
            "api/music/playlists", "api/music/playlists/2", "api/music/songs", "api/books", "api/books/home", "api/books/8",
        ).forEach { assertTrue(it, CachePolicy.cacheable(it)) }
    }

    @Test
    fun theSessionPlaybackAndEverythingElseAreNot() {
        listOf(
            "api/me", "api/me/devices", "api/auth/media-key", "api/profiles", "api/health", "api/search",
            "api/items/12/trailers", "api/items/12/family", "api/play/5", "api/hls/abc", "api/music/shuffle",
            "api/music/lyrics/3", "api/music/tracks/3", "api/requests", "api/requests/mine", "api/channels",
            "api/addons/web", "api/addons/x/x/app", "api/title/movie/5", "api/comics/3/pages", "api/library/status",
            "api/sendto/targets", "home", "api/items/abc",
        ).forEach { assertFalse(it, CachePolicy.cacheable(it)) }
    }

    @Test
    fun theKeyHoldsTheQueryAndTheLanguage() {
        assertEquals("api/items?kind=movie&limit=120 #ru", CachePolicy.key("api/items", "kind=movie&limit=120", "ru"))
        assertEquals("api/home #en", CachePolicy.key("api/home", null, "en"))
    }

    @Test
    fun aWriteChangesOnlyWhatItCan() {
        assertEquals(Change(home = true, items = setOf(5)), CachePolicy.change("PUT", "api/progress/5"))
        assertEquals(Change(home = true, items = setOf(5)), CachePolicy.change("POST", "api/progress/5/adopt"))
        assertEquals(Change(home = true, items = setOf(5)), CachePolicy.change("POST", "api/progress/5/own"))
        assertEquals(Change(home = true, items = setOf(5)), CachePolicy.change("POST", "api/items/5/watched"))
        assertEquals(Change(items = setOf(5)), CachePolicy.change("PUT", "api/items/5/track-prefs"))
        assertEquals(Change(home = true, items = setOf(5)), CachePolicy.change("DELETE", "api/watchlist/5"))
        assertEquals(Change(home = true), CachePolicy.change("PUT", "api/addons/x/x/app/progress"))
        assertEquals(Change(home = true), CachePolicy.change("POST", "api/addons/x/x/app/run"))
        assertEquals(Change(home = true), CachePolicy.change("PUT", "api/play/input/abc/progress"))
        assertEquals(Change(musicHome = true), CachePolicy.change("POST", "api/music/plays"))
        assertEquals(Change(music = true), CachePolicy.change("POST", "api/music/star/3"))
        listOf(
            "PUT api/me/ui-language", "POST api/play/5", "POST api/play/input/abc", "PUT api/hls/abc", "DELETE api/hls/abc",
            "POST api/auth/token", "POST api/auth/media-key", "PUT api/me/playback-prefs/auto-skip", "PATCH api/me/device",
            "DELETE api/me/devices/4", "PUT api/channels/last", "POST api/channels/opened", "POST api/logout",
            "GET api/home", "POST api/title/movie/603/offers", "POST api/addons/x/x/app/catalog/open", "POST api/addons/x/x/app/step",
            "POST api/trailers/abc/play",
        ).forEach { val (m, p) = it.split(' '); assertNull(it, CachePolicy.change(m, p)) }
        listOf("PUT api/me/devices/current/history", "POST api/me/managed", "POST api/requests", "POST api/requests/3/approve")
            .forEach { val (m, p) = it.split(' '); assertEquals(it, Change.ALL, CachePolicy.change(m, p)) }
    }

    @Test
    fun aChangeHitsTheAnswersThatShowItsItems() {
        val x = Change(home = true, items = setOf(5))
        val shows5 = Shown(ids = setOf(5, 6))
        val shows6 = Shown(ids = setOf(6))
        assertTrue(CachePolicy.hits(Kind.Home, Shown(), x, setOf(5)))
        assertTrue(CachePolicy.hits(Kind.Item(5), shows6, x, setOf(5)))
        assertTrue(CachePolicy.hits(Kind.List, shows5, x, setOf(5)))
        assertFalse(CachePolicy.hits(Kind.List, shows6, x, setOf(5)))
        assertFalse(CachePolicy.hits(Kind.Item(6), shows6, x, setOf(5)))
        assertFalse(CachePolicy.hits(Kind.Music, Shown(), x, setOf(5)))
        // Unknown contents: any item's change forgets it.
        assertTrue(CachePolicy.hits(Kind.Guide, null, x, setOf(5)))
        // A track choice: not Home.
        assertFalse(CachePolicy.hits(Kind.Home, Shown(), Change(items = setOf(5)), setOf(5)))
        assertTrue(CachePolicy.hits(Kind.MusicHome, Shown(), Change(music = true), emptySet()))
        assertFalse(CachePolicy.hits(Kind.Music, Shown(), Change(musicHome = true), emptySet()))
        assertTrue(CachePolicy.hits(Kind.Music, Shown(), Change.ALL, emptySet()))
    }

    @Test
    fun anAnswerKnowsTheItemsItShowsAndTheirSeries() {
        val series = CachePolicy.shown(
            """{"id":9,"kind":"series","seasons":[{"id":10,"episodes":[{"id":11,"seriesId":9},{"id":12}]}],"next":{"id":11,"seriesId":9}}""",
            Kind.Item(9),
        )
        assertTrue(series.ids.containsAll(listOf(9L, 10L, 11L, 12L)))
        assertEquals(mapOf(10L to 9L, 11L to 9L, 12L to 9L), series.parents)

        val guide = CachePolicy.shown(
            """{"title":{"kind":"series","tmdbId":1399,"itemId":9},"episodes":[{"season":1,"number":1,"sources":[{"kind":"library","meta":{"itemId":11,"fileId":70}}]}]}""",
            Kind.Guide,
        )
        assertTrue(guide.ids.containsAll(listOf(9L, 11L)))
        assertEquals(mapOf(11L to 9L), guide.parents)

        val list = CachePolicy.shown("""{"items":[{"id":1,"kind":"movie"},{"id":2,"kind":"series"}],"total":2}""", Kind.List)
        assertEquals(setOf(1L, 2L), list.ids)
        // Home needs none; a body of another shape gives none.
        assertEquals(Shown(), CachePolicy.shown("""{"hero":[{"id":1}]}""", Kind.Home))
        assertEquals(Shown(), CachePolicy.shown("not json", Kind.List))
    }
}
