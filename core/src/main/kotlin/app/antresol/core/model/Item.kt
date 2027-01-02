package app.antresol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET /api/items/{id}` for movie, series, season and episode ids: card fields plus detail. */
@Serializable
data class ItemDetail(
    override val id: Long,
    override val kind: String = "",
    override val title: String = "",
    override val subtitle: String = "",
    override val year: Int? = null,
    override val poster: String = "",
    override val backdrop: String = "",
    override val logo: String = "",
    override val progress: Double = 0.0,
    override val badges: List<String> = emptyList(),
    override val seriesId: Long? = null,
    val originalTitle: String? = null,
    val overview: String = "",
    val genres: List<String> = emptyList(),
    /** Minutes. */
    val runtime: Int? = null,
    val rating: String? = null,
    val cast: List<CastMember> = emptyList(),
    val seasons: List<SeasonInfo> = emptyList(),
    val files: List<FileInfo> = emptyList(),
    val next: EpisodeCard? = null,
    val inWatchlist: Boolean = false,
    val actions: ItemActions = ItemActions(),
    val tmdbId: Long? = null,
    override val watched: Boolean = false,
) : CardFields

@Serializable
data class CastMember(
    val name: String,
    val character: String? = null,
    /** Server-relative photo path (`/api/images/cast/<name>`), `""` when none. Needs the Bearer header. */
    val photo: String = "",
    /** TMDB person id for `GET /api/people/{id}`; null when unknown (and on older servers). */
    val id: Long? = null,
)

/** `GET /api/people/{id}`: where the person's own page is (IMDb, else TMDB). */
@Serializable
data class PersonLink(val url: String)

@Serializable
data class ItemActions(
    val play: Boolean = false,
    val toServer: Boolean = false,
    val toDevice: Boolean = false,
    val watchNow: Boolean = false,
)

@Serializable
data class SeasonInfo(
    val id: Long,
    val number: Int = 0,
    val title: String = "",
    val episodes: List<EpisodeCard> = emptyList(),
)

/** An episode inside [SeasonInfo] or [ItemDetail.next]. Has no file ids; fetch the episode detail to play. */
@Serializable
data class EpisodeCard(
    override val id: Long,
    override val kind: String = Kind.EPISODE,
    override val title: String = "",
    override val subtitle: String = "",
    override val year: Int? = null,
    override val poster: String = "",
    override val backdrop: String = "",
    override val logo: String = "",
    override val progress: Double = 0.0,
    override val badges: List<String> = emptyList(),
    override val seriesId: Long? = null,
    val seasonNo: Int = 0,
    val episodeNo: Int = 0,
    val overview: String? = null,
    val durationMs: Long? = null,
    override val watched: Boolean = false,
    override val thumb: String = "",
) : CardFields

/** A physical file of a movie or episode. [id] is a file id for `/api/play/{fileId}`. */
@Serializable
data class FileInfo(
    val id: Long,
    val name: String = "",
    val size: Long = 0,
    val durationMs: Long? = null,
    val resolution: String? = null,
    val audio: List<AudioTrack> = emptyList(),
    val subs: List<SubTrack> = emptyList(),
)

@Serializable
data class AudioTrack(
    /** ffprobe stream index; pass as `audioIndex` to `/api/play`. */
    val index: Int,
    val codec: String = "",
    /** ISO 639-2 code, `""` or `"und"` when unknown. */
    val lang: String = "",
    val title: String = "",
    val channels: Int = 0,
    @SerialName("default") val isDefault: Boolean = false,
    /** A voice-over file beside the video (index 2000+); [src] identifies it for `/api/play`. */
    val external: Boolean = false,
    val src: String = "",
    val studio: String = "",
    /** `cleaned` for a voice-over with the original voices taken out («Очищено»), else empty. */
    val kind: String = "",
    /** `subtraction` or `ml`, for a cleaned track. */
    val method: String = "",
    /** The index of the track a cleaned one was made from. */
    val cleanedFrom: Int? = null,
) {
    val isCleaned: Boolean get() = kind == KIND_CLEANED

    companion object {
        const val KIND_CLEANED = "cleaned"

        /** External and cleaned tracks are numbered from here. */
        const val EXTERNAL_BASE = 2000
    }
}

/** A track as `PUT /api/items/{id}/track-prefs` remembers it: by language and title, not by its place in one file. */
@Serializable
data class TrackChoice(
    val lang: String,
    val title: String,
    /** `cleaned` for the voice's cleaned version; absent: the track itself. */
    val kind: String? = null,
)

/** Body of `PUT /api/items/{id}/track-prefs` for a voice. */
@Serializable
internal data class RememberAudioRequest(val audio: TrackChoice)

fun AudioTrack.asChoice() = TrackChoice(lang, title, AudioTrack.KIND_CLEANED.takeIf { isCleaned })

fun SubTrack.asChoice() = TrackChoice(lang, title)

/** Body of `PUT /api/items/{id}/track-prefs` for subtitles. */
@Serializable
internal data class RememberSubtitleRequest(val subtitle: TrackChoice)

/** Body of `PUT /api/items/{id}/track-prefs` for subtitles turned off. */
@Serializable
internal data class RememberSubtitleOffRequest(val subtitleOff: Boolean)

/** What the profile chose in the episodes of a series. */
@Serializable
data class SeriesTracks(
    val audio: TrackChoice? = null,
    val subtitle: TrackChoice? = null,
    val subtitlesOff: Boolean = false,
)

/** `GET /api/items/{id}/track-prefs`: what the player needs before it starts an item. */
@Serializable
data class TrackPrefs(
    val prefs: PlaybackPrefs,
    val series: SeriesTracks? = null,
)

@Serializable
data class SubTrack(
    /** Stream index; external sidecar files use 1000+. */
    val index: Int,
    val codec: String = "",
    val lang: String = "",
    val title: String = "",
    val forced: Boolean = false,
    @SerialName("default") val isDefault: Boolean = false,
    val external: Boolean = false,
    val burnIn: Boolean = false,
    /** Server-relative WebVTT URL; absent for image subtitles. Needs the Bearer header. */
    val url: String? = null,
)

/** `GET /api/items/{id}/trailers`: TMDB YouTube trailers and teasers, best first. Empty when there are none. */
@Serializable
data class TrailerList(val trailers: List<Trailer> = emptyList())

@Serializable
data class Trailer(
    val name: String = "",
    val site: String = "",
    /** The YouTube video id. */
    val key: String = "",
    /** `Trailer` or `Teaser`. */
    val type: String = "",
    val lang: String = "",
    val official: Boolean = false,
    /** `https://www.youtube.com/watch?v=<key>`. */
    val url: String = "",
    /**
     * `/api/trailers/<key>/play` when the server can fetch trailers and play them in the app's own
     * player; empty on older servers or with trailers off (then the app opens [url] outside).
     */
    val play: String = "",
) {
    /** The server plays this trailer itself ([play] is set). */
    val playsInApp: Boolean get() = play.isNotBlank()

    /** The page to open when the YouTube app is missing. */
    val webUrl: String get() = url.ifEmpty { "https://www.youtube.com/watch?v=$key" }

    /** The YouTube app's own link. */
    val appUrl: String get() = "vnd.youtube:$key"
}

/** `POST /api/trailers/{key}/play`: the server's cached MP4 of a trailer, ready to play. */
@Serializable
data class TrailerPlay(
    /** Server path (or absolute URL) of the MP4, signed with `mk`: plays without extra headers. */
    val url: String,
    val durationMs: Long = 0,
)
