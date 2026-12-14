package app.antresol.core.cache

/**
 * Which answers [JsonCache] keeps and which of them a write of this device makes stale.
 *
 * Kept: the `GET`s the main screens are built of — Home, the library's lists and pages (movies, series, music, books)
 * and a page's progress and episode guide. Never kept: anything about the session or the device (`me`, `auth`, devices,
 * media keys), playback (`play`, `hls`, subtitles), search, requests, addons' calls, channels and every write.
 *
 * Paths are relative to the server's address, without a leading slash (`api/items/12`).
 */
object CachePolicy {
    private val ID = Regex("\\d+")
    private const val API = "api/"

    /** Whether a `GET` of [path] is kept. */
    fun cacheable(path: String): Boolean {
        if (!path.startsWith(API)) return false
        val parts = path.removePrefix(API).split('/')
        return when (parts[0]) {
            "home" -> parts.size == 1
            // The lists, a page, and its progress; not a page's trailers or family (they change by others' doing).
            "items", "progress" -> parts.size == 1 && parts[0] == "items" || parts.size == 2 && ID.matches(parts[1])
            "tracking" -> parts.size == 4 && parts[3] == "episodes"
            "books" -> parts.size == 1 || parts.size == 2 && (parts[1] == "home" || ID.matches(parts[1]))
            "music" -> parts.size >= 2 && when (parts[1]) {
                "home", "genres" -> parts.size == 2
                "albums", "artists", "playlists" -> parts.size == 2 || parts.size == 3 && ID.matches(parts[2])
                "songs" -> parts.size == 2
                else -> false
            }
            else -> false
        }
    }

    /** The key of an answer: what was asked ([path] and its [query]) and in which [language] the server answered it. */
    fun key(path: String, query: String?, language: String): String =
        (if (query.isNullOrEmpty()) path else "$path?$query") + " #" + language

    /**
     * After this device's successful [method] on [path] (anything but a `GET`): which kept keys are stale now, or null
     * when the whole owner's answers are ([wipesOwner]). A write that changes no kept answer gives a match of nothing.
     */
    fun staleAfter(method: String, path: String): ((key: String) -> Boolean)? {
        if (method == "GET" || method == "HEAD") return { false }
        if (wipesOwner(path)) return null
        val parts = path.removePrefix(API).split('/')
        return when (parts[0]) {
            // A position, a watched mark, a place taken from a member: Home, the video and book pages and lists, episode
            // guides (a series' page holds its episodes' marks, so all pages, not only the one written).
            "progress", "title" -> ::videoOrBook
            "items" -> if (parts.lastOrNull() == "watched") ::videoOrBook else { _ -> false }
            "watchlist" -> { key -> key.startsWith("api/home") || key.startsWith("api/items") }
            "music" -> when (parts.getOrNull(1)) {
                // A play only moves «Недавно»; a star or a playlist can show anywhere in Music.
                "plays" -> { key -> key.startsWith("api/music/home") }
                else -> { key -> key.startsWith("api/music/") }
            }
            // An addon's or an input's position of a title off the library: Home's «Продолжить».
            "addons", "play" -> if (parts.lastOrNull() == "progress" || parts.lastOrNull() == "own") ::homeOnly else { _ -> false }
            else -> { _ -> false }
        }
    }

    /** The profile's interface language, or the history this device writes in: every kept answer may differ now. */
    private fun wipesOwner(path: String): Boolean =
        path == "api/me/ui-language" || path == "api/me/devices/current/history"

    private fun homeOnly(key: String) = key.startsWith("api/home")

    private fun videoOrBook(key: String) =
        key.startsWith("api/home") || key.startsWith("api/items") || key.startsWith("api/progress/") ||
            key.startsWith("api/tracking/") || key.startsWith("api/books")
}
