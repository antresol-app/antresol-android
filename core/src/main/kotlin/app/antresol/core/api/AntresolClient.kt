package app.antresol.core.api

import app.antresol.core.model.About
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.AddonOwnAnswer
import app.antresol.core.model.AddonOwnBody
import app.antresol.core.model.AddonRef
import app.antresol.core.model.AdoptBody
import app.antresol.core.model.AdoptTitleBody
import app.antresol.core.model.AlbumDetail
import app.antresol.core.model.AppInfo
import app.antresol.core.model.ArtistDetail
import app.antresol.core.model.AutoSkipRequest
import app.antresol.core.model.CatalogOpenRequest
import app.antresol.core.model.CatalogOpened
import app.antresol.core.model.CatalogOptions
import app.antresol.core.model.CatalogPage
import app.antresol.core.model.BookDetail
import app.antresol.core.model.Card
import app.antresol.core.model.CardCall
import app.antresol.core.model.ChannelEpg
import app.antresol.core.model.ChannelGuide
import app.antresol.core.model.ChannelList
import app.antresol.core.model.ChannelPrefs
import app.antresol.core.model.ComicPages
import app.antresol.core.model.DeclineBody
import app.antresol.core.model.DeviceHistoryRequest
import app.antresol.core.model.DeviceHistoryResult
import app.antresol.core.model.DeviceInfo
import app.antresol.core.model.DevicePlatformRequest
import app.antresol.core.model.DeviceSessions
import app.antresol.core.model.EpisodeGuideResponse
import app.antresol.core.model.ErrorBody
import app.antresol.core.model.FamilyMember
import app.antresol.core.model.FamilyResponse
import app.antresol.core.model.GenresResponse
import app.antresol.core.model.Health
import app.antresol.core.model.HlsStatus
import app.antresol.core.model.HomeResponse
import app.antresol.core.model.InputInfo
import app.antresol.core.model.InputPlay
import app.antresol.core.model.InputProgressBody
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.KidAsk
import app.antresol.core.model.KidCandidate
import app.antresol.core.model.KidRequest
import app.antresol.core.model.LastChannelRequest
import app.antresol.core.model.Lyrics
import app.antresol.core.model.ManagedAccount
import app.antresol.core.model.ManagedAccounts
import app.antresol.core.model.ManagedCreateRequest
import app.antresol.core.model.Me
import app.antresol.core.model.MediaKey
import app.antresol.core.model.Offer
import app.antresol.core.model.OffersRequest
import app.antresol.core.model.OffersResponse
import app.antresol.core.model.Page
import app.antresol.core.model.PairApproveRequest
import app.antresol.core.model.PairApproved
import app.antresol.core.model.PairCodeRequest
import app.antresol.core.model.PairLookup
import app.antresol.core.model.PairPoll
import app.antresol.core.model.PairPollBody
import app.antresol.core.model.PairPollRequest
import app.antresol.core.model.PairStart
import app.antresol.core.model.PairStartRequest
import app.antresol.core.model.PendingOffer
import app.antresol.core.model.PlayRecord
import app.antresol.core.model.PlayRequest
import app.antresol.core.model.PlayResponse
import app.antresol.core.model.PlaybackPrefs
import app.antresol.core.model.Playlist
import app.antresol.core.model.PlaylistCreate
import app.antresol.core.model.PlaylistDetail
import app.antresol.core.model.PlaylistList
import app.antresol.core.model.PlaylistPatch
import app.antresol.core.model.Profile
import app.antresol.core.model.ProfileMember
import app.antresol.core.model.Progress
import app.antresol.core.model.ProgressUpdate
import app.antresol.core.model.Quality
import app.antresol.core.model.QualityInfo
import app.antresol.core.model.RememberAudioRequest
import app.antresol.core.model.RequestCount
import app.antresol.core.model.RunRequest
import app.antresol.core.model.RunResult
import app.antresol.core.model.ScreenTime
import app.antresol.core.model.SearchResults
import app.antresol.core.model.SendBody
import app.antresol.core.model.SendResult
import app.antresol.core.model.SendTarget
import app.antresol.core.model.SendTargets
import app.antresol.core.model.SetupStatus
import app.antresol.core.model.ShelvesResponse
import app.antresol.core.model.ShuffleSource
import app.antresol.core.model.StepRequest
import app.antresol.core.model.TitleInfo
import app.antresol.core.model.TokenRequest
import app.antresol.core.model.TokenResponse
import app.antresol.core.model.Track
import app.antresol.core.model.TrackChoice
import app.antresol.core.model.TrackPrefs
import app.antresol.core.model.PersonLink
import app.antresol.core.model.RememberSubtitleRequest
import app.antresol.core.model.RememberSubtitleOffRequest
import app.antresol.core.model.TrackList
import app.antresol.core.model.TrailerList
import app.antresol.core.model.TrailerPlay
import app.antresol.core.model.TvSignInAnswer
import app.antresol.core.model.UiLanguage
import app.antresol.core.model.UiLanguageRequest
import app.antresol.core.model.WatchedRequest
import app.antresol.core.model.WayCancelRequest
import app.antresol.core.model.WayProgressBody
import app.antresol.core.model.WaySearchResults
import app.antresol.core.model.WayStateResponse
import app.antresol.core.model.WayStep
import app.antresol.core.cache.CachePolicy
import app.antresol.core.cache.JsonCache
import app.antresol.core.playback.DataSaver
import app.antresol.core.playback.SubtitlePart
import app.antresol.core.session.TvSignInMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Client for the native `/api` of an Antresol server (spec: docs/API.md).
 *
 * One instance talks to one server. Set [token] after sign-in (the [signIn] call does it for you);
 * every request then carries `Authorization: Bearer`, plus `Accept-Language` from [language].
 * [httpClient] carries the same headers for this server only and can be shared with Coil and ExoPlayer.
 *
 * Every call throws [ApiException] for non-2xx answers and [java.io.IOException] for network errors.
 * A 401 on an authenticated call also invokes [onUnauthorized] so apps can return to the profile picker.
 *
 * [dataSaver] says whether «Экономия трафика» (see [DataSaver]) is on for this device; it is read at every
 * request that carries a video quality or a height cap, so a switch needs no new client.
 *
 * [cache]: the main screens' answers ([CachePolicy]) are kept there for the profile of the token that asked
 * ([cacheOwner]: null keeps nothing), and [cached] reads a screen from it; this device's writes forget the answers they
 * can change ([CachePolicy.change]) when they went through or may have (not without a network, not when refused with a 4xx).
 */
