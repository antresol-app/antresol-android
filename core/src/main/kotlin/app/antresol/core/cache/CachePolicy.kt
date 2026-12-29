package app.antresol.core.cache

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Which answers [JsonCache] keeps ([cacheable], [Kind]) and what a write of this device can change in them ([change]).
 *
 * Kept: the `GET`s the main screens are built of — Home, the library's lists and pages (movies, series, music, books),
 * a page's progress and a title's episode guide. Never kept: anything about the session or the device (`me`, `auth`,
 * devices, media keys), playback (`play`, `hls`, subtitles), search, requests, addons' calls, channels and every write.
 *
 * Invalidation is targeted: each kept answer remembers the library items it shows ([shown]), so a place or a mark in
 * item X forgets Home, X's page, the lists and pages that show X and, for an episode, its series' page and guide.
 *
 * Paths are relative to the server's address, without a leading slash (`api/items/12`).
 */
object CachePolicy {
    private const val API = "api/"

    /** Which endpoint a kept answer is of. */
    sealed interface Kind {
        /** Home and the books' Home: their «Продолжить» may gain any item. */
        data object Home : Kind

        /** A list of cards (movies and series, books). */
        data object List : Kind

        /** A page of one item ([id]): the item, a book, the item's progress. */
        data class Item(val id: Long) : Kind

        /** A title's episode guide. */
        data object Guide : Kind

        /** Music's Home («Недавно»). */
        data object MusicHome : Kind

        /** Every other music answer (albums, artists, playlists, songs, genres). */
        data object Music : Kind
    }

    /** What a write can change in the kept answers of its profile. */
    data class Change(
        /** Every answer of the profile. */
        val everything: Boolean = false,
        /** Home (its «Продолжить», «Хочу посмотреть», the addons' cards). */
        val home: Boolean = false,
        /** Music's Home only (a play). */
        val musicHome: Boolean = false,
        /** Every music answer (a star, a playlist). */
        val music: Boolean = false,
        /** The library items whose place, mark or list changed: their pages and every answer that shows them. */
        val items: Set<Long> = emptySet(),
    ) {
        val isEmpty: Boolean get() = !everything && !home && !musicHome && !music && items.isEmpty()

        companion object {
            val ALL = Change(everything = true)
        }
    }

    /** The items an answer shows, and the series of each episode in it ([parents]: episode or season → series). */
    data class Shown(val ids: Set<Long> = emptySet(), val parents: Map<Long, Long> = emptyMap())

    /** The kind of a kept [path], or null when a `GET` of it is not kept. */
    fun kind(path: String): Kind? {
        if (!path.startsWith(API)) return null
        val parts = path.removePrefix(API).split('/')
        fun id(i: Int) = parts.getOrNull(i)?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toLongOrNull()
        return when (parts[0]) {
            "home" -> if (parts.size == 1) Kind.Home else null
            // The lists, a page, and its progress; not a page's trailers or family (they change by others' doing).
            "items" -> when (parts.size) {
                1 -> Kind.List
                2 -> id(1)?.let { Kind.Item(it) }
                else -> null
            }
            "progress" -> if (parts.size == 2) id(1)?.let { Kind.Item(it) } else null
            "tracking" -> if (parts.size == 4 && parts[3] == "episodes" && id(2) != null) Kind.Guide else null
            "books" -> when {
                parts.size == 1 -> Kind.List
                parts.size == 2 && parts[1] == "home" -> Kind.Home
                parts.size == 2 -> id(1)?.let { Kind.Item(it) }
                else -> null
            }
            "music" -> when (parts.getOrNull(1)) {
                "home" -> if (parts.size == 2) Kind.MusicHome else null
                "genres", "songs" -> if (parts.size == 2) Kind.Music else null
                "albums", "artists", "playlists" ->
                    if (parts.size == 2 || parts.size == 3 && id(2) != null) Kind.Music else null
                else -> null
            }
            else -> null
        }
    }

    /** Whether a `GET` of [path] is kept. */
    fun cacheable(path: String): Boolean = kind(path) != null

    /** The kind of a kept answer by its [key] ([CachePolicy.key]). */
    internal fun kindOfKey(key: String): Kind? = kind(key.substringBefore(" #").substringBefore('?'))

    /** The key of an answer: what was asked ([path] and its [query]) and in which [language] the server answered it. */
    fun key(path: String, query: String?, language: String): String =
        (if (query.isNullOrEmpty()) path else "$path?$query") + " #" + language

    /** Calls that change nothing a kept answer shows: playback plumbing, sign-in, the device's own report, channels… */
    private val UNTOUCHED = listOf(
        "api/hls/", "api/auth/", "api/channels/", "api/files/", "api/sendto", "api/logout", "api/annotations/",
        "api/me/playback-prefs", "api/me/ui-language", "api/trailers/",
    )

