package app.antresol.core.model

import kotlinx.serialization.Serializable

/** Item kinds as they appear in [Card.kind]. */
object Kind {
    const val MOVIE = "movie"
    const val SERIES = "series"
    const val SEASON = "season"
    const val EPISODE = "episode"
    const val ARTIST = "artist"
    const val ALBUM = "album"
    const val PLAYLIST = "playlist"
    const val AUDIOBOOK = "audiobook"
    const val BOOK = "book"
    const val COMIC = "comic"
    const val COMIC_VOLUME = "comic_volume"

    /** Books, audiobooks, comics and comic volumes (the TV apps have no books). */
    /** What the video player plays; a series or season plays its next episode. Their pages offer trailers. */
    val VIDEO = setOf(MOVIE, SERIES, SEASON, EPISODE)

    fun isBook(kind: String): Boolean = kind == BOOK || kind == AUDIOBOOK || kind == COMIC || kind == COMIC_VOLUME
}

/**
 * Fields shared by every card-shaped object. The server flattens these into item detail,
 * episode cards and comic volume cards, so those types implement this interface too.
 */
interface CardFields {
    val id: Long
    val kind: String
    val title: String
    val subtitle: String
    val year: Int?
    val poster: String
    val backdrop: String
    val logo: String
    val progress: Double
    val badges: List<String>
    val seriesId: Long?

    /**
     * Episodes only: a 16:9 picture of this episode (its own still, else a frame of its video).
     * `""` when the server sends none; [wideImage] falls back to the backdrop.
     */
    val thumb: String get() = ""

    /** The profile finished it (a series or season: every episode of it in the library). */
    val watched: Boolean get() = false

    /** The picture of a 16:9 tile: the episode's own [thumb], else the backdrop, else the poster. */
    val wideImage: String get() = thumb.ifEmpty { backdrop.ifEmpty { poster } }

    /** What a 16:9 tile shows when its [thumb] fails to load: the backdrop, else the poster ("" when there is no thumb). */
    val wideFallback: String get() = if (thumb.isEmpty()) "" else backdrop.ifEmpty { poster }

    fun toCard(): Card = Card(
        id = id, kind = kind, title = title, subtitle = subtitle, year = year,
        poster = poster, backdrop = backdrop, logo = logo, progress = progress,
        badges = badges, seriesId = seriesId, thumb = thumb, watched = watched,
    )
}

/**
 * The Card object (spec section 3.1). Image fields are server-relative paths or `""`. [id] 0 is a title off the
 * library (a TMDB card of «Вышло новое», an addon's «Продолжить»): [opensTitlePage] says whether it has a TMDB id to
 * open a page by, and [Shelf.openable] leaves out one that has not; a card without an id reads as one.
 */
@Serializable
data class Card(
    override val id: Long = 0,
    override val kind: String = "",
    override val title: String = "",
    override val subtitle: String = "",
    override val year: Int? = null,
    override val poster: String = "",
    override val backdrop: String = "",
    override val logo: String = "",
    override val progress: Double = 0.0,
    override val badges: List<String> = emptyList(),
    val onServer: Boolean = true,
    override val seriesId: Long? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val resumeSec: Double? = null,
    override val thumb: String = "",
    override val watched: Boolean = false,
    /** A title that is not in the library ([id] 0): its TMDB id, which opens the page of the title. */
    val tmdbId: Long? = null,
    /** A card of the Family profile's «Продолжить» that is a member's own place: whose it is and where. */
    val viewer: CardViewer? = null,
    /**
     * A card of an addon's «Продолжить» ([id] 0): the addon that sent it (an id of the data, never named in the app)
     * and its key as the server namespaced it («addon:<id>:<key>»); empty for any other card.
     */
    val addonId: String = "",
    val key: String = "",
) : CardFields {
    override fun toCard(): Card = this

    /** The line of a member's card on the Family's «Продолжить» («Anna · 0:43»); null for any other card. */
    val viewerLine: String? get() = viewer?.takeIf { it.name.isNotEmpty() }?.line

    /** A title off the library with a TMDB id the apps can open a page for. */
    val opensTitlePage: Boolean get() = id <= 0 && (tmdbId ?: 0) > 0 && (kind == Kind.MOVIE || kind == Kind.SERIES)

    /**
     * What a row of cards keys this card by: a library item's kind and id, a title off the library's addon key (the same
     * title from two addons is two cards), else its kind, id and TMDB id. A shelf row (a lazy list) rejects a key held twice.
     */
    val rowKey: String
        get() = if (opensTitlePage && key.isNotEmpty()) key else "$kind/$id/${tmdbId ?: 0}"

    /** What makes two cards of a shelf the same one: the library's item, or the row key of a title off the library. */
    internal val identity: Any get() = if (id > 0) kind to id else rowKey

    /** What selecting this card does by itself, or null when it opens its page instead (see [OnlineStart]). */
    val onlineStart: OnlineStart?
        get() {
            if (!opensTitlePage || addonId.isEmpty()) return null
            // A member who has not started the title (position 0) has no place to take.
            val from = viewer?.takeIf { it.userId > 0 && it.positionMs > 0 }?.userId
            return OnlineStart(addonId, kind, tmdbId ?: 0, from)
        }
}