class AntresolClient(
    baseUrl: String,
    httpClient: OkHttpClient = defaultHttpClient(),
    language: () -> String = { ServerLanguage.EN },
    @Volatile var token: String? = null,
    private val onUnauthorized: (failedToken: String) -> Unit = {},
    private val dataSaver: () -> Boolean = { false },
    private val cache: JsonCache? = null,
    private val cacheOwner: (token: String) -> String? = { null },
) {
    val urls = MediaUrls(baseUrl)
    val baseUrl: String get() = urls.baseUrl

    private val baseHttpClient = httpClient
    private val language = language

    val httpClient: OkHttpClient = httpClient.newBuilder()
        .addInterceptor(AntresolHeadersInterceptor({ urls.baseUrl }, { token }, language))
        .build()

    /** For calls the server may take long to answer (a trailer's first fetch, an addon that asks elsewhere). */
    private val slowHttpClient: OkHttpClient by lazy {
        // From this client's [httpClient], not the constructor's: these calls say who and in which language they ask too.
        this.httpClient.newBuilder().readTimeout(SLOW_READ_TIMEOUT_SEC, TimeUnit.SECONDS).build()
    }

    /** «Экономия трафика» is on for this device now: video is asked for at 480p (see [DataSaver]). */
    val dataSaverOn: Boolean get() = dataSaver()

    /** The language the app asks the server for now (`Accept-Language`, and `?lang=` of the event stream). */
    val serverLanguage: String get() = language()

    /**
     * The event stream's `401` for the token it sent: reported like the one of any call, so the app's usual
     * path ([onUnauthorized]) decides whether the session is over.
     */
    internal fun reportUnauthorized(failedToken: String) = onUnauthorized(failedToken)

    /** Media key for `?mk=` URLs, refreshed automatically and bound to the current [token]. */
    val mediaKeys = MediaKeyCache(fetch = ::mediaKey, token = { token })

    /**
     * A client for the same server that keeps sending [token] even after this client's token changes
     * (profile switch, change server). Used for final writes such as the last progress save, which can
     * run after the profile was switched. Its 401s are reported here with the pinned token.
     */
    fun pinned(token: String? = this.token): AntresolClient =
        AntresolClient(baseUrl, baseHttpClient, language, token, onUnauthorized, dataSaver, cache, cacheOwner)

    /**
     * What [block] gives when every call in it is answered from the cache, without the network: the screen as it was
     * last read by this profile. Null when something it asks was never kept (or not for this profile and language), when
     * a call in it is not kept at all, and without a cache.
     */
    suspend fun <T> cached(block: suspend () -> T): T? {
        if (cache == null) return null
        return try {
            withContext(CacheOnly()) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Not kept ([NotCachedException]), or kept in a shape this version no longer reads.
            null
        }
    }

    // region Auth and profiles

    suspend fun health(): Health = get("api/health")

    /** `GET /api/about`: the client protocol levels and the Android apps' latest release ([About]). */
    suspend fun about(): About = get("api/about")

    suspend fun setup(): SetupStatus = get("api/setup")

    suspend fun profiles(): List<Profile> = get("api/profiles")

    /**
     * The adult members of the «Семья» profile [familyId], for its «a member's password» sign-in. 404 when it is not a
     * «Семья» (or on a server without the call).
     */
    suspend fun familyMembers(familyId: Long): List<ProfileMember> = get("api/profiles/$familyId/members")

    /**
     * «Вход на ТВ», `GET /api/auth/tv-signin` (no auth). Only a 404 proves a server from before the setting ([TvSignInMode.Legacy]);
     * null when the server did not say (any other failure).
     */
    internal suspend fun tvSignInModeOrNull(): TvSignInMode? = try {
        if (get<TvSignInAnswer>("api/auth/tv-signin").tvRememberProfiles) TvSignInMode.Remember else TvSignInMode.Ask
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        if (e.isNotFound) TvSignInMode.Legacy else null
    } catch (_: Exception) {
        null // no network, or an answer that is not the setting's
    }

    /**
     * Exchanges a profile (and password) for a device token, and starts using it. With [memberId] the «Семья» [userId]
     * is opened with that member's own [password].
     */
    suspend fun signIn(userId: Long, password: String?, device: DeviceInfo, memberId: Long? = null): TokenResponse {
        val body = TokenRequest(userId = userId, password = password?.takeIf { it.isNotEmpty() }, device = device, memberId = memberId)
        val response: TokenResponse = post("api/auth/token", jsonBody(body), reportUnauthorized = false)
        token = response.token
        return response
    }

    suspend fun me(): Me = get("api/me")

    /** Revokes the current token on the server and forgets it locally. */
    suspend fun logout() {
        try {
            sendNoContent("POST", url("api/logout"), null)
        } finally {
            token = null
            mediaKeys.invalidate()
        }
    }

    suspend fun mediaKey(): MediaKey = post("api/auth/media-key", null)

    /**
     * `PATCH /api/me/device {"platform"}`: tells the server what this token's app runs on (the sign-in says
     * it itself; this is for a token signed in before the app did). True when the server took it; a server
     * without the call (404 or 405) answers false, silently. Any other failure throws.
     */
    suspend fun reportPlatform(platform: String): Boolean {
        try {
            sendNoContent("PATCH", url("api/me/device"), jsonBody(DevicePlatformRequest(platform)))
            return true
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405) return false
            throw e
        }
    }

    suspend fun devices(): DeviceSessions = get("api/me/devices")

    suspend fun revokeDevice(sessionId: Long) = delete("api/me/devices/$sessionId")

    // «Отдельная история на этом устройстве». A kid profile gets 403 on the writes (its switch is an
    // administrator's); the list it may read.

    /** `GET /api/me/managed`: the profile's separate histories. */
    suspend fun managedAccounts(): ManagedAccounts = get("api/me/managed")

    /** `POST /api/me/managed`: a new separate history; 400 for an empty name, 409 when there are too many. */
    suspend fun createManagedAccount(name: String): ManagedAccount =
        post("api/me/managed", jsonBody(ManagedCreateRequest(name)))

    /** `PUT /api/me/devices/current/history`: switches this device's history (see [DeviceHistoryRequest]). */
    suspend fun setDeviceHistory(request: DeviceHistoryRequest): DeviceHistoryResult =
        send("PUT", url("api/me/devices/current/history"), jsonBody(request))

    // endregion

    // region QR sign-in (TV pairing)

    /**
     * TV, no auth: opens a pairing request, bound to the profile [userId] when given (400 when it is gone). 429 (with
     * `Retry-After`) when this address already has 3 open.
     */
    suspend fun pairStart(device: DeviceInfo, userId: Long? = null): PairStart =
        post("api/auth/pair/start", jsonBody(PairStartRequest(device, userId)), reportUnauthorized = false)

    /** TV, no auth: one poll. 410 is an answer here (denied / expired), not an error. */
    suspend fun pairPoll(secret: String): PairPoll {
        val request = buildRequest("POST", url("api/auth/pair/poll"), jsonBody(PairPollRequest(secret)))
        val response = httpClient.newCall(request).awaitRaw()
        val body = runCatching { json.decodeFromString(PairPollBody.serializer(), response.body) }.getOrNull()
        return when {
            response.status == 200 && body?.status == "approved" && body.token != null && body.user != null ->
                PairPoll.Approved(body.token, body.user)
            response.status == 200 && body?.status == "pending" -> PairPoll.Pending(body.interval)
            response.status == 410 && body?.status == "denied" -> PairPoll.Denied(body.error)
            response.status == 410 -> PairPoll.Expired(body?.error)
            response.status == 429 -> PairPoll.Throttled(response.headers["Retry-After"]?.trim()?.toLongOrNull() ?: 30)
            response.status == 200 -> throw ApiException(status = 200, message = "Unexpected pairing answer")
            else -> throw errorFrom(response)
        }
    }

    /** Signed in: what asks to sign in with [code] (any case, spaces and dashes ignored). 404 = unknown or used. */
    suspend fun pairLookup(code: String): PairLookup = post("api/auth/pair/lookup", jsonBody(PairCodeRequest(code)))

    /** Signed in: lets the TV in as [userId] (0 = this profile; another profile only for admins). */
    suspend fun pairApprove(code: String, userId: Long = 0): PairApproved =
        post("api/auth/pair/approve", jsonBody(PairApproveRequest(code, userId)))

    /** Signed in: refuses the request; the TV shows "declined". */
    suspend fun pairDeny(code: String) = sendNoContent("POST", url("api/auth/pair/deny"), jsonBody(PairCodeRequest(code)))

    // endregion

    // region Library

    /**
     * `GET /api/home`. With [online] (the TV's Home) it also asks for what is watched outside the library: the addons'
     * «Продолжить» (`addons=1`, with the Family's online places on the Family profile) and the online part of «Семья
     * смотрит» (`family=1`), and keeps those cards ([HomeResponse.openable]). Left out, it is the library's Home.
     * Only the cards an app can open, each once: every screen built on Home relies on it.
     */
    suspend fun home(online: Boolean = false): HomeResponse = if (online) {
        get<HomeResponse>("api/home") {
            addQueryParameter("addons", "1")
            addQueryParameter("family", "1")
        }.openable(online = true)
    } else {
        get<HomeResponse>("api/home").openable()
    }

    /** Movies and series. [kind] is `movie`, `series` or null for both; [sort] `recent`, `title` or `year`. */
    suspend fun items(kind: String? = null, sort: String? = null, limit: Int = PAGE_SIZE, offset: Int = 0): Page<Card> =
        get("api/items") {
            addOptional("kind", kind)
            addOptional("sort", sort)
            addQueryParameter("limit", limit.toString())
            addQueryParameter("offset", offset.toString())
        }

    suspend fun item(id: Long): ItemDetail = get("api/items/$id")

    /**
     * YouTube trailers and teasers of a movie or series (a season or episode answers with its
     * series'), best first. The server answers an empty list when it has none.
     */
    suspend fun trailers(id: Long): TrailerList = get("api/items/$id/trailers")

    /**
     * `POST` a trailer's [app.antresol.core.model.Trailer.play] path: the server fetches the trailer
     * into its cache and answers where to play it. 503 with `Retry-After` while it is busy or still
     * fetching (it holds the request for up to 15 s first), 502 when the fetch failed, 404 for a key it never listed.
     * [app.antresol.core.playback.TrailerPlayback.open] adds the retries.
     */
    suspend fun trailerPlay(play: String): TrailerPlay {
        val url = requireNotNull(urls.resolve(play)) { "Empty trailer play path" }.toHttpUrl()
        return decodeOffMain(execute(buildRequest("POST", url, null), http = slowHttpClient).body, serializer())
    }

    suspend fun search(query: String): SearchResults = get("api/search") { addQueryParameter("q", query) }

    /**
     * Every episode of a title by its TMDB id ([kind] `series` or `movie`), server 0.5.0+. Older
     * servers answer 404/405; 404 also when the age filter hides the title.
     * [app.antresol.core.library.EpisodeGuide.fetch] turns every failure into "no guide".
     */
    suspend fun episodeGuide(kind: String, tmdbId: Long): EpisodeGuideResponse = get("api/tracking/$kind/$tmdbId/episodes")

    // endregion

    // region Progress, watched, watchlist

    suspend fun progress(itemId: Long): Progress = get("api/progress/$itemId")

    suspend fun saveProgress(itemId: Long, update: ProgressUpdate) =
        sendNoContent("PUT", url("api/progress/$itemId"), jsonBody(update))

    /** `GET /api/items/{id}/family`: the other profiles' places in [itemId] (most recent first; none for a kid). */
    suspend fun family(itemId: Long): List<FamilyMember> = get<FamilyResponse>("api/items/$itemId/family").members

    /**
     * `POST /api/progress/{itemId}/adopt`: [userId]'s unfinished position in [itemId] becomes this profile's own; answers this
     * profile's new progress. 404 when they are not in this profile's family view or have no unfinished position there.
     */
    suspend fun adoptProgress(itemId: Long, userId: Long): Progress = post("api/progress/$itemId/adopt", jsonBody(AdoptBody(userId)))

    /**
     * `GET /api/title/{kind}/{tmdbId}/family`: where the other profiles stopped in a movie or show the library does not have
     * (the addons that play it know): each place has `itemId` 0 and the [FamilyMember.addonId] that has it. An older core
     * (404, 405), a title over the profile's limit (404) and a kid (none are listed) answer an empty list.
     */
    suspend fun titleFamily(kind: String, tmdbId: Long): List<FamilyMember> = try {
        get<FamilyResponse>(titlePath(kind, tmdbId, "family")).members
    } catch (e: ApiException) {
        if (e.status == 400 || e.status == 404 || e.status == 405) emptyList() else throw e
    }

    /**
     * `POST /api/title/{kind}/{tmdbId}/adopt {userId, addonId}`: [userId]'s unfinished place in the title of addon [addonId]
     * becomes this profile's own (the addon copies its record, theirs is never written). 404 when they have no place to
     * continue from, 409 with the addon's own words when it refuses, 502 when it does not answer.
     */
    suspend fun adoptTitle(kind: String, tmdbId: Long, userId: Long, addonId: String) =
        sendNoContent("POST", url(titlePath(kind, tmdbId, "adopt")), jsonBody(AdoptTitleBody(userId, addonId)))

    /**
     * `POST /api/title/{kind}/{tmdbId}/offers`: the ways the addons can play a title on this device, best first (nobody for
     * a kid). Asking changes nothing on the server. An older core answers 404 or 405.
     */
    suspend fun titleOffers(kind: String, tmdbId: Long, request: OffersRequest): OffersResponse =
        send("POST", url(titlePath(kind, tmdbId, "offers")), jsonBody(request))

    /** The core's path of a movie or show by its TMDB id; anything else never becomes a path. */
    private fun titlePath(kind: String, tmdbId: Long, rest: String): String {
        require((kind == "movie" || kind == "series") && tmdbId > 0) { "not a title: $kind $tmdbId" }
        return "api/title/$kind/$tmdbId/$rest"
    }

    /**
     * `POST /api/progress/{itemId}/own`: what a Family wrote over this profile's own place in [itemId] (a series or season: in
     * the whole series) goes back to it. Answers like [progress]; 404 when there is no mark.
     */
    suspend fun restoreOwnMark(itemId: Long): Progress = post("api/progress/$itemId/own", null)

    suspend fun setWatched(itemId: Long, watched: Boolean) =
        sendNoContent("POST", url("api/items/$itemId/watched"), jsonBody(WatchedRequest(watched)))

    suspend fun addToWatchlist(itemId: Long) = sendNoContent("POST", url("api/watchlist/$itemId"), null)

    suspend fun removeFromWatchlist(itemId: Long) = delete("api/watchlist/$itemId")

    // endregion

    // region Video playback

    /**
     * Asks how to play a **file** id. Throws [ApiException] with status 429 when the profile has 2 HLS sessions.
     * With [dataSaverOn] the quality sent is 480p and the caps carry the saver's height and bitrate ([DataSaver.request]).
     */
    suspend fun play(fileId: Long, request: PlayRequest): PlayResponse =
        post("api/play/$fileId", jsonBody(DataSaver.request(request, dataSaver())))

    suspend fun hlsKeepalive(session: String): HlsStatus = send("PUT", url("api/hls/$session"), null)

    suspend fun hlsStop(session: String) = delete("api/hls/$session")

    /**
     * Downloads file [fileId] (`/api/stream/{fileId}`, Bearer header) into [target], blocking an
     * OkHttp thread while it copies. Errors are reported like any call (401 → [onUnauthorized],
     * the server's localized `error` in [ApiException]).
     */
    suspend fun download(fileId: Long, target: File) {
        val request = Request.Builder().url(urls.stream(fileId)).get().build()
        val sentToken = token
        val authorized = if (sentToken == null) request else request.newBuilder().header("Authorization", "Bearer $sentToken").build()
        val failure = httpClient.newCall(authorized).awaitStreamed { response ->
            val body = response.body ?: throw IOException("Empty response")
            target.outputStream().use { out -> body.byteStream().copyTo(out) }
        } ?: return
        val error = errorFrom(failure)
        if (error.isUnauthorized && sentToken != null) onUnauthorized(sentToken)
        throw error
    }

    /**
     * A subtitle track as the server has it now. An embedded track the server is still extracting
     * is answered with a 503 (no cue yet: [ApiException.retryAfterSec]) and then with the cues read
     * so far, marked partial; ask again after [SubtitlePart.retryAfterSec] (see [SubtitleFetch]).
     * [asksAgain]: the caller does that, so the request says so (`subs-partial`) and the server may
     * answer with the cues so far at once; otherwise it holds the request until the track is whole.
     */
    suspend fun subtitlePart(url: String, asksAgain: Boolean = true): SubtitlePart {
        // the server holds the answer up to ~25 s while it extracts: not under the 30 s of the usual client
        val request = Request.Builder().url(requireNotNull(urls.resolve(url))).get()
            .apply { if (asksAgain) header(CAPS_HEADER, CAPS_SUBS_PARTIAL) }
            .build()
        val response = execute(request, http = slowHttpClient)
        return SubtitlePart(
            text = response.body,
            partial = response.headers["X-Vault-Partial"] == "1",
            retryAfterSec = response.headers["Retry-After"]?.trim()?.toLongOrNull(),
        )
    }

    // endregion

    // region Music

    suspend fun musicHome(): ShelvesResponse = get<ShelvesResponse>("api/music/home").openable()

    suspend fun albums(
        sort: String? = null,
        genre: String? = null,
        artistId: Long? = null,
        starred: Boolean = false,
        limit: Int = PAGE_SIZE,
        offset: Int = 0,
    ): Page<Card> = get("api/music/albums") {
        addOptional("sort", sort)
        addOptional("genre", genre)
        addOptional("artist", artistId?.toString())
        if (starred) addQueryParameter("starred", "1")
        addQueryParameter("limit", limit.toString())
        addQueryParameter("offset", offset.toString())
    }

    suspend fun album(id: Long): AlbumDetail = get("api/music/albums/$id")

    suspend fun artists(starred: Boolean = false, limit: Int = PAGE_SIZE, offset: Int = 0): Page<Card> =
        get("api/music/artists") { paging(starred, limit, offset) }

    suspend fun artist(id: Long): ArtistDetail = get("api/music/artists/$id")

    suspend fun songs(starred: Boolean = false, limit: Int = PAGE_SIZE, offset: Int = 0): Page<Track> =
        get("api/music/songs") { paging(starred, limit, offset) }

    suspend fun track(id: Long): Track = get("api/music/tracks/$id")

    suspend fun genres(): GenresResponse = get("api/music/genres")

    suspend fun shuffle(source: ShuffleSource = ShuffleSource.All): TrackList = get("api/music/shuffle") {
        when (source) {
            ShuffleSource.All -> addQueryParameter("source", "all")
            is ShuffleSource.Genre -> addQueryParameter("source", "genre").addQueryParameter("genre", source.name)
            is ShuffleSource.Artist -> addQueryParameter("source", "artist").addQueryParameter("artist", source.artistId.toString())
        }
    }

    /** Lyrics of a track, or null when the server has none (404). */
    suspend fun lyrics(trackId: Long): Lyrics? = try {
        get("api/music/tracks/$trackId/lyrics")
    } catch (e: ApiException) {
        if (e.isNotFound) null else throw e
    }

    /** Records a play (scrobble). [at] is an optional RFC 3339 time for offline plays. */
    suspend fun recordPlay(trackId: Long, at: String? = null) =
        sendNoContent("POST", url("api/music/plays"), jsonBody(PlayRecord(trackId, at)))

    /** Favorites a track, album or artist. */
    suspend fun star(itemId: Long) = sendNoContent("POST", url("api/music/star/$itemId"), null)

    suspend fun unstar(itemId: Long) = delete("api/music/star/$itemId")

    suspend fun playlists(): PlaylistList = get("api/music/playlists")

    suspend fun playlist(id: Long): PlaylistDetail = get("api/music/playlists/$id")

    suspend fun createPlaylist(name: String, trackIds: List<Long>? = null): Playlist =
        post("api/music/playlists", jsonBody(PlaylistCreate(name, trackIds)))

    suspend fun updatePlaylist(id: Long, patch: PlaylistPatch): Playlist =
        send("PATCH", url("api/music/playlists/$id"), jsonBody(patch))

    suspend fun deletePlaylist(id: Long) = delete("api/music/playlists/$id")

    // endregion

    // region Books, audiobooks, comics

    suspend fun booksHome(): ShelvesResponse = get<ShelvesResponse>("api/books/home").openable()

    /** [kind] is required: `book`, `audiobook` or `comic`; [sort] `added`, `title` or `author`. */
    suspend fun books(kind: String, sort: String? = null, limit: Int = PAGE_SIZE, offset: Int = 0): Page<Card> =
        get("api/books") {
            addQueryParameter("kind", kind)
            addOptional("sort", sort)
            addQueryParameter("limit", limit.toString())
            addQueryParameter("offset", offset.toString())
        }

    suspend fun book(id: Long): BookDetail = get("api/books/$id")

    suspend fun comicPages(fileId: Long): ComicPages = get("api/comics/$fileId/pages")

    // endregion

    // region Live channels

    /** `GET /api/channels`: the channels this profile may watch (kid profiles get only theirs). */
    suspend fun channels(): ChannelList = get("api/channels")

    /** `GET /api/channels/{id}/guide`: the programme on air and the next [hours] of the channel. */
    suspend fun channelGuide(id: Long, hours: Int = 6): ChannelGuide =
        get("api/channels/$id/guide") { addQueryParameter("hours", hours.toString()) }

    /**
     * `GET /api/channels/epg`: every channel with the programmes overlapping `[from, from + hours)`.
     * [fromIso] is RFC 3339 (the server clamps it to now − 12 h … now + 47 h); null asks for now.
     */
    suspend fun channelEpg(fromIso: String?, hours: Int = 6): ChannelEpg =
        get("api/channels/epg") {
            addOptional("from", fromIso)
            addQueryParameter("hours", hours.coerceIn(1, 24).toString())
        }

    /** `GET /api/channels/prefs`: the profile's choices for its channel list (404 on an older server). */
    suspend fun channelPrefs(): ChannelPrefs = get("api/channels/prefs")

    /** `PUT /api/channels/prefs`: stores them; the answer is what was stored. */
    suspend fun setChannelPrefs(prefs: ChannelPrefs): ChannelPrefs = send("PUT", url("api/channels/prefs"), jsonBody(prefs))

    /** Marks a channel as a favourite of this profile (`PUT`), or not (`DELETE`); both idempotent. */
    suspend fun setChannelFavorite(id: Long, favorite: Boolean) =
        sendNoContent(if (favorite) "PUT" else "DELETE", url("api/channels/$id/favorite"), null)

    /**
     * `PUT /api/channels/last`: the channel just tuned in becomes the profile's «last channel». It is
     * a TV's last channel, not media progress: the server writes nothing else.
     */
    suspend fun setLastChannel(id: Long) =
        sendNoContent("PUT", url("api/channels/last"), jsonBody(LastChannelRequest(id)))

    /** `GET /api/me/ui-language`: the profile's interface language and the one the apps use. */
    suspend fun uiLanguage(): UiLanguage = get("api/me/ui-language")

    /** `PUT /api/me/ui-language`: "ru", "en", or "" for the profile's own language. Returns the new state. */
    suspend fun setUiLanguage(language: String): UiLanguage =
        send("PUT", url("api/me/ui-language"), jsonBody(UiLanguageRequest(language)))

    /** `GET /api/me/playback-prefs`: the profile's audio and subtitle languages. */
    suspend fun playbackPrefs(): PlaybackPrefs = get("api/me/playback-prefs")

    /** `GET /api/me/screen-time`: how much of today a kid profile has left. */
    suspend fun screenTime(): ScreenTime = get("api/me/screen-time")

    /** `GET /api/items/{id}/track-prefs`: the profile's defaults and what it chose in the item's series (404 on older servers). */
    suspend fun trackPrefs(itemId: Long): TrackPrefs = get("api/items/$itemId/track-prefs")

    /** Where the page of cast member [id] is; 403 for a kid, 404 on older servers. */
    suspend fun personUrl(id: Long): String = get<PersonLink>("api/people/$id").url

    /** `PUT /api/items/{id}/track-prefs`: subtitles chosen in an episode, or [subtitle] null for «off». */
    suspend fun rememberSubtitle(itemId: Long, subtitle: TrackChoice?) = sendNoContent(
        "PUT",
        url("api/items/$itemId/track-prefs"),
        if (subtitle != null) jsonBody(RememberSubtitleRequest(subtitle)) else jsonBody(RememberSubtitleOffRequest(true)),
    )

    /** `PUT /api/items/{id}/track-prefs`: a voice chosen in an episode, kept for its series (a movie keeps nothing). */
    suspend fun rememberAudio(itemId: Long, audio: TrackChoice) =
        sendNoContent("PUT", url("api/items/$itemId/track-prefs"), jsonBody(RememberAudioRequest(audio)))

    /** `PUT /api/me/playback-prefs/auto-skip`: changes only the kinds given; returns the profile's prefs. */
    suspend fun setAutoSkip(request: AutoSkipRequest): PlaybackPrefs =
        send("PUT", url("api/me/playback-prefs/auto-skip"), jsonBody(request))

    /**
     * Opens a channel's live stream and returns its playlist URL signed with a media key for the
     * player. The first request starts the channel's encoder: the server may hold it for a while or
     * answer 503 with `Retry-After` (see [app.antresol.core.channels.LiveStartPolicy]); any non-2xx
     * answer is thrown as [ApiException] with the server's message.
     */
    suspend fun openLiveChannel(id: Long, quality: String = Quality.AUTO): String {
        val url = urls.liveChannel(id, mediaKeys.get(LIVE_KEY_LIFETIME), DataSaver.quality(quality, dataSaver()))
        execute(buildRequest("GET", url.toHttpUrl(), null))
        return url
    }

    /**
     * `GET /api/channels/live/quality?q=`: the quality the server applies to our channels for the
     * choice [quality] (`applied`, and `remote` when the device is away from home).
     */
    suspend fun liveQuality(quality: String): QualityInfo =
        send("GET", urls.liveQuality(DataSaver.quality(quality, dataSaver())).toHttpUrl(), null)

    /**
     * The URL the player opens for an external channel's [url]: a provider URL as it is (the media
     * key never goes to another host), the server's hidden-address form (`/api/channels/live/ext/…`,
     * a 302 to the provider) made absolute and signed with the media key like other media URLs.
     */
    suspend fun externalStreamUrl(url: String): String {
        val absolute = requireNotNull(urls.resolve(url)) { "Empty stream url" }
        val parsed = absolute.toHttpUrlOrNull() ?: return absolute
        if (!parsed.isSameOrigin(urls.baseUrl.toHttpUrl())) return absolute
        return urls.withMediaKey(absolute, mediaKeys.get(LIVE_KEY_LIFETIME))
    }

    /**
     * The URL the player opens for an external channel's relay [path] (`stream.relay`, a path of
     * this server): absolute and without a media key. The relay's playlists link to relay paths
     * that carry none, so the player sends the app's Bearer with every request (same origin only).
     */
    fun relayStreamUrl(path: String): String = requireNotNull(urls.resolve(path)) { "Empty relay path" }

    /**
     * `POST /api/channels/opened`: «ТВ» opened, so the server refreshes the external sources marked
     * «при открытии» (when their last refresh is older than an hour). Writes nothing of the profile.
     */
    suspend fun channelsOpened() = sendNoContent("POST", url("api/channels/opened"), null)

    // endregion


    // region Addon ways (the `x/app` protocol, see docs/API.md)

    /** `GET /api/addons/web`: the addons open to this profile (a kid profile gets 403). */
    suspend fun addonsWeb(): List<AddonRef> = get("api/addons/web")

    /** `GET x/app` of an addon: what it offers the apps. 404 when it has no part for them. */
    suspend fun appInfo(addonId: String): AppInfo = send("GET", addonUrl(addonId, "app"), null)

    /**
     * `GET x/app/search?q=&kind=`: the titles and cards an addon finds; it may take long. [kind] narrows what is looked
     * for (`video`, `music`, `book,audiobook`); an addon that does not know it answers as without it.
     */
    suspend fun waySearch(addonId: String, query: String, kind: String? = null): WaySearchResults =
        sendSlow("GET", addonUrl(addonId, "app", "search") {
            addQueryParameter("q", query)
            if (kind != null) addQueryParameter("kind", kind)
        }, null)

    /** `POST x/app/step`: one step of a choice; it may take seconds (the addon looks for sources). */
    suspend fun wayStep(addonId: String, request: StepRequest): WayStep =
        sendSlow("POST", addonUrl(addonId, "app", "step"), jsonBody(request))

    /** `GET x/app/catalog?kind=`: the genres and sorts of an addon's catalogue. */
    suspend fun catalogOptions(addonId: String, kind: String): CatalogOptions =
        sendSlow("GET", addonUrl(addonId, "app", "catalog") { addQueryParameter("kind", kind) }, null)

    /** `GET x/app/catalog/items`: a page of an addon's catalogue; [cursor] is the one the page before gave. */
    suspend fun catalogItems(addonId: String, kind: String, genre: String?, sort: String?, cursor: String?): CatalogPage {
        val url = addonUrl(addonId, "app", "catalog", "items") {
            addQueryParameter("kind", kind)
            genre?.let { addQueryParameter("genre", it) }
            sort?.let { addQueryParameter("sort", it) }
            cursor?.let { addQueryParameter("cursor", it) }
        }
        return sendSlow("GET", url, null)
    }

    /** `POST x/app/catalog/open`: what a title of the catalogue opens. */
    suspend fun catalogOpen(addonId: String, kind: String, ref: String): CatalogOpened =
        sendSlow("POST", addonUrl(addonId, "app", "catalog", "open"), jsonBody(CatalogOpenRequest(kind, ref)))

    /** `POST x/app/run`: runs a way; the answer says what to do next ([RunResult]). */
    suspend fun wayRun(addonId: String, request: RunRequest): RunResult {
        // «Экономия трафика»: a way that picks its quality by the picture height gets the saver's cap
        val sent = if (dataSaver()) request.copy(maxHeight = DataSaver.maxHeight(request.maxHeight, on = true)) else request
        return sendSlow("POST", addonUrl(addonId, "app", "run"), jsonBody(sent))
    }

    /** `PUT x/app/progress`: the position of a stream an addon serves itself. */
    suspend fun wayProgress(addonId: String, body: WayProgressBody) =
        sendNoContent("PUT", addonUrl(addonId, "app", "progress"), jsonBody(body))

    /** `DELETE x/app/play/{session}`: closes the addon's session of a stream. */
    suspend fun wayStop(addonId: String, session: String) =
        sendNoContent("DELETE", addonUrl(addonId, "app", "play", session), null)

    /** `GET x/app/state`: the state of the addon's ways for a title ([season] for one season of a series). */
    suspend fun wayState(addonId: String, kind: String, tmdbId: Long, season: Int? = null): WayStateResponse =
        send(
            "GET",
            addonUrl(addonId, "app", "state") {
                addQueryParameter("kind", kind)
                addQueryParameter("tmdbId", tmdbId.toString())
                if (season != null) addQueryParameter("season", season.toString())
            },
            null,
        )

    /**
     * `GET x/app/own?kind=&tmdbId=`: this profile's own mark in an addon's title; null when the addon keeps no marks (404,
     * 405: no such route).
     */
    suspend fun addonOwn(addonId: String, kind: String, tmdbId: Long): AddonOwnAnswer? = try {
        send(
            "GET",
            addonUrl(addonId, "app", "own") {
                addQueryParameter("kind", kind)
                addQueryParameter("tmdbId", tmdbId.toString())
            },
            null,
        )
    } catch (e: ApiException) {
        if (e.status == 404 || e.status == 405) null else throw e
    }

    /**
     * `POST x/app/own {kind, tmdbId}` → 204: the rows of the title a Family wrote in the addon's history go back to this
     * profile's own place. 409 («Своего места здесь нет») when there is none: the server's words are the message.
     */
    suspend fun restoreAddonOwn(addonId: String, kind: String, tmdbId: Long) =
        sendNoContent("POST", addonUrl(addonId, "app", "own"), jsonBody(AddonOwnBody(kind, tmdbId)))

    /** `POST x/app/cancel`: stops what a way started (`done` says what to show). */
    suspend fun wayCancel(addonId: String, request: WayCancelRequest): RunResult =
        send("POST", addonUrl(addonId, "app", "cancel"), jsonBody(request))

    /** `POST x/app/step` of a search card: one step of its choice, from the card's ref or a row's. */
    suspend fun cardStep(addonId: String, call: CardCall): WayStep =
        sendSlow("POST", addonUrl(addonId, "app", "step"), jsonBody(call))

    /** `POST x/app/run` of a search card, with the final row's ref; `done` says what to show. */
    suspend fun cardRun(addonId: String, call: CardCall): RunResult =
        sendSlow("POST", addonUrl(addonId, "app", "run"), jsonBody(call))

    /** `GET x/app/state?ref=`: the state of the way of the card [ref]. */
    suspend fun cardState(addonId: String, ref: String): WayStateResponse =
        send("GET", addonUrl(addonId, "app", "state") { addQueryParameter("ref", ref) }, null)

    /** `POST x/app/cancel` of a search card, with the card's ref. */
    suspend fun cardCancel(addonId: String, call: CardCall): RunResult =
        send("POST", addonUrl(addonId, "app", "cancel"), jsonBody(call))

    /** `GET /api/play/input/{id}`: what the input is and where it starts; 404 when it is gone. */
    suspend fun inputInfo(id: String): InputInfo = send("GET", url(listOf("api", "play", "input", id)), null)

    /**
     * `POST /api/play/input/{id}`: how to play an input, as `/api/play` answers for a file. While the
     * server still prepares it, it answers 202 `{pending:true}`: [InputPlay.Pending], to ask again.
     * [app.antresol.core.ways.InputPlayback.open] adds the waiting.
     */
    suspend fun inputPlay(id: String, request: PlayRequest): InputPlay {
        val body = jsonBody(DataSaver.request(request, dataSaver()))
        val raw = execute(buildRequest("POST", url(listOf("api", "play", "input", id)), body), http = slowHttpClient)
        if (raw.status == 202) return InputPlay.Pending
        return InputPlay.Ready(decodeOffMain(raw.body, serializer<PlayResponse>()))
    }

    /** `PUT /api/play/input/{id}/progress`; [InputProgressBody.keepalive] marks the write of a closing player. */
    suspend fun inputProgress(id: String, body: InputProgressBody) =
        sendNoContent("PUT", url(listOf("api", "play", "input", id, "progress")), jsonBody(body))

    /** `GET /api/title/{kind}/{tmdbId}`: a movie or series by its TMDB id, in the library or not. */
    suspend fun title(kind: String, tmdbId: Long): TitleInfo = send("GET", url(listOf("api", "title", kind, tmdbId.toString())), null)

    // endregion

    // region Kid requests («Попросить», see the model in Requests.kt)

    /** `GET /api/requests/search?q=&kind=`: what a kid may ask for, of one [RequestSearchKind]; 403 for anyone else or while requests are closed. */
    suspend fun requestSearch(query: String, kind: String): List<KidCandidate> =
        send(
            "GET",
            url("api/requests/search") {
                addQueryParameter("q", query)
                addQueryParameter("kind", kind)
            },
            null,
        )

    /** `POST /api/requests`: the kid's request of the title, made if it has none (asking again returns it); 403 code `rating` above the age limit. */
    suspend fun askRequest(ask: KidAsk): KidRequest = post("api/requests", jsonBody(ask))

    /** `GET /api/requests/mine`: the profile's requests, newest first. */
    suspend fun myRequests(): List<KidRequest> = get("api/requests/mine")

    /** `GET /api/requests` (admins): the pending requests, then those answered in the last 30 days, each with who asked. */
    suspend fun allRequests(): List<KidRequest> = get("api/requests")

    /** `GET /api/requests/count` (admins): how many wait for an answer. */
    suspend fun requestCount(): RequestCount = get("api/requests/count")

    /** `POST /api/requests/{id}/approve` (admins): approved without a download (a download of the title approves it too). */
    suspend fun approveRequest(id: Long): KidRequest = send("POST", url(listOf("api", "requests", id.toString(), "approve")), null)

    /** `POST /api/requests/{id}/decline` (admins): [reason] is what the kid sees (may be empty); 409 when it was answered already. */
    suspend fun declineRequest(id: Long, reason: String): KidRequest =
        send("POST", url(listOf("api", "requests", id.toString(), "decline")), jsonBody(DeclineBody(reason)))

    // endregion

    // region Continue on TV (sendto)

    /**
     * `GET /api/sendto/pending`: this TV's offer, or null when there is none (204). A server without offers (404, 405)
     * has none either.
     */
    suspend fun pendingOffer(): Offer? {
        val response = try {
            execute(buildRequest("GET", url("api/sendto/pending"), null))
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405) return null
            throw e
        }
        if (response.status == 204 || response.body.isBlank()) return null
        return decodeOffMain(response.body, PendingOffer.serializer()).offer
    }

    /**
     * `POST /api/sendto/{id}/accept`: the TV's profile takes the place over. Refusals carry the server's text: 403 (this
     * profile may not play it), 409 (the addon refused), 404 (the offer is gone), 503 (the title service is down).
     */
    suspend fun acceptOffer(id: Long): AcceptedOffer =
        sendSlow("POST", url(listOf("api", "sendto", id.toString(), "accept")), null)

    /** `POST /api/sendto/{id}/decline`: «Не сейчас». */
    suspend fun declineOffer(id: Long) =
        sendNoContent("POST", url(listOf("api", "sendto", id.toString(), "decline")), null)

    /**
     * `GET /api/sendto/targets`: the TVs this profile may send to, as the server lists them (the last used first). A
     * server without offers (404, 405) has none.
     */
    suspend fun sendTargets(): List<SendTarget> = try {
        get<SendTargets>("api/sendto/targets").targets
    } catch (e: ApiException) {
        if (e.status == 404 || e.status == 405) emptyList() else throw e
    }

    /**
     * `POST /api/sendto`: sends a place to a TV. Refusals carry the server's text: 403 (the TV's profile may not play
     * it: «На «Проектор» нельзя: …»), 404 (the TV is gone), 503 (the title service is down).
     */
    suspend fun sendOffer(body: SendBody): SendResult = post("api/sendto", jsonBody(body))

    // endregion

    // region Plumbing

    private fun url(path: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        "${urls.baseUrl}/$path".toHttpUrl().newBuilder().apply(query).build()

    private fun url(segments: List<String>, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl {
        val builder = urls.baseUrl.toHttpUrl().newBuilder()
        segments.forEach { builder.addPathSegment(it) }
        return builder.apply(query).build()
    }

    /** `/api/addons/{addonId}/x/<segments>`: [addonId] is the server's own text, so it is encoded as a segment. */
    private fun addonUrl(addonId: String, vararg segments: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        url(listOf("api", "addons", addonId, "x") + segments, query)

    private suspend inline fun <reified T> sendSlow(method: String, url: HttpUrl, body: RequestBody?): T =
        decodeOffMain(execute(buildRequest(method, url, body), http = slowHttpClient).body, serializer())

    private suspend inline fun <reified T> get(path: String, noinline query: HttpUrl.Builder.() -> Unit = {}): T =
        send("GET", url(path, query), null)

    private suspend inline fun <reified T> post(path: String, body: RequestBody?, reportUnauthorized: Boolean = true): T =
        decodeOffMain(execute(buildRequest("POST", url(path), body), reportUnauthorized).body, serializer())

    private suspend inline fun <reified T> send(method: String, url: HttpUrl, body: RequestBody?): T =
        decodeOffMain(execute(buildRequest(method, url, body)).body, serializer())

    private suspend fun delete(path: String) = sendNoContent("DELETE", url(path), null)

    private suspend fun sendNoContent(method: String, url: HttpUrl, body: RequestBody?) {
        execute(buildRequest(method, url, body))
    }

    private inline fun <reified T> jsonBody(value: T): RequestBody = json.encodeToString(value).toRequestBody(JSON)

    private fun buildRequest(method: String, url: HttpUrl, body: RequestBody?): Request {
        // OkHttp needs a body for POST/PUT/PATCH; the server accepts an empty one without Content-Type.
        val effectiveBody = body ?: if (method == "GET" || method == "DELETE") null else EMPTY_BODY
        return Request.Builder().url(url).method(method, effectiveBody).build()
    }

    private suspend fun execute(
        request: Request,
        reportUnauthorized: Boolean = true,
        http: OkHttpClient = httpClient,
    ): RawResponse {
        // Send the token read now, so a 401 is reported for the token that actually failed.
        // Never hand the token to another host (a server-supplied absolute URL, e.g. a subtitle).
        val sentToken = token?.takeIf { request.url.isSameOrigin(urls.baseUrl.toHttpUrl()) }
        val owner = if (cache != null && sentToken != null) cacheOwner(sentToken) else null
        val path = if (owner != null) relativePath(request.url) else null
        val key = if (path != null && request.method == "GET" && CachePolicy.cacheable(path)) {
            CachePolicy.key(path, request.url.encodedQuery, language())
        } else {
            null
        }
        if (currentCoroutineContext()[CacheOnly] != null) {
            val body = if (owner != null && key != null) cache?.read(owner, key) else null
            return RawResponse(200, Headers.headersOf(), body ?: throw NotCachedException())
        }
        val change = if (owner != null && path != null) CachePolicy.change(request.method, path) else null
        // Taken before the request: an answer is not kept when a write that could change it went out meanwhile.
        val stamp = if (owner != null && key != null) cache?.stamp(owner) else null
        val authorized = if (sentToken == null) request else request.newBuilder().header("Authorization", "Bearer $sentToken").build()
        val response = try {
            http.newCall(authorized).awaitRaw()
        } catch (e: CancellationException) {
            // The write may have reached the server.
            if (owner != null && change != null) withContext(NonCancellable) { forget(owner, change) }
            throw e
        }
        // No network (an IOException above): nothing changed on the server; a retried write forgets when it goes through.
        if (response.status in 200..299) {
            if (owner != null && change != null) withContext(NonCancellable) { forget(owner, change) }
            // A profile signed out meanwhile keeps nothing ([JsonCache.removeOwner] also refuses the stamp).
            if (owner != null && key != null && stamp != null && sentToken != null && cacheOwner(sentToken) == owner) keep(owner, key, response.body, stamp)
            return response
        }
        // Refused (4xx): nothing changed; a 5xx may have written part of it.
        if (owner != null && change != null && response.status !in 400..499) withContext(NonCancellable) { forget(owner, change) }
        val error = errorFrom(response)
        if (error.isUnauthorized && reportUnauthorized && sentToken != null) onUnauthorized(sentToken)
        throw error
    }

    /** Keeps a screen's answer; the cache never fails a call. */
    private suspend fun keep(owner: String, key: String, body: String, stamp: JsonCache.Stamp) {
        try {
            cache?.write(owner, key, body, stamp)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A full disk or a removed folder: the answer is simply not kept.
        }
    }

    /** Forgets what a write of this device ([change]) made stale; never fails. */
    private suspend fun forget(owner: String, change: CachePolicy.Change) {
        try {
            cache?.invalidate(owner, change)
        } catch (_: Exception) {
            // The folder is in the app's cache: the system may have removed it already.
        }
    }

    /** [url]'s path under this server's address (`api/items/12`), or null for another origin or path. */
    private fun relativePath(url: HttpUrl): String? {
        val base = urls.baseUrl.toHttpUrl()
        if (!url.isSameOrigin(base)) return null
        val prefix = base.encodedPath.trimEnd('/') + "/"
        val path = url.encodedPath
        return if (path.startsWith(prefix)) path.removePrefix(prefix) else null
    }

    private fun errorFrom(response: RawResponse): ApiException {
        val body = runCatching { json.decodeFromString<ErrorBody>(response.body) }.getOrNull()
        val message = body?.error?.takeIf { it.isNotBlank() } ?: "HTTP ${response.status}"
        return ApiException(
            status = response.status,
            message = message,
            code = body?.code,
            retryAfterSec = response.headers["Retry-After"]?.trim()?.toLongOrNull(),
        )
    }

    /** Callers are on the main thread (view models); a page of cards or a channel list is parsed off it. */
    private suspend fun <T> decodeOffMain(body: String, serializer: KSerializer<T>): T =
        withContext(Dispatchers.Default) { decode(body, serializer) }

    private fun <T> decode(body: String, serializer: KSerializer<T>): T = try {
        json.decodeFromString(serializer, body)
    } catch (e: SerializationException) {
        throw ApiException(status = 200, message = "Unexpected server response: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw ApiException(status = 200, message = "Unexpected server response: ${e.message}")
    }

    private fun HttpUrl.Builder.addOptional(name: String, value: String?) {
        if (!value.isNullOrEmpty()) addQueryParameter(name, value)
    }

    private fun HttpUrl.Builder.paging(starred: Boolean, limit: Int, offset: Int) {
        if (starred) addQueryParameter("starred", "1")
        addQueryParameter("limit", limit.toString())
        addQueryParameter("offset", offset.toString())
    }

    // endregion

    companion object {
        /** Page size the web app uses everywhere `total` is returned. */
        const val PAGE_SIZE = 120

        /** A live channel can be watched for hours: its key is refreshed with less than this left. */
        private val LIVE_KEY_LIFETIME: java.time.Duration = java.time.Duration.ofHours(6)

        /** The server holds a trailer's request while it fetches: up to 15 s, an older one about a minute. */
        private const val SLOW_READ_TIMEOUT_SEC = 90L

        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)

        /** Lenient JSON: unknown keys ignored, nulls coerced to defaults, null fields omitted from bodies. */
        val json: Json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
            encodeDefaults = true
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
