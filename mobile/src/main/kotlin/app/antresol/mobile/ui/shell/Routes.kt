package app.antresol.mobile.ui.shell

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import app.antresol.core.model.Card
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.ui.R
import app.antresol.ui.components.AntresolIcons
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object MoviesRoute

@Serializable
data object ShowsRoute

@Serializable
data object MusicRoute

@Serializable
data object BooksRoute

@Serializable
data object SearchRoute

/** Any card's detail page; [kind] is [Card.kind]. */
@Serializable
data class DetailRoute(val kind: String, val id: Long) {
    constructor(card: Card) : this(card.kind, card.id)
}

/** The page of a movie or series that is not in the library, by its TMDB id (`/api/title`). */
@Serializable
data class TitleRoute(val kind: String, val tmdbId: Long)

/**
 * A pushed grid page ("All Albums", "Audiobooks", a genre, a home shelf). [source] is a
 * [app.antresol.mobile.ui.browse.GridSource] encoded with [app.antresol.mobile.ui.browse.GridSource.encode].
 */
@Serializable
data class GridRoute(val source: String, val title: String)

/** Every song, paged; [title] is the page title. */
@Serializable
data class SongsRoute(val title: String)

@Serializable
data object SettingsRoute

/** «My Requests» of a kid profile. */
@Serializable
data object MyRequestsRoute

/** «Requests» of an administrator: the kids' requests to answer. */
@Serializable
data object RequestsRoute

/** «Sign in a TV»: the QR scanner and the approval of a TV's sign-in request. */
@Serializable
data object PairTvRoute

/** «Licences»: the notices of what the app ships with. */
@Serializable
data object LicensesRoute

/** «ТВ»: the live channels, a tab of its own (one numbered list, or the guide). */
@Serializable
data object ChannelsRoute

/** The comic reader for volume [volumeId] ([fromStart]: page 1, not the saved page); full screen without the tab bar. */
@Serializable
data class ComicReaderRoute(val volumeId: Long, val fromStart: Boolean = false)

/** The PDF reader for book [bookId] ([fromStart]: page 1, not the saved page); full screen without the tab bar. */
@Serializable
data class PdfReaderRoute(val bookId: Long, val fromStart: Boolean = false)

/** The page reader for the EPUB, FB2, MOBI or AZW3 book [bookId] ([fromStart]: the start, not the saved place); full screen. */
@Serializable
data class BookReaderRoute(val bookId: Long, val fromStart: Boolean = false)

/** The bottom bar tabs in display order; Search sits in its own round button next to the pill. */
enum class NavTab(val route: Any, @StringRes val label: Int, val icon: ImageVector) {
    Home(HomeRoute, R.string.nav_home, MobileIcons.Home),
    Movies(MoviesRoute, R.string.nav_movies, MobileIcons.Film),
    Shows(ShowsRoute, R.string.nav_tv_shows, MobileIcons.Tv),
    Tv(ChannelsRoute, R.string.nav_tv, MobileIcons.LiveTv),
    Music(MusicRoute, R.string.nav_music, MobileIcons.Music),
    Books(BooksRoute, R.string.nav_books, MobileIcons.Book),
    Search(SearchRoute, R.string.nav_search, AntresolIcons.Search),
}
