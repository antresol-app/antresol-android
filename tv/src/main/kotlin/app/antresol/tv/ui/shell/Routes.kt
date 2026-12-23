package app.antresol.tv.ui.shell

import androidx.annotation.StringRes
import app.antresol.core.model.Card
import app.antresol.ui.R
import app.antresol.ui.playback.ResumeMode
import kotlinx.serialization.Serializable

/**
 * The empty start destination under every tab. Each tab (Home too) sits on it, so switching tabs
 * saves and restores every tab the same way and a tab's saved state can be cleared on its own.
 */
@Serializable
data object ShellRootRoute

@Serializable
data object HomeRoute

@Serializable
data object MoviesRoute

@Serializable
data object ShowsRoute

/** The «TV» tab: live channels by section. */
@Serializable
data object ChannelsRoute

@Serializable
data object MusicRoute

@Serializable
data object SearchRoute

@Serializable
data object SettingsRoute

/** «My Requests» of a kid profile (from Settings). */
@Serializable
data object MyRequestsRoute

/** «Requests» of an administrator: the kids' requests to answer (from Settings). */
@Serializable
data object RequestsRoute

/** A library grid; [kind] is a [app.antresol.tv.ui.browse.GridKind] name, [genre] narrows albums. */
@Serializable
data class GridRoute(val kind: String, val genre: String = "")

@Serializable
data object SongsRoute

@Serializable
data object NowPlayingRoute

/** The comic reader for a comic volume id, at the saved page or (with [fromStart]) the first. */
@Serializable
data class ComicReaderRoute(val volumeId: Long, val fromStart: Boolean = false)

/** Any card's detail page; [kind] is [Card.kind]. */
@Serializable
data class DetailRoute(val kind: String, val id: Long) {
    constructor(card: Card) : this(card.kind, card.id)
}

/** The page of a movie or series that is not in the library, by its TMDB id (`/api/title`). */
@Serializable
data class TitleRoute(val kind: String, val tmdbId: Long)

/**
 * The video player for a movie, episode, season or series id (a series plays its next episode).
 * [resume] is a [app.antresol.tv.ui.player.ResumeMode] name; a [startAtMs] of 0 or more starts there and asks nothing.
 * All of it is how the player starts; what it is at later (the next episode) is in the entry's saved state.
 */
@Serializable
data class PlayerRoute(
    val itemId: Long,
    val resume: String,
    val way: String = "",
    val startAtMs: Long = -1,
    /** The prompt may offer a Family member's own mark: not when the page that started it offers it itself. */
    val askOwn: Boolean = true,
)

/**
 * A trailer, full screen: with [play] (the server fetches it) in the app's own player, else the
 * embedded player for [key]. [name] shows while it loads.
 */
@Serializable
data class TrailerRoute(val play: String, val key: String, val name: String)

/** A live channel, full screen; Up/Down switch channels inside the list of [filter] (a [ChannelFilter] key). */
@Serializable
data class LiveRoute(val channelId: Long, val filter: String = "all")

/** The top navigation pills, in display order. The search pill shows only its icon ([label] is its description). */
enum class NavTab(val route: Any, @StringRes val label: Int, val iconOnly: Boolean = false) {
    Search(SearchRoute, R.string.nav_search, iconOnly = true),
    Home(HomeRoute, R.string.nav_home),
    Movies(MoviesRoute, R.string.nav_movies),
    Shows(ShowsRoute, R.string.nav_tv_shows),
    Tv(ChannelsRoute, R.string.nav_tv),
    Music(MusicRoute, R.string.nav_music),
}