/**
 * What selecting an online card of Home does: the addon that sent it plays the title on from its own record (`quick`). On
 * the Family's card of a member ([adoptFrom]) their place becomes this profile's own first.
 */
data class OnlineStart(val addonId: String, val kind: String, val tmdbId: Long, val adoptFrom: Long? = null)

@Serializable
data class Shelf(
    val id: String,
    val title: String = "",
    val cards: List<Card> = emptyList(),
) {
    /**
     * The cards the apps can show, each once: library items and, with [online], titles off the library that carry a TMDB
     * id (an addon's «Продолжить», the Family's online places, a followed title of «Вышло новое»), which open the page of
     * the title. «Вышло новое» (`tracked-new`) lists followed titles that are not in the library as TMDB cards with id 0:
     * one without a TMDB id has no page, and several share kind and id: a shelf row keyed by them would hold one key
     * twice, which Compose's lazy lists reject with a crash the moment that row is composed.
     */
    fun openable(online: Boolean = false): Shelf {
        val kept = cards.filter { it.id > 0 || (online && it.opensTitlePage) }.distinctBy { it.identity }
        return if (kept.size == cards.size) this else copy(cards = kept)
    }
}

/** [Shelf.openable] of every shelf, without the shelves that are left with no card. */
fun List<Shelf>.openable(online: Boolean = false): List<Shelf> = mapNotNull { shelf -> shelf.openable(online).takeIf { it.cards.isNotEmpty() } }

/** Shelf ids of `GET /api/home`, `GET /api/music/home` and `GET /api/books/home`. */
object ShelfId {
    const val CONTINUE = "continue"
    const val RECENTLY_PLAYED = "recently-played"
    const val READING = "reading"
    const val RECENT_MOVIES = "recent-movies"
    const val RECENT_SERIES = "recent-series"
    const val WATCHLIST = "watchlist"
    const val RECENT_ALBUMS = "recent-albums"
    const val ARTISTS = "artists"
    const val PLAYLISTS = "playlists"
    const val WANT = "want"
    const val AUDIOBOOKS = "audiobooks"
    const val BOOKS = "books"
    const val COMICS = "comics"
    const val DONE = "done"
}

@Serializable
data class HomeResponse(
    val hero: List<Card> = emptyList(),
    val shelves: List<Shelf> = emptyList(),
) {
    /**
     * What the apps show: [Shelf.openable] shelves (with [online]: also the titles off the library) and a hero of library
     * cards (its page is the library's).
     */
    fun openable(online: Boolean = false): HomeResponse =
        HomeResponse(hero = hero.filter { it.id > 0 }.distinctBy { it.identity }, shelves = shelves.openable(online))

    /** Home without book cards, and without shelves that held only books (the TV apps have no books). */
    fun withoutBooks(): HomeResponse = HomeResponse(
        hero = hero.filterNot { Kind.isBook(it.kind) },
        shelves = shelves.mapNotNull { shelf ->
            shelf.copy(cards = shelf.cards.filterNot { Kind.isBook(it.kind) }).takeIf { it.cards.isNotEmpty() }
        },
    )
}

/** Response of shelf-only home screens (`/api/music/home`, `/api/books/home`). */
@Serializable
data class ShelvesResponse(val shelves: List<Shelf> = emptyList()) {
    /** What the apps show: [Shelf.openable] shelves. */
    fun openable(): ShelvesResponse = ShelvesResponse(shelves.openable())
}

/** A page of a list with `total`, used for items, albums, artists, songs and books. */
@Serializable
data class Page<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
)

/** `GET /api/search`. */
@Serializable
data class SearchResults(
    val library: List<Card> = emptyList(),
    val albums: List<Card> = emptyList(),
    val artists: List<Card> = emptyList(),
    val songs: List<Track> = emptyList(),
    val audiobooks: List<Card> = emptyList(),
    val books: List<Card> = emptyList(),
    val comics: List<Card> = emptyList(),
) {
    val isEmpty: Boolean
        get() = library.isEmpty() && albums.isEmpty() && artists.isEmpty() && songs.isEmpty() &&
            audiobooks.isEmpty() && books.isEmpty() && comics.isEmpty()
}

/** `GET /api/library/status`. Counts are library totals. */
@Serializable
data class LibraryStatus(
    val running: Boolean = false,
    val queued: Boolean = false,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val error: String? = null,
    val movies: Int = 0,
    val episodes: Int = 0,
    val albums: Int = 0,
    val tracks: Int = 0,
    val books: Int = 0,
    val audiobooks: Int = 0,
    val comics: Int = 0,
    val files: Int = 0,
    val skipped: Int = 0,
    val removed: Int = 0,
)
