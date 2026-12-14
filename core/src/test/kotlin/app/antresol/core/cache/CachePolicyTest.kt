package app.antresol.core.cache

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
    fun writesMakeTheirAnswersStale() {
        val progress = CachePolicy.staleAfter("PUT", "api/progress/5")!!
        assertTrue(progress("api/home?addons=1&family=1 #ru"))
        assertTrue(progress("api/items/9 #ru"))
        assertTrue(progress("api/books/home #ru"))
        assertFalse(progress("api/music/home #ru"))

        val star = CachePolicy.staleAfter("POST", "api/music/star/3")!!
        assertTrue(star("api/music/albums/3 #ru"))
        assertFalse(star("api/home #ru"))

        val play = CachePolicy.staleAfter("POST", "api/music/plays")!!
        assertTrue(play("api/music/home #ru"))
        assertFalse(play("api/music/albums/3 #ru"))

        val watchlist = CachePolicy.staleAfter("DELETE", "api/watchlist/5")!!
        assertTrue(watchlist("api/items/5 #ru"))
        assertFalse(watchlist("api/music/home #ru"))

        val keepalive = CachePolicy.staleAfter("PUT", "api/hls/abc")!!
        assertFalse(keepalive("api/home #ru"))
        val signIn = CachePolicy.staleAfter("POST", "api/auth/token")!!
        assertFalse(signIn("api/home #ru"))
    }

    @Test
    fun theLanguageOrTheDevicesHistoryWipeTheProfile() {
        assertNull(CachePolicy.staleAfter("PUT", "api/me/ui-language"))
        assertNull(CachePolicy.staleAfter("PUT", "api/me/devices/current/history"))
    }
}