    /**
     * What this device's [method] on [path] (anything but a `GET`) can change in the kept answers, or null for nothing:
     * - a place, a mark, «Хочу посмотреть», a Family adoption of item X: Home and what shows X;
     * - the item's own track choices: what shows X (not Home);
     * - an addon's or an input's place of a title off the library, a title's adoption: Home;
     * - the interface language: nothing (answers are kept per language, `me` is not kept);
     * - play sessions, trailers, playback preferences, sign-in, the device's platform, channels: nothing;
     * - music: music's Home for a play, all of music for a star or a playlist;
     * - any other write (a request, a managed history, this device's history…): the whole profile.
     */
    fun change(method: String, path: String): Change? {
        if (method == "GET" || method == "HEAD") return null
        if (UNTOUCHED.any { path.startsWith(it) } || path == "api/me/device") return null
        if (path.startsWith("api/me/devices/") && path != "api/me/devices/current/history") return null
        if (!path.startsWith(API)) return Change.ALL
        val parts = path.removePrefix(API).split('/')
        // Asking what can play a title is a question, not a write: a page that asks again and again must not forget Home.
        if (parts.size == 4 && parts[0] == "title" && parts[3] == "offers") return null
        // So is what a title of an addon's catalogue opens.
        if (parts.size == 6 && parts[0] == "addons" && parts[4] == "catalog" && parts[5] == "open") return null
        // And one step of an addon's choice; what is chosen is sent by `x/app/run`, which changes Home.
        if (parts.size == 5 && parts[0] == "addons" && parts[2] == "x" && parts[3] == "app" && parts[4] == "step") return null
        val id = parts.getOrNull(1)?.toLongOrNull()
        return when (parts[0]) {
            // `api/play/{fileId}` opens a play session; `api/play/input/{id}` too, its `progress` is a place off the library.
            "play" -> when {
                parts.size == 4 && parts[1] == "input" && parts[3] == "progress" -> Change(home = true)
                parts.size == 2 || parts.size == 3 && parts[1] == "input" -> null
                else -> Change.ALL
            }
            "progress" -> when {
                id == null -> Change.ALL
                parts.size == 2 || parts.size == 3 && (parts[2] == "adopt" || parts[2] == "own") -> Change(home = true, items = setOf(id))
                else -> Change.ALL
            }
            "items" -> when {
                id == null || parts.size != 3 -> Change.ALL
                parts[2] == "watched" -> Change(home = true, items = setOf(id))
                parts[2] == "track-prefs" -> Change(items = setOf(id))
                else -> Change.ALL
            }
            "watchlist" -> if (id != null && parts.size == 2) Change(home = true, items = setOf(id)) else Change.ALL
            "addons", "title" -> Change(home = true)
            "music" -> if (parts.getOrNull(1) == "plays") Change(musicHome = true) else Change(music = true)
            else -> Change.ALL
        }
    }

    /** Whether [change] (with the series of its items, [affected]) can change an answer of [kind] showing [shown]. */
    internal fun hits(kind: Kind?, shown: Shown?, change: Change, affected: Set<Long>): Boolean {
        if (change.everything) return true
        return when (kind) {
            null -> false
            Kind.Home -> change.home
            Kind.MusicHome -> change.music || change.musicHome
            Kind.Music -> change.music
            Kind.List, Kind.Guide, is Kind.Item -> {
                if (affected.isEmpty()) return false
                if (kind is Kind.Item && kind.id in affected) return true
                // Not known (a file without its line): any item's change forgets it.
                shown == null || shown.ids.any { it in affected }
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The items an answer of [kind] shows: every `id`, `itemId` and `seriesId` in it (a few ids of another kind, a file's or
     * a person's, only forget it a little more often), and the series of its episodes (a card's `seriesId`, a series
     * page's seasons and episodes, a guide's library copies). Home and music need none.
     */
    fun shown(body: String, kind: Kind?): Shown {
        if (kind == null || kind == Kind.Home || kind == Kind.Music || kind == Kind.MusicHome) return Shown()
        val root = try {
            json.parseToJsonElement(body)
        } catch (_: Exception) {
            return Shown()
        }
        val ids = HashSet<Long>()
        val parents = HashMap<Long, Long>()
        fun number(e: JsonElement?): Long? = (e as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
        fun walk(e: JsonElement, under: Long?) {
            when (e) {
                is JsonObject -> {
                    for (k in ID_KEYS) number(e[k])?.let(ids::add)
                    val id = number(e["id"])
                    val series = number(e["seriesId"])
                    if (id != null && series != null && id != series) parents[id] = series
                    if (under != null) number(e["itemId"])?.takeIf { it != under }?.let { parents[it] = under }
                    e.values.forEach { walk(it, under) }
                }
                is List<*> -> e.forEach { (it as? JsonElement)?.let { x -> walk(x, under) } }
                else -> Unit
            }
        }
        val top = root as? JsonObject
        when (kind) {
            is Kind.Item -> {
                walk(root, null)
                // A series page: its seasons and their episodes.
                (top?.get("seasons") as? List<*>)?.forEach { season ->
                    val s = season as? JsonObject ?: return@forEach
                    number(s["id"])?.takeIf { it != kind.id }?.let { parents[it] = kind.id }
                    (s["episodes"] as? List<*>)?.forEach { episode ->
                        number((episode as? JsonObject)?.get("id"))?.takeIf { it != kind.id }?.let { parents[it] = kind.id }
                    }
                }
            }
            Kind.Guide -> {
                val series = number((top?.get("title") as? JsonObject)?.get("itemId")) ?: number(top?.get("itemId"))
                top?.forEach { (k, v) -> walk(v, if (k == "episodes") series else null) }
            }
            else -> walk(root, null)
        }
        return Shown(ids, parents)
    }

    private val ID_KEYS = listOf("id", "itemId", "seriesId")
}
