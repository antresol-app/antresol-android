package app.antresol.core.model

import kotlinx.serialization.Serializable

/** `catalog` of [AppInfo]: the addon has a catalogue to browse; [label] is its name, [kinds] `movie` and/or `series`. */
@Serializable
data class WayCatalog(val label: String = "", val kinds: List<String> = emptyList())

/** A genre or a sort order of a catalogue. */
@Serializable
data class CatalogOption(val id: String = "", val label: String = "")

/** `GET x/app/catalog?kind=`: what the catalogue of a kind is browsed by. The first sort of a list is its default. */
@Serializable
data class CatalogOptions(
    val genres: List<CatalogOption> = emptyList(),
    /** The sorts without a genre. */
    val sorts: List<CatalogOption> = emptyList(),
    /** The sorts that work with a genre chosen. */
    val genreSorts: List<CatalogOption> = emptyList(),
)

/** A title of a catalogue: [ref] is opaque and opens it, [poster] a server path. */
@Serializable
data class CatalogItem(
    val ref: String = "",
    val title: String = "",
    val year: Int? = null,
    val poster: String = "",
    val badges: List<String> = emptyList(),
)

/** A page of `GET x/app/catalog/items`: about 30 titles, maybe fewer or none; no [cursor] is the end. */
@Serializable
data class CatalogPage(val items: List<CatalogItem> = emptyList(), val cursor: String? = null)

/** Body of `POST x/app/catalog/open`. */
@Serializable
data class CatalogOpenRequest(val kind: String, val ref: String)

/** Its answer: the TMDB title to open, else the way whose step sheet the [ref] opens. */
@Serializable
data class CatalogOpened(val tmdbId: Long = 0, val way: String = "", val ref: String = "")
