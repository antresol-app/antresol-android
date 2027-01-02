package app.antresol.fixtures

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A MockWebServer that plays a small Antresol library for the shell UI tests: one passwordless
 * profile, home shelves (Continue Watching with an episode), movie and series grids, a movie and a
 * series detail with cast photos, episode thumbs, watched marks and trailers (played by the server:
 * `POST /api/trailers/{key}/play` and a small MP4 from the test resources). Every image path
 * answers a generated PNG in its own colour with a short label, so distinct pictures are visible
 * in the screenshots.
 */
class FakeServer {
    val server = MockWebServer()
    val requests = CopyOnWriteArrayList<String>()

    /** The Authorization header each image path was requested with. */
    val imageAuth = ConcurrentHashMap<String, String>()

    /** Answers `/api/images/frame/...` with 503 + Retry-After while true (the server busy making frames). */
    @Volatile var framesBusy: Boolean = false

    /** How `POST /api/trailers/{key}/play` answers. */
    enum class TrailerPlay { Ready, BusyOnce, Failed }

    @Volatile var trailerPlay: TrailerPlay = TrailerPlay.Ready

    /** Delay of the trailer play answer, to catch the loading state. */
    @Volatile var trailerPlayDelayMs: Long = 0

    private val busyAnswered = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * The `x/app` protocol of one addon ("alpha"): a way to watch (a source and a quality to pick, or a
     * remembered one), a way that keeps a copy on the server, a title search, and a title outside the
     * library. Off by default: the server then has no addons, as a demo server.
     */
    @Volatile var addons: Boolean = false

    /** A remembered choice: the watch way's quick run plays at once instead of opening the choice. */
    @Volatile var wayRemembered: Boolean = false

    /** The way's run answers with this HTTP status and its words (an addon's refusal, a server error); null: it runs. */
    @Volatile var runFailure: Pair<Int, String>? = null

    /** The keep way is working (its state says so, with a progress ring and a way to cancel). */
    @Volatile var keepActive: Boolean = false

    /** The input the way plays is still being prepared for this many asks (answered 202). */
    @Volatile var inputPendingAsks: Int = 0

    /** A run of this ref is answered only once [heldRun] is counted down: a start that takes its time. */
    @Volatile var heldRef: String? = null
    val heldRun = java.util.concurrent.CountDownLatch(1)

    /** The bodies of the input player's progress writes. */
    val inputProgress = CopyOnWriteArrayList<String>()

    /** The picker lists a second profile, «Boris», with a password (the first, «Alex», is the signed-in one). */
    @Volatile var passwordProfile: Boolean = false

    /** The watch way answers `play` (a stream the addon serves itself) instead of an input of the core's player. */
    @Volatile var wayDirect: Boolean = false

    /** The first media link (session "s1") answers 410 every time: it is stale, and a run with `refresh` makes a new one ("s2"). */
    @Volatile var staleLink: Boolean = false

    /** A second way to watch ("watch2", «Second source»): the menu of ways has two rows. */
    @Volatile var secondWay: Boolean = false

    /**
     * The library series has the server's episode guide with an anime's own seasons over TMDB's one season of six episodes
     * (`animeSeasons`: 1×1-1×2, then 1×3-1×6); the library's second season stays outside them, under TMDB's.
     */
    @Volatile var animeSeasons: Boolean = false

    /**
     * The series carry a title logo (`logo` on their cards and page, a wide transparent PNG), as the server sends it when
     * its text is in the viewer's language. Off: `logo` is `""` everywhere and the apps draw the title as text.
     */
    @Volatile var logos: Boolean = false

    /** `/api/about`'s `androidApp` (the apps' latest release, for «Доступно обновление»); null: the server knows none. */
    @Volatile var appRelease: String? = null

    /** The logos named by [logos] answer 404 (a logo that cannot load: the title stays text). */
    @Volatile var logosBroken: Boolean = false

    /** The logos wait for this latch before they answer (a logo still loading: the title is text meanwhile). */
    @Volatile var logoHold: CountDownLatch? = null

    /** The addon's search also finds a series that is not in the library («Far Away Show»). */
    @Volatile var searchSeries: Boolean = false

    /** The addon's title search answers after this many ms (a search that is still looking). */
    @Volatile var addonSearchDelayMs: Long = 0

    /** Delay of the list of addons with web parts, so a page is up before its ways are known. */
    @Volatile var addonListDelayMs: Long = 0

    /**
     * While set and not opened, the addon's search is not answered (for [SEARCH_HOLD_SEC] at the most): a search that is
     * still looking for as long as a test needs, whatever the machine's load. [shutdown] opens it.
     */
    @Volatile var addonSearchHold: CountDownLatch? = null

    /** `GET /api/search` finds nothing in the library. */
    @Volatile var searchLibraryEmpty: Boolean = false

    /** The addon's `run` answers after this many ms (a run that is still waiting). */
    @Volatile var runDelayMs: Long = 0

    /**
     * With [addons]: the addon's search section is «From a link», a search text starting with `http` is answered with
     * search cards (the way `fetch`), and that way has a step, a run, a state per card and a cancel.
     */
    @Volatile var searchCards: Boolean = false

    /** With [searchCards]: the addon's answer in place of the usual four cards. */
    @Volatile var cardsAnswer: String? = null

    /** The state of the way of each card, by the card's ref (a `WayState` as JSON); a ref not here is as its card says. */
    val cardStates = ConcurrentHashMap<String, String>()

    /** The run of a card is refused (409). */
    @Volatile var refuseCardRun: Boolean = false

    /** The stream the addon serves lists two qualities and the `ref` that plays it in either (a choice in the player). */
    @Volatile var wayQualities: Boolean = false

    /**
     * The answer of `POST /api/title/{kind}/{tmdbId}/offers` by the ask's number (0 first), see [offerJson]; null: a server
     * without the call (404).
     */
    @Volatile var offers: ((Int) -> String)? = null

    /** The offers asks, `path body`, in order. */
    val offerAsks = CopyOnWriteArrayList<String>()

    /** The runs with one of these refs fail (502). */
    val failingRefs: MutableSet<String> = java.util.concurrent.CopyOnWriteArraySet()

    /**
     * The name of "alpha"'s catalogue (movies and series); null: it has none. Its titles are «Shelf 1» to «Shelf
     * [catalogCount]», 30 a page with an empty page after the first; «Shelf 1» is a TMDB title, «Shelf 2» is none.
     */
    @Volatile var catalogLabel: String? = null

    @Volatile var catalogCount: Int = 70

    /** The episodes of the library series' first season: 4, or more for a row longer than the screen. */
    @Volatile var longSeason: Int = 4

    private val seasonOne: List<Long> get() = EPISODE_IDS.take(4) + (5..longSeason).map { MORE_EPISODES + it }

    /** The `x/app` requests the addon got, `METHOD path?query body`. */
    val addonCalls = CopyOnWriteArrayList<String>()

    /**
     * Home as the TV asks for it (`addons=1&family=1`): the addon's own «Продолжить» card (a film off the library) and a card of
     * another profile's place (Anna's, in a show), both first on the shelf, as a Family profile's Continue lists them.
     */
    @Volatile var onlineHome: Boolean = false

    /**
     * «Семья» of a title off the library (`GET /api/title/{kind}/{tmdbId}/family`), by `kind/tmdbId`: the profiles' places in the
     * addon's history ([FakeFamilyMember.addonId] says whose). Nobody for a kid.
     */
    val titleFamily: MutableMap<String, List<FakeFamilyMember>> = ConcurrentHashMap()

    /** `POST /api/title/{kind}/{tmdbId}/adopt` bodies that were taken, as `kind tmdbId userId addonId`. */
    val adoptedTitles = CopyOnWriteArrayList<String>()

    /** The addon's words when it refuses to hand a place over (the adopt answers 409 with them); null: it takes it. */
    @Volatile var titleAdoptRefusal: String? = null

    private val inputAsks = java.util.concurrent.atomic.AtomicInteger(0)

    /** Delay of `GET /api/items/{id}` answers, to land them mid-transition. */
    @Volatile var itemDelayMs: Long = 0

    /** The series page has the longest header: an original title and an overview of more lines than fit. */
    @Volatile var longHeader = false

    private val images = ConcurrentHashMap<String, ByteArray>()

    /** The JSON `GET /api/music/tracks/{id}/lyrics` answers for every track; null: the track has none (404). */
    @Volatile var lyricsJson: String? = null

    /** Set: the lyrics are answered only once it opens. */
    @Volatile var lyricsHold: CountDownLatch? = null

    /** The profile is a kid's: the separate-history writes answer 403, as the server's `noKids`. */
    @Volatile var kid: Boolean = false

    /** Home has nothing to show (a new library, or nothing that suits a kid's age). */
    @Volatile var emptyHome: Boolean = false

    /** Kids' requests are open on the server: a kid's `/api/me` has `canRequest`, an administrator's `requests`. */
    @Volatile var requestsOpen: Boolean = false

    /** A kid's catalogue search (`/api/requests/search`) answers after this many ms. */
    @Volatile var requestSearchDelayMs: Long = 0

    /** The requests the kids made, by `kind|key` (a kid's search, an administrator's list). */
    val kidRequests: MutableMap<String, FakeRequest> = java.util.Collections.synchronizedMap(linkedMapOf())

    private val nextRequest = java.util.concurrent.atomic.AtomicLong(1)

    /** A kid's request as the server keeps it. [status] is `pending`, `approved`, `in_library` or `declined`. */
    data class FakeRequest(
        val id: Long,
        val kind: String,
        val key: String,
        val title: String,
        val tmdbId: Long = 0,
        val extId: String = "",
        val subtitle: String = "",
        val year: Int = 0,
        var status: String = "pending",
        var reason: String = "",
        val createdAt: String = "2026-11-24T10:00:00Z",
        /** The library's item, once the title is `in_library`. */
        val libraryItemId: Long? = null,
    )

    /** Makes a request of the kid as if it had asked (a title already asked for, answered or in the library). */
    fun addRequest(kind: String, tmdbId: Long, title: String, status: String = "pending", reason: String = "", libraryItemId: Long? = null): FakeRequest {
        val key = "tmdb:$tmdbId"
        val request = FakeRequest(nextRequest.getAndIncrement(), kind, key, title, tmdbId = tmdbId, year = 2020, status = status, reason = reason, libraryItemId = libraryItemId)
        kidRequests["$kind|$key"] = request
        return request
    }

    /**
     * «Семья»: the other profiles' places by item id (`GET /api/items/{id}/family` answers the list under that id, an empty
     * one for a kid or an item without any).
     */
    val family: MutableMap<Long, List<FakeFamilyMember>> = ConcurrentHashMap()

    /** What this profile has in each item (`GET /api/progress/{id}`), as `positionMs to durationMs`; an adopted place lands here. */
    val progress: MutableMap<Long, Pair<Long, Long>> = ConcurrentHashMap()

    /** Items this profile has finished (`finished` in `GET /api/progress/{id}`): a Family watched them to the end. */
    val finishedItems: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** `POST /api/progress/{id}/adopt` bodies that were taken, as `itemId userId`. */
    val adopted = CopyOnWriteArrayList<String>()

    /** `POST /api/progress/{id}/adopt` answers 404 whoever is asked (they finished or went on meanwhile). */
    @Volatile var adoptRefused = false

    /**
     * A Family member's own marks by the item `GET /api/progress/{id}` answers them for (a series' names the episode), with the
     * Family [FakeOwnMark.family] whose watching the place now is. `POST /api/progress/{id}/own` puts the mark back: its place
     * becomes this profile's progress and the mark is gone; 404 without one.
     */
    val ownMarks: MutableMap<Long, FakeOwnMark> = ConcurrentHashMap()

    /** The items `POST /api/progress/{id}/own` was taken for. */
    val restoredOwn = CopyOnWriteArrayList<Long>()

    /** A member's own mark: [itemId] (the episode of a series' mark, with its numbers) at [positionMs]. */
    data class FakeOwnMark(val itemId: Long, val positionMs: Long, val season: Int = 0, val episode: Int = 0, val played: Boolean = false, val family: String = "Family")

    /**
     * The JSON `GET x/app/own` of "alpha" answers (`{"own":…,"current":…,"viaFamily":…}`); null: the addon keeps no marks (404).
     * `POST x/app/own` puts the mark back (204, and the answer has no `own` any more); 409 «No own place here» without one.
     */
    @Volatile var addonOwnJson: String? = null

    /** `POST /api/play/{fileId}` bodies, as `fileId body` (what a player asked for is seen even when nothing plays). */
    val plays = CopyOnWriteArrayList<String>()

    /** Library files play: `POST /api/play/{fileId}` answers a direct stream of the 30 s clip (else 404, and nothing plays). */
    @Volatile var playable = false

    /** `GET /api/items/{id}/track-prefs`; null: a server without the call (404). */
    @Volatile var trackPrefsJson: String? = null

    /** The bodies of `PUT /api/items/{id}/track-prefs`, as `id body`, in order. */
    val remembered = CopyOnWriteArrayList<String>()

    /** The audio tracks (a JSON array) of every episode's file and of the play answer. */
    @Volatile var audioJson = "[]"

    /** The subtitle tracks (the inside of a JSON array, `{id}` for the file's id) of the play answer; null: see [subtitleDelayMs]. */
    @Volatile var subtitlesJson: String? = null

    /** The skip segments (the inside of a JSON array) of the play answer. */
    @Volatile var segmentsJson = ""

    /** The profile's «Пропускать сам» of intros is on. */
    @Volatile var autoSkipIntro = false

    /** The cast carries the server's person ids, and `GET /api/people/{id}` answers. */
    @Volatile var castIds = false

    /** The default track of [audioJson]; -1 for none. */
    private fun defaultAudio(): String = Regex("""\{[^{}]*\}""").findAll(audioJson).map { it.value }
        .firstOrNull { "\"default\":true" in it }?.let { Regex(""""index":(\d+)""").find(it)?.groupValues?.get(1) } ?: "-1"

    /** The clip a library file and a trailer are served as: `no-seek-index.mkv` is one the player cannot seek in. */
    @Volatile var clip = "trailer-sample.mp4"

    private fun clipResponse(): MockResponse {
        val bytes = requireNotNull(FakeServer::class.java.getResourceAsStream("/$clip")).use { it.readBytes() }
        return MockResponse().setHeader("Content-Type", if (clip.endsWith(".mkv")) "video/x-matroska" else "video/mp4").setBody(Buffer().write(bytes))
    }

    /** A playable file has an English subtitle track, answered after this long; null: it has none. */
    @Volatile var subtitleDelayMs: Long? = null

    /** The server is still extracting that track: it answers the first line only, marked partial, and is asked again a second later. */
    @Volatile var subtitlePartial = false

    /**
     * Playable files come as an HLS session of their own per `POST /api/play/{fileId}` (`h1`, `h2`, …) instead of a direct stream.
     * Its playlist gets no answer (the player goes on loading) until the session is stopped, and is not found after that.
     */
    @Volatile var hls = false

    /** Where the stream of a playable file starts («startSec» of the play answer): an HLS session has nothing before it. */
    @Volatile var startSec = 0

    /** The bodies of `PUT /api/progress/{id}`, as `id body`, in order. */
    val progressSaves = CopyOnWriteArrayList<String>()

    /** Progress writes are answered with an error and not kept. */
    @Volatile
    var progressFails = false
    private val hlsStopped: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** How long the sound of a track is (`GET /api/tracks/{id}/stream`, silence). */
    @Volatile var trackSec = 30

    /** Tracks whose stream is refused, with the status and the body it is refused with. */
    val refusedTracks: MutableMap<Long, Pair<Int, String>> = ConcurrentHashMap()

    /** The body of `GET /api/me/screen-time`; null: a server without it (404). */
    @Volatile var screenTimeJson: String? = null

    /** What each connection to `GET /api/events` is sent before it ends (server-sent events); null: a server without the stream (404). */
    @Volatile var events: String? = null

    /** Items `GET /api/items/{id}` fails for (500). */
    val failingItems: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /**
     * The music, books and comic of `core/src/test/resources/api-samples` (answers of a real server): shelves, an album, an
     * artist, a playlist, an audiobook with chapters, a comic volume whose pages are [comicPageSize]. Off: the shelves are empty.
     */
    @Volatile var mediaLibrary = false

    /** The width and height of a comic page's picture. */
    @Volatile var comicPageSize = 800 to 1200

    /** How many channels there are, each with six programmes of an hour (the first one is on air). */
    @Volatile var channelCount = 0

    /** `GET /api/items/{id}` of the series waits for this. */
    @Volatile var seriesHold: CountDownLatch? = null

    /** `POST /api/play/input/{id}` is refused as one stream too many (429). */
    @Volatile var inputRefused = false

    /** One other profile's place in an item, as the server lists it. [agoMinutes] is how long ago they were there. */
    data class FakeFamilyMember(
        val userId: Long,
        val name: String,
        val itemId: Long,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val finished: Boolean = false,
        val next: Boolean = false,
        val season: Int = 0,
        val episode: Int = 0,
        val ownerName: String = "",
        val avatar: String = "grad-2",
        val done: Int = 0,
        val total: Int = 0,
        val agoMinutes: Long = 120,
        /** A place in a title off the library ([itemId] 0): the addon that has it. */
        val addonId: String = "",
    )

    /** The body of `GET /api/me/devices` (the signed-in devices of the profile). */
    @Volatile var devicesJson: String =
        """{"items":[{"id":1,"name":"Pixel 8","model":"Pixel 8","version":"0.9.0","lastSeen":"2026-11-25T10:00:00Z","current":true},""" +
            """{"id":2,"name":"Living room TV","model":"Android TV (BRAVIA)","version":"0.9.0","lastSeen":"2026-11-24T20:00:00Z","current":false}]}"""

    /** «Отдельная история на этом устройстве»: the person's histories (id → name) and the one this device writes into. */
    val histories: MutableMap<Long, String> = java.util.Collections.synchronizedMap(linkedMapOf(20L to "Living Room"))

    /**
     * The profile's interface language the server reports. Empty is what a fresh app already has cached ("follow the device"):
     * a different one makes the app restart its screens in it (a new activity, the old one finished) at whatever moment the
     * answer arrives, in the middle of a UI test.
     */
    @Volatile var uiLanguage: String = ""

    @Volatile var deviceHistory: Long? = null

    /**
     * The token `POST /api/auth/token` hands out. A test that signs in again as another profile sets a different one, as the
     * real server does: an answer to the earlier profile's `/api/me` that arrives late is then dropped by its token
     * instead of being taken for the new profile's.
     */
    @Volatile var token: String = "test-device-token"

    /**
     * How `PATCH /api/me/device` (the platform of a token signed in before the app said it) answers: 404 is a server
     * without the call, 204 one that takes it.
     */
    @Volatile var platformStatus: Int = 404

    /** The body of each `POST /api/auth/token` and `PATCH /api/me/device`, as "METHOD path body", in order. */
    val deviceBodies = CopyOnWriteArrayList<String>()

    private val nextHistory = java.util.concurrent.atomic.AtomicLong(21)

    val baseUrl: String get() = server.url("/").toString().trimEnd('/')

    private val answering = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var answeredAt = System.nanoTime()

    /** How long ago the last answer was given; 0 while one is being made. */
    fun quietForMs(): Long = if (answering.get() > 0) 0 else (System.nanoTime() - answeredAt) / 1_000_000

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                answering.incrementAndGet()
                try {
                    return answer(request)
                } finally {
                    answeredAt = System.nanoTime()
                    answering.decrementAndGet()
                }
            }

            private fun answer(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requests += "${request.method} $path"
                if (path == "/api/auth/token" || path == "/api/me/device") {
                    deviceBodies += "${request.method} $path ${request.body.clone().readUtf8()}"
                }
                // Keyed without the `?w=` the apps ask a sized image with.
                if (path.startsWith("/api/images/")) imageAuth[path.substringBefore('?')] = request.getHeader("Authorization").orEmpty()
                if (path.startsWith("/api/me/managed") || path.startsWith("/api/me/devices/")) {
                    return history(request.method.orEmpty(), path, request.body.readUtf8())
                }
                if (path.startsWith("/api/requests")) return requests(request.method.orEmpty(), path, request.body.readUtf8())
                if (request.method == "POST" && path.matches(Regex("/api/progress/\\d+/adopt"))) return adopt(path, request.body.readUtf8())
                if (request.method == "POST" && path.matches(Regex("/api/progress/\\d+/own"))) return restoreOwn(path.split('/')[3].toLong())
                if (request.method == "PUT" && path.matches(Regex("/api/progress/\\d+"))) {
                    if (progressFails) return MockResponse().setResponseCode(500)
                    progressSaves += "${path.substringAfterLast('/')} ${request.body.readUtf8()}"
                    return MockResponse().setResponseCode(204)
                }
                if (request.method == "POST" && path.matches(Regex("/api/play/\\d+"))) {
                    val fileId = path.substringAfterLast('/')
                    val asked = request.body.readUtf8()
                    plays += "$fileId $asked"
                    if (!playable) return MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
                    val subtitles = subtitlesJson?.replace("{id}", fileId) ?: if (subtitleDelayMs == null) "" else
                        """{"index":0,"lang":"en","label":"English","codec":"webvtt","external":true,"url":"/api/subtitles/$fileId.vtt"}"""
                    val stream = if (hls) """"mode":"remux","url":"/api/hls/h${plays.size}/index.m3u8"""" else """"mode":"direct","url":"/api/stream/$fileId""""
                    val audioIndex = Regex(""""audioIndex":(\d+)""").find(asked)?.groupValues?.get(1) ?: defaultAudio()
                    return json(
                        """{$stream,"startSec":$startSec,"durationMs":30000,"audio":$audioJson,"audioIndex":$audioIndex,
                            "subtitles":[$subtitles],"segments":[$segmentsJson],"quality":{"selected":"auto","applied":"auto"}}""",
                    )
                }
                if (request.method == "POST" && path.matches(Regex("/api/title/(movie|series)/\\d+/offers"))) {
                    val number = offerAsks.size
                    offerAsks += "$path ${request.body.readUtf8()}"
                    val answer = offers ?: return MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
                    return json(if (kid) """{"offers":[],"more":false}""" else answer(number))
                }
                // A kid has no addons; the title page is the one thing it gets of them (with its `kidRequest`).
                if (kid && path.startsWith("/api/title/")) return addon(request.method.orEmpty(), path, "")
                if (kid && path == "/api/addons/web") {
                    return MockResponse().setResponseCode(403).setBody("""{"error":"Not available in a kid profile"}""")
                }
                if (addons && (path.startsWith("/api/addons/") || path.startsWith("/api/title/") || path.startsWith("/api/play/input/"))) {
                    return addon(request.method.orEmpty(), path, request.body.readUtf8())
                }
                if (path == "/api/addons/web") return json("[]")
                val body = if (request.method == "PUT") request.body.readUtf8() else ""
                return answer(request.method.orEmpty(), path, body)
            }
        }
        server.start()
    }

    fun shutdown() {
        // The mock server waits only a few seconds for an answer in the making.
        addonSearchHold?.countDown()
        logoHold?.countDown()
        seriesHold?.countDown()
        server.shutdown()
    }

    private fun answer(method: String, fullPath: String, body: String = ""): MockResponse {
        val path = fullPath.substringBefore('?')
        val query = fullPath.substringAfter('?', "")
        if (path.startsWith("/api/images/frame/") && framesBusy) {
            return MockResponse().setResponseCode(503).setHeader("Retry-After", "5").setBody("""{"error":"busy"}""")
        }
        if (path.startsWith("/api/images/") && path.endsWith("/logo")) logoHold?.await(SEARCH_HOLD_SEC, TimeUnit.SECONDS)
        if (path.startsWith("/api/images/") && path.endsWith("/logo") && logosBroken) {
            return MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
        }
        if (path.startsWith("/api/images/")) return image(path)
        if (path.startsWith("/api/trailers/")) return trailer(method, path, query)
        if (mediaLibrary) media(path)?.let { return it }
        if (channelCount > 0 && path == "/api/channels") return json(channels(guide = false))
        if (channelCount > 0 && path == "/api/channels/epg") return json(channels(guide = true))
        return when {
            path.startsWith("/api/subtitles/") && subtitlePartial -> MockResponse().setHeader("Content-Type", "text/vtt")
                .setHeader("X-Vault-Partial", "1").setHeader("Retry-After", "1")
                .setBody("WEBVTT\n\n00:00:01.000 --> 00:00:04.000\nThe first line\n")
            path.startsWith("/api/hls/") && method == "DELETE" -> {
                hlsStopped += path.removePrefix("/api/hls/")
                MockResponse().setResponseCode(204)
            }
            path.startsWith("/api/hls/") && method == "GET" && path.split('/')[3] !in hlsStopped -> MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            path.startsWith("/api/subtitles/") -> MockResponse().setHeader("Content-Type", "text/vtt")
                .setBody("WEBVTT\n\n00:00:01.000 --> 00:00:29.000\nA line\n")
                .setHeadersDelay(subtitleDelayMs ?: 0, TimeUnit.MILLISECONDS)
            path == "/api/events" && events != null -> MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events!!)
            path == "/api/me/screen-time" && screenTimeJson != null -> json(screenTimeJson!!)
            path.matches(Regex("/api/tracks/\\d+/stream")) -> {
                val refused = refusedTracks[path.split('/')[3].toLong()]
                if (refused != null) {
                    MockResponse().setResponseCode(refused.first).setHeader("Content-Type", "application/json").setBody(refused.second)
                } else {
                    MockResponse().setHeader("Content-Type", "audio/wav").setBody(silence(trackSec))
                }
            }
            path == "/api/health" -> json("""{"ok":true,"serverId":"$SERVER_ID","version":"1.5.0"}""")
            path == "/api/about" -> json(
                """{"version":"1.5.0","commit":"x","license":"AGPL-3.0-or-later","minClientProto":{"android":1,"androidtv":1}""" +
                    (appRelease?.let { ""","androidApp":$it""" } ?: "") + "}",
            )
            path == "/api/setup" -> json("""{"needsSetup":false}""")
            path == "/api/profiles" -> json(
                """[{"id":1,"name":"Alex","avatar":"grad-3","hasPassword":false}""" +
                    (if (passwordProfile) """,{"id":2,"name":"Boris","avatar":"grad-5","hasPassword":true}""" else "") + "]",
            )
            path == "/api/auth/token" -> json("""{"token":"$token","user":${me()}}""")
            path == "/api/me" -> json(me())
            path == "/api/auth/media-key" -> json("""{"key":"test-mk","expiresAt":"2099-01-01T00:00:00Z"}""")
            path == "/api/me/device" && method == "PATCH" ->
                MockResponse().setResponseCode(platformStatus).setBody(if (platformStatus in 200..299) "" else """{"error":"not found"}""")
            path == "/api/me/devices" -> json(devicesJson)
            path == "/api/me/ui-language" -> json("""{"language":"","effective":"$uiLanguage"}""")
            path == "/api/me/playback-prefs" ->
                json("""{"audioLangs":[],"subMode":"off","subLangs":[],"autoSkip":{"intro":$autoSkipIntro}}""")
            path == "/api/home" -> json(if (emptyHome) """{"hero":[],"shelves":[]}""" else home())
            path == "/api/search" -> json("""{"library":[${if (searchLibraryEmpty) "" else movieCard(MOVIE_ID)}],"albums":[],"artists":[],"songs":[]}""")
            path == "/api/items" -> json(if ("kind=series" in query) shows() else movies())
            path.matches(Regex("/api/items/\\d+/trailers")) -> json(trailers(path.split('/')[3].toLong()))
            path.matches(Regex("/api/items/\\d+/track-prefs")) && method == "PUT" -> {
                remembered += "${path.split('/')[3]} $body"
                MockResponse().setResponseCode(204)
            }
            path.matches(Regex("/api/items/\\d+/track-prefs")) && trackPrefsJson != null -> json(trackPrefsJson!!)
            castIds && path.matches(Regex("/api/people/\\d+")) ->
                json("""{"url":"https://www.imdb.com/name/nm000000${path.substringAfterLast('/')}/"}""")
            path.matches(Regex("/api/items/\\d+/family")) -> json(familyJson(path.split('/')[3].toLong()))
            path.matches(Regex("/api/items/\\d+")) -> {
                val id = path.substringAfterLast('/').toLong()
                if (id == SERIES_ID) seriesHold?.await(SEARCH_HOLD_SEC, TimeUnit.SECONDS)
                if (id in failingItems) MockResponse().setResponseCode(500).setBody("""{"error":"The server had trouble"}""")
                else json(item(id)).setBodyDelay(itemDelayMs, TimeUnit.MILLISECONDS)
            }
            playable && path.matches(Regex("/api/stream/\\d+")) -> clipResponse()
            path.startsWith("/api/progress/") && method == "GET" -> json(progressJson(path.substringAfterLast('/').toLongOrNull() ?: 0))
            path.startsWith("/api/music/home") || path.startsWith("/api/books/home") -> json("""{"shelves":[]}""")
            path == "/api/music/genres" -> json("""{"genres":[]}""")
            path.matches(Regex("/api/music/tracks/\\d+/lyrics")) -> {
                lyricsHold?.await(SEARCH_HOLD_SEC, TimeUnit.SECONDS)
                lyricsJson?.let(::json) ?: MockResponse().setResponseCode(404).setBody("""{"error":"no lyrics"}""")
            }
            path == "/api/channels" -> json("""{"channels":[]}""")
            animeSeasons && path == "/api/tracking/series/$SERIES_TMDB/episodes" -> json(animeGuide())
            else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
        }
    }

    /** The guide of the library series when [animeSeasons]: the first four episodes are the library's, the last two are not downloaded. */
    private fun animeGuide(): String {
        val entries = (1..6).joinToString(",") { n ->
            val library = EPISODE_IDS.getOrNull(n - 1)?.takeIf { n <= 4 }
            val sources = library?.let { """{"kind":"library","ref":"item:$it","labels":[],"firstSeen":"","meta":{"itemId":$it,"fileId":${it + 1000}}}""" }.orEmpty()
            """{"season":1,"number":$n,"name":"TMDB Episode $n","airDate":"2021-01-0$n","watched":false,"new":false,"sources":[$sources]}"""
        }
        return """{"title":{"kind":"series","tmdbId":$SERIES_TMDB,"name":"The Test Show","poster":"/api/images/local/$SERIES_ID/poster","status":"Returning Series","itemId":$SERIES_ID},
            "episodes":[$entries],
            "animeSeasons":[{"season":1,"name":"Season 1","episodes":[[1,1],[1,2]]},{"season":2,"name":"Season 2","episodes":[[1,3],[1,4],[1,5],[1,6]]}]}"""
    }

    /** The movies' cast; with [castIds] every second member (from the first) has a person id. */
    private fun cast(): String {
        if (!castIds) return CAST
        var n = 0
        return CAST.replace(Regex("""\{"name"""")) { if (n++ % 2 == 0) """{"id":$n,"name"""" else it.value }
    }

    private fun me(): String = ME.replace(
        """"isKid":false""",
        """"isKid":$kid,"canRequest":${kid && requestsOpen},"requests":${!kid && requestsOpen},"deviceHistory":${historyRef()}""",
    )

    private fun historyRef(): String = deviceHistory?.let { id -> """{"id":$id,"name":"${histories[id]}"}""" } ?: "null"

    private fun progressJson(itemId: Long): String {
        val own = ownMarks[itemId]?.let { m ->
            val code = if (m.episode > 0) ""","season":${m.season},"episode":${m.episode}""" else ""
            ""","own":{"itemId":${m.itemId}$code,"positionMs":${m.positionMs},"played":${m.played}},"viaFamily":{"id":9,"name":"${m.family}"}"""
        }.orEmpty()
        val (position, duration) = progress[itemId] ?: return """{"positionMs":0,"durationMs":0,"finished":false$own}"""
        val fraction = if (duration > 0) position.toDouble() / duration else 0.0
        return """{"positionMs":$position,"durationMs":$duration,"finished":${itemId in finishedItems},"locator":"","fraction":$fraction,"updatedAt":"2026-11-25T19:00:00Z"$own}"""
    }

    /** `POST /api/progress/{id}/own`: the mark's place is this profile's own again, and there is no mark any more. */
    private fun restoreOwn(itemId: Long): MockResponse {
        val mark = ownMarks.remove(itemId) ?: return MockResponse().setResponseCode(404).setBody("""{"error":"Not found"}""")
        restoredOwn += itemId
        ownMarks.remove(mark.itemId)
        finishedItems.remove(mark.itemId)
        progress[mark.itemId] = mark.positionMs to (progress[mark.itemId]?.second ?: 2_700_000L)
        return json(progressJson(itemId))
    }

    /** `GET /api/items/{id}/family`: nobody for a kid; else the profiles set in [family] for the item, most recent first. */
    private fun familyJson(itemId: Long): String = familyJson(family[itemId].orEmpty())

    private fun familyJson(all: List<FakeFamilyMember>): String {
        val members = if (kid) emptyList() else all.sortedBy { it.agoMinutes }
        return """{"members":[${members.joinToString(",") { m ->
            val at = java.time.Instant.now().minusSeconds(m.agoMinutes * 60).toString()
            val fraction = if (m.durationMs > 0) m.positionMs.toDouble() / m.durationMs else 0.0
            val owner = if (m.ownerName.isEmpty()) "" else ""","ownerName":"${m.ownerName}""""
            val series = if (m.season > 0) ""","season":${m.season},"episode":${m.episode},"title":"Episode ${m.episode}"""" else ""
            val counts = if (m.total > 0) ""","done":${m.done},"total":${m.total}""" else ""
            """{"userId":${m.userId},"name":"${m.name}"$owner,"avatar":"${m.avatar}","isKid":false,"itemId":${m.itemId},"positionMs":${m.positionMs},
                "durationMs":${m.durationMs},"fraction":${if (m.finished) 1.0 else fraction},"finished":${m.finished},"updatedAt":"$at"
                ${if (m.next) ""","next":true""" else ""}$series$counts${if (m.addonId.isEmpty()) "" else ""","addonId":"${m.addonId}""""}}"""
        }}]}"""
    }

    /** `POST /api/progress/{id}/adopt`: the other profile's unfinished position in the item becomes this profile's own (404 when there is none). */
    private fun adopt(path: String, body: String): MockResponse {
        val itemId = path.split('/')[3].toLong()
        val userId = Regex(""""userId"\s*:\s*(\d+)""").find(body)?.groupValues?.get(1)?.toLong() ?: 0L
        val theirs = family.values.flatten().firstOrNull { it.itemId == itemId && it.userId == userId && !it.finished && !it.next && it.positionMs > 0 }
            ?.takeUnless { adoptRefused }
            ?: return MockResponse().setResponseCode(404).setBody("""{"error":"Not found"}""")
        adopted += "$itemId $userId"
        progress[itemId] = theirs.positionMs to theirs.durationMs
        return json(progressJson(itemId))
    }

    /** The separate-history endpoints, as `managed_handlers.go` answers them (no merge bookkeeping: a merge drops the history). */
    private fun history(method: String, path: String, body: String): MockResponse {
        val refused = MockResponse().setResponseCode(403).setBody("""{"error":"Only an administrator can change this"}""")
        return when {
            path == "/api/me/managed" && method == "GET" -> json(
                """{"items":[${histories.entries.joinToString(",") { (id, name) -> """{"id":$id,"name":"$name","avatar":"grad-2","devices":[]}""" }}]}""",
            )
            kid -> refused
            path == "/api/me/managed" && method == "POST" -> {
                val name = Regex(""""name"\s*:\s*"([^"]*)"""").find(body)?.groupValues?.get(1).orEmpty().trim()
                if (name.isEmpty()) return MockResponse().setResponseCode(400).setBody("""{"error":"Enter a name"}""")
                val id = nextHistory.getAndIncrement()
                histories[id] = name
                json("""{"id":$id,"name":"$name","avatar":"grad-4","devices":[]}""").setResponseCode(201)
            }
            path == "/api/me/devices/current/history" && method == "PUT" -> {
                if (body.contains(""""separate":true""")) {
                    deviceHistory = Regex(""""accountId"\s*:\s*(\d+)""").find(body)?.groupValues?.get(1)?.toLong()?.takeIf { it != 0L }
                        ?: histories.keys.first()
                } else {
                    val was = deviceHistory
                    deviceHistory = null
                    if (was != null && body.contains(""""merge":true""")) histories.remove(was)
                }
                json("""{"id":1,"history":${historyRef()}}""")
            }
            else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
        }
    }

    /**
     * The kid-request endpoints, as `kid_requests.go` answers them: search (a movie and a series from the catalogue, an
     * album), ask, the kid's own list, and the administrator's list, count, approve and decline.
     */
    private fun requests(method: String, fullPath: String, body: String): MockResponse {
        val path = fullPath.substringBefore('?')
        val query = fullPath.substringAfter('?', "")
        fun param(name: String) = query.split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=').orEmpty()
        fun bodyOf(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1).orEmpty()
        fun forbidden(why: String) = MockResponse().setResponseCode(403).setHeader("Content-Type", "application/json").setBody("""{"error":"$why"}""")
        if (!requestsOpen) return forbidden("Requests are not taken here")
        return when {
            path == "/api/requests/search" && method == "GET" -> {
                if (!kid) return forbidden("Only kid profiles can ask")
                when (param("kind")) {
                    "video" -> json("[${candidates().joinToString(",")}]")
                    "music" -> json("[${candidateJson("music", 0, "Test Album", "Test Artist", "mb-1")}]")
                    else -> json("[]")
                }.setBodyDelay(requestSearchDelayMs, TimeUnit.MILLISECONDS)
            }
            path == "/api/requests/mine" && method == "GET" ->
                json("[${kidRequests.values.sortedByDescending { it.id }.joinToString(",") { requestJson(it, admin = false) }}]")
            path == "/api/requests" && method == "POST" -> {
                if (!kid) return forbidden("Only kid profiles can ask")
                val kind = bodyOf("kind")
                val tmdb = Regex(""""tmdbId"\s*:\s*(\d+)""").find(body)?.groupValues?.get(1)?.toLong() ?: 0L
                if (tmdb == BLOCKED_TMDB) {
                    return MockResponse().setResponseCode(403).setHeader("Content-Type", "application/json")
                        .setBody("""{"error":"This is 16+, and this profile allows up to 6+","code":"rating"}""")
                }
                val extId = bodyOf("extId")
                val key = if (kind == "movie" || kind == "series") "tmdb:$tmdb" else "ext:$extId"
                val made = kidRequests.getOrPut("$kind|$key") {
                    FakeRequest(nextRequest.getAndIncrement(), kind, key, bodyOf("title"), tmdbId = tmdb, extId = extId, subtitle = bodyOf("subtitle"))
                }
                json(requestJson(made, admin = false))
            }
            path == "/api/requests" && method == "GET" ->
                json("[${kidRequests.values.sortedWith(compareBy({ it.status != "pending" }, { -it.id })).joinToString(",") { requestJson(it, admin = true) }}]")
            path == "/api/requests/count" -> json("""{"pending":${kidRequests.values.count { it.status == "pending" }}}""")
            Regex("/api/requests/\\d+/(approve|decline)").matches(path) -> {
                val id = path.split('/')[3].toLong()
                val found = kidRequests.values.firstOrNull { it.id == id }
                    ?: return MockResponse().setResponseCode(404).setBody("""{"error":"Request not found"}""")
                if (found.status != "pending") return MockResponse().setResponseCode(409).setBody("""{"error":"Already answered"}""")
                if (path.endsWith("/approve")) {
                    found.status = "approved"
                } else {
                    found.status = "declined"
                    found.reason = bodyOf("reason")
                }
                json(requestJson(found, admin = true))
            }
            else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
        }
    }

    /** The catalogue's answer to a kid's video search: a movie and a series off the library, one the profile may not ask for. */
    private fun candidates(): List<String> = listOf(
        candidateJson("movie", OUTSIDE_TMDB, "Far Away Film"),
        candidateJson("series", OUTSIDE_SERIES_TMDB, "Far Away Show"),
        candidateJson("movie", BLOCKED_TMDB, "Grown-up Film"),
    )

    private fun candidateJson(kind: String, tmdb: Long, title: String, subtitle: String = "", extId: String = ""): String {
        val key = if (kind == "movie" || kind == "series") "tmdb:$tmdb" else "ext:$extId"
        val made = kidRequests["$kind|$key"]
        val poster = if (kind == "movie" || kind == "series") "/api/images/local/outside/poster" else ""
        return """{"kind":"$kind","tmdbId":$tmdb,"extId":"$extId","title":"$title","subtitle":"$subtitle","year":2020,"poster":"$poster","explicit":false,"aliases":[],
            "kidRequest":{"key":"$key","allowed":true,"request":${made?.let { requestJson(it, admin = false) } ?: "null"}}}"""
    }

    private fun requestJson(r: FakeRequest, admin: Boolean): String {
        val video = r.kind == "movie" || r.kind == "series"
        val user = if (admin) ""","user":{"id":2,"name":"Kiddo","avatar":"grad-2"}""" else ""
        return """{"id":${r.id},"key":"${r.key}","kind":"${r.kind}","tmdbId":${r.tmdbId},"extId":"${r.extId}","title":"${r.title}","subtitle":"${r.subtitle}",
            "year":${r.year},"poster":"${if (video) "/api/images/local/outside/poster" else ""}","aliases":[],"rating":"${if (video) "6+" else ""}","status":"${r.status}",
            "reason":"${r.reason}","libraryItemId":${r.libraryItemId},"createdAt":"${r.createdAt}"$user}"""
    }

    /** The `kidRequest` field of a title page: asked for already (the request), allowed, or above the profile's limit. */
    private fun kidRequestOf(kind: String, tmdb: Long): String {
        val blocked = tmdb == BLOCKED_TMDB
        val made = kidRequests["$kind|tmdb:$tmdb"]?.let { requestJson(it, admin = false) } ?: "null"
        val why = if (blocked) "\"This is 16+, and this profile allows up to 6+\"" else "null"
        return """"kidRequest":{"key":"tmdb:$tmdb","allowed":${!blocked},"blocked":$why,"request":$made}"""
    }

    /** The `x/app` protocol of "alpha", `GET /api/title`, and the core's input player for what the way plays. */
    private fun addon(method: String, fullPath: String, body: String): MockResponse {
        val path = fullPath.substringBefore('?')
        val query = fullPath.substringAfter('?', "")
        if (path.startsWith("/api/addons/alpha/x/")) {
            addonCalls += "$method ${path.removePrefix("/api/addons/alpha/x/")}${if (query.isEmpty()) "" else "?$query"} $body"
        }
        fun bodyOf(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
        if (path == "/api/addons/alpha/x/app/search") addonSearchHold?.await(SEARCH_HOLD_SEC, TimeUnit.SECONDS)
        return when {
            path == "/api/addons/web" -> json("""[{"id":"alpha","entry":"/api/addons/alpha/web/index.js"}]""")
                .setHeadersDelay(addonListDelayMs, TimeUnit.MILLISECONDS)
            path == "/api/addons/alpha/x/app" -> json(
                """{"v":1,"ways":[
                    {"id":"watch","label":"Watch from a source","icon":"globe","role":"watch","kinds":["movie","series"],"scope":"any","episodes":true},
                    ${if (secondWay) """{"id":"watch2","label":"Second source","icon":"play","hint":"Plays while it loads","role":"watch","kinds":["movie","series"],"scope":"any","episodes":true},""" else ""}
                    {"id":"keep","label":"Keep on the server","icon":"download","role":"keep","kinds":["movie","series"],"scope":"outside","episodes":false}
                   ],"search":{"label":"${if (searchCards) "From a link" else "Find and watch"}"}
                   ${catalogLabel?.let { ""","catalog":{"label":"$it","kinds":["movie","series"]}""" }.orEmpty()}}""",
            )
            path == "/api/addons/alpha/x/app/search" && searchCards && query.substringAfter("q=").startsWith("http") ->
                json(cardsAnswer ?: CARDS_SEARCH).setBodyDelay(addonSearchDelayMs, TimeUnit.MILLISECONDS)
            bodyOf("way") == CARD_WAY && path.startsWith("/api/addons/alpha/x/app/") -> card(path.substringAfterLast('/'), bodyOf("ref").orEmpty())
            path == "/api/addons/alpha/x/app/state" && query.startsWith("ref=") ->
                cardState(URLDecoder.decode(query.removePrefix("ref="), "UTF-8"))
            path == "/api/addons/alpha/x/app/search" -> json(
                """{"titles":[
                    {"kind":"movie","tmdbId":$MOVIE_TMDB,"title":"Movie 1","year":2019,"poster":"/api/images/local/$MOVIE_ID/poster","inLibrary":true,"libraryItemId":$MOVIE_ID},
                    {"kind":"movie","tmdbId":$OUTSIDE_TMDB,"title":"Far Away Film","year":2020,"poster":"/api/images/local/outside/poster","inLibrary":false}
                    ${if (searchSeries) """,{"kind":"series","tmdbId":$OUTSIDE_SERIES_TMDB,"title":"Far Away Show","year":2021,"poster":"/api/images/local/outside/poster","inLibrary":false}""" else ""}
                   ]}""",
            ).setBodyDelay(addonSearchDelayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            path == "/api/addons/alpha/x/app/catalog" -> json(
                """{"genres":[{"id":"g1","label":"Drama"},{"id":"g2","label":"Science fiction"}],
                    "sorts":[{"id":"new","label":"New releases"},{"id":"rating","label":"By rating"}],
                    "genreSorts":[{"id":"new","label":"New releases"}]}""",
            )
            path == "/api/addons/alpha/x/app/catalog/items" -> catalogPage(query)
            path == "/api/addons/alpha/x/app/catalog/open" ->
                if (bodyOf("ref") == "t-2") json("""{"way":"watch","ref":"cat-ref"}""") else json("""{"tmdbId":$OUTSIDE_TMDB}""")
            path == "/api/addons/alpha/x/app/step" -> when (bodyOf("ref")) {
                "cat-ref" -> json("""{"title":"Voice","rows":[{"ref":"v-1","label":"Voice One","final":true}]}""")
                null -> json(
                    """{"title":"Source","note":"Pick a source","rows":[
                        {"ref":"src-1","label":"Source One","detail":"Fast","badges":["HD","Audio RU EN","Subtitles"],"current":true,"final":false},
                        {"ref":"src-2","label":"Source Two","final":false}]}""",
                )
                "src-1", "src-2" -> json(
                    """{"title":"Quality","rows":[
                        {"ref":"q-1080","label":"1080p","detail":"12.3 GB","badges":["4K"],"final":true},
                        {"ref":"q-720","label":"720p","final":true}]}""",
                )
                else -> json("""{"title":"Nothing","rows":[],"empty":"Nothing found"}""")
            }
            path == "/api/addons/alpha/x/app/run" -> when {
                heldRef != null && bodyOf("ref") == heldRef -> {
                    heldRun.await(30, java.util.concurrent.TimeUnit.SECONDS)
                    json("""{"input":"in-1"}""")
                }
                bodyOf("ref") in failingRefs -> MockResponse().setResponseCode(502).setHeader("Content-Type", "application/json").setBody("""{"error":"The source did not answer"}""")
                runFailure != null && bodyOf("way") != "keep" ->
                    runFailure!!.let { (status, words) -> MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody("""{"error":"$words"}""") }
                runDelayMs > 0 && bodyOf("way") != "keep" -> json(if (wayRemembered) """{"input":"in-1"}""" else """{"pick":true}""").setBodyDelay(runDelayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                bodyOf("way") == "keep" -> json("""{"done":"Started"}""")
                // A link made again (stale, or another quality: `quality` names it) is the second session.
                body.contains("\"refresh\":true") -> json(directPlay("s2", bodyOf("quality")))
                body.contains("\"quick\":true") && !wayRemembered && !wayDirect -> json("""{"pick":true}""")
                wayDirect -> json(directPlay("s1"))
                else -> json("""{"input":"in-1"}""")
            }
            path == "/api/addons/alpha/x/app/own" && method == "GET" ->
                addonOwnJson?.let { json(it) } ?: MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
            path == "/api/addons/alpha/x/app/own" && method == "POST" -> {
                val answer = addonOwnJson
                if (answer == null || !answer.contains("\"own\":{")) {
                    MockResponse().setResponseCode(409).setHeader("Content-Type", "application/json").setBody("""{"error":"No own place here"}""")
                } else {
                    addonOwnJson = answer.replace(Regex("\"own\":\\{[^}]*\\}"), "\"own\":null")
                    MockResponse().setResponseCode(204)
                }
            }
            path == "/api/addons/alpha/x/app/progress" && method == "PUT" -> MockResponse().setResponseCode(204)
            path.startsWith("/api/addons/alpha/x/app/play/") && method == "DELETE" -> MockResponse().setResponseCode(204)
            path.matches(Regex("/api/addons/alpha/x/media/s\\d/video\\.mp4")) -> {
                val session = path.substringAfter("media/").substringBefore('/')
                when {
                    "mk=test-mk" !in query -> MockResponse().setResponseCode(401).setBody("""{"error":"no key"}""")
                    session == "s1" && staleLink ->
                        MockResponse().setResponseCode(410).setBody("""{"error":"The link is stale"}""")
                    else -> {
                        val bytes = requireNotNull(FakeServer::class.java.getResourceAsStream("/trailer-sample.mp4")).use { it.readBytes() }
                        MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(bytes))
                    }
                }
            }
            path.matches(Regex("/api/addons/alpha/x/media/s\\d/subs/0\\.vtt")) -> {
                if ("mk=test-mk" !in query) {
                    MockResponse().setResponseCode(401)
                } else {
                    MockResponse().setHeader("Content-Type", "text/vtt").setBody("WEBVTT\n\n00:00:00.000 --> 00:00:05.000\nHello\n")
                }
            }
            path == "/api/addons/alpha/x/app/state" -> json(
                if (keepActive) {
                    """{"ways":{"keep":{"active":true,"fraction":0.4,"text":"Saved 40%","cancel":true}}}"""
                } else {
                    """{"ways":{}}"""
                },
            )
            path == "/api/addons/alpha/x/app/cancel" -> {
                keepActive = false
                json("""{"done":"Cancelled"}""")
            }
            path.matches(Regex("/api/title/(movie|series)/\\d+/family")) -> {
                val (kind, tmdb) = path.split('/').let { it[3] to it[4] }
                json(familyJson(titleFamily["$kind/$tmdb"].orEmpty()))
            }
            method == "POST" && path.matches(Regex("/api/title/(movie|series)/\\d+/adopt")) -> {
                val (kind, tmdb) = path.split('/').let { it[3] to it[4] }
                val userId = Regex(""""userId"\s*:\s*(\d+)""").find(body)?.groupValues?.get(1)?.toLong() ?: 0L
                val theirs = titleFamily["$kind/$tmdb"].orEmpty().firstOrNull { it.userId == userId && !it.finished && !it.next && it.positionMs > 0 }
                when {
                    kid || theirs == null -> MockResponse().setResponseCode(404).setBody("""{"error":"Not found"}""")
                    titleAdoptRefusal != null -> MockResponse().setResponseCode(409).setHeader("Content-Type", "application/json").setBody("""{"error":"$titleAdoptRefusal"}""")
                    else -> {
                        adoptedTitles += "$kind $tmdb $userId ${bodyOf("addonId")}"
                        MockResponse().setResponseCode(204)
                    }
                }
            }
            path.matches(Regex("/api/title/(movie|series)/\\d+")) -> {
                val kind = path.split('/')[3]
                val tmdb = path.substringAfterLast('/').toLong()
                val inLibrary = tmdb == MOVIE_TMDB
                json(
                    """{"tmdbId":$tmdb,"extId":"","kind":"$kind","title":"Far Away ${if (kind == "movie") "Film" else "Show"}","year":2020,
                        "poster":"/api/images/local/outside/poster","overview":"A title the library does not have.","inLibrary":$inLibrary,
                        "libraryItemId":${if (inLibrary) MOVIE_ID.toString() else "null"},"backdrop":"/api/images/local/outside/backdrop",
                        "genres":["Drama"],"runtime":95,"cast":[],"seasons":[{"number":1,"episodes":3}]${if (kid) ",${kidRequestOf(kind, tmdb)}" else ""}}""",
                )
            }
            path == "/api/play/input/in-1" && method == "GET" ->
                json("""{"id":"in-1","addonId":"alpha","name":"Movie.mkv","itemId":0,"slow":false,"startSec":0}""")
            path == "/api/play/input/in-1" && method == "POST" ->
                if (inputRefused) {
                    MockResponse().setResponseCode(429).setHeader("Content-Type", "application/json").setBody("""{"error":"Too many streams"}""")
                } else if (inputAsks.getAndIncrement() < inputPendingAsks) {
                    MockResponse().setResponseCode(202).setHeader("Content-Type", "application/json").setBody("""{"pending":true}""")
                } else {
                    json(
                        """{"mode":"direct","url":"/api/play/input/in-1/direct","startSec":0,"durationMs":30000,"audio":[],"audioIndex":-1,
                            "subtitles":[],"quality":{"selected":"auto","applied":"auto"}}""",
                    )
                }
            path == "/api/play/input/in-1/progress" -> {
                inputProgress += body
                MockResponse().setResponseCode(204)
            }
            path == "/api/play/input/in-1/direct" -> {
                val bytes = requireNotNull(FakeServer::class.java.getResourceAsStream("/trailer-sample.mp4")).use { it.readBytes() }
                MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(bytes))
            }
            else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
        }
    }

    private fun catalogPage(query: String): MockResponse {
        val params = query.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val prefix = when (params["genre"]) {
            "g1" -> "Drama"
            "g2" -> "Space"
            else -> "Shelf"
        }
        // The first page, one with nothing in it, then the rest.
        val (from, next) = when (params["cursor"]) {
            null -> 1 to "p1"
            "p1" -> 0 to "p2"
            else -> params["cursor"]!!.drop(1).toInt().let { n -> (n - 1) * 30 + 1 to "p${n + 1}" }
        }
        val items = if (from == 0) IntRange.EMPTY else from..minOf(from + 29, catalogCount)
        val cursor = next.takeIf { from == 0 || items.last < catalogCount }
        val rows = items.joinToString(",") { n ->
            """{"ref":"t-$n","title":"$prefix $n","year":${2020 + n % 7},"poster":"/api/images/local/shelf$n/poster","badges":["${if (n % 3 == 0) "1080p" else "4K"}"]}"""
        }
        return json("""{"items":[$rows]${cursor?.let { ""","cursor":"$it"""" }.orEmpty()}}""")
    }

    /** A card's `step`, `run` and `cancel`. */
    private fun card(call: String, ref: String): MockResponse = when (call) {
        "step" -> json(
            """{"title":"Quality","rows":[{"ref":"c-idle:1080","label":"1080p","detail":"about 450 MB","current":true,"final":true},""" +
                """{"ref":"c-idle:720","label":"720p","final":true}]}""",
        )
        "run" -> if (refuseCardRun) {
            json("""{"error":"Not enough free space"}""").setResponseCode(409)
        } else {
            cardStates[ref.substringBefore(':')] = """{"active":true,"fraction":0.7,"text":"Downloading 70%","cancel":true}"""
            json("""{"done":"Download started"}""")
        }
        "cancel" -> {
            cardStates[ref] = """{"active":false}"""
            json("""{"done":"Cancelled"}""")
        }
        else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
    }

    /** `state?ref=`: what [cardStates] says of the card, else what its sample card says (nothing for most). */
    private fun cardState(ref: String): MockResponse {
        val state = cardStates[ref] ?: SAMPLE_CARD_STATES[ref]
        return json("""{"ways":{${state?.let { """"$CARD_WAY":$it""" }.orEmpty()}}}""")
    }

    /** The `play` answer of a run: an MP4 the addon serves under its session [session], with one subtitle. */
    private fun directPlay(session: String, quality: String? = null): String {
        val options = if (wayQualities) """["1080p","720p"]""" else """["1080p"]"""
        val ref = if (wayQualities) ""","ref":"again-ref"""" else ""
        return """{"play":{"mode":"stream","kind":"mp4","url":"/api/addons/alpha/x/media/$session/video.mp4","startSec":0,"durationMs":30000,"audio":[],"audioIndex":-1,
            "subtitles":[{"index":0,"lang":"en","label":"English","codec":"webvtt","external":true,"url":"/api/addons/alpha/x/media/$session/subs/0.vtt"}],
            "quality":{"options":$options,"current":"${quality ?: "1080p"}"},"session":"$session","progress":{"path":"x/app/progress","every":3}$ref}}"""
    }

    /**
     * A WAV file of [seconds] of silence (8 kHz, one channel, A-law). A-law because Robolectric has no decoder for it: the
     * player then keeps time by the clock, while a sound it can "play" is over as fast as it is read.
     */
    private fun silence(seconds: Int): Buffer {
        val size = seconds * 8_000
        return Buffer().writeUtf8("RIFF").writeIntLe(36 + size).writeUtf8("WAVEfmt ").writeIntLe(16).writeShortLe(6).writeShortLe(1)
            .writeIntLe(8_000).writeIntLe(8_000).writeShortLe(1).writeShortLe(8).writeUtf8("data").writeIntLe(size)
            .write(ByteArray(size) { 0xD5.toByte() })
    }

    /** `POST /api/trailers/{key}/play` and the MP4 it points at (a 30 s 160x90 clip, `mk` required). */
    private fun trailer(method: String, path: String, query: String): MockResponse {
        val play = Regex("/api/trailers/([A-Za-z0-9_-]+)/play").matchEntire(path)
        if (play != null && method == "POST") {
            val key = play.groupValues[1]
            if (key !in PLAYABLE_TRAILERS) return MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
            return when (trailerPlay) {
                TrailerPlay.Failed -> MockResponse().setResponseCode(502).setBody("""{"error":"Could not fetch the trailer."}""")
                TrailerPlay.BusyOnce -> if (busyAnswered.compareAndSet(false, true)) {
                    MockResponse().setResponseCode(503).setHeader("Retry-After", "1").setBody("""{"error":"busy"}""")
                } else {
                    json("""{"url":"/api/trailers/$key.mp4?mk=test-mk","durationMs":30000}""")
                }
                TrailerPlay.Ready -> json("""{"url":"/api/trailers/$key.mp4?mk=test-mk","durationMs":30000}""")
            }.setBodyDelay(trailerPlayDelayMs, TimeUnit.MILLISECONDS)
        }
        if (path.endsWith(".mp4") && "mk=test-mk" in query) return clipResponse()
        return MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
    }

    /** One offer of `alpha`'s way [way] as the server ranks it. */
    fun offerJson(
        ref: String,
        resolution: Int = 1080,
        voice: String = "Dubbed",
        label: String = "Source",
        hdr: Boolean = false,
        start: String = "now",
        way: String = "watch",
        /** Plays while it is fetched, in the series' habitual voice. */
        liveInHabit: Boolean = false,
    ): String = """{"addonId":"alpha","label":"$label","way":"$way","ref":"$ref","class":$resolution,"plays":"yes","start":"$start","hdr":$hdr,"voice":"$voice"""" +
        (if (liveInHabit) ""","live":true,"habit":true""" else "") + "}"

    /** An offers answer of [offers] (see [offerJson]); [lacking]: the series' habitual voice none of them is in. */
    fun offersAnswer(vararg offers: String, more: Boolean = false, lacking: String? = null): String {
        val habit = if (lacking == null) "" else ""","habit":{"voice":"$lacking","here":false}"""
        return """{"offers":[${offers.joinToString(",")}],"more":$more$habit}"""
    }

    /** The answers of [mediaLibrary]; null: not one of its paths. */
    private fun media(path: String): MockResponse? {
        if (path.matches(Regex("/api/comics/\\d+/page/\\d+"))) return image(path)
        val sample = when {
            path == "/api/music/home" -> "music-home"
            path == "/api/music/genres" -> "music-genres"
            path == "/api/music/songs" -> "music-songs"
            path == "/api/music/albums" -> "music-albums"
            path.startsWith("/api/music/albums/") -> "music-album"
            path.startsWith("/api/music/artists/") -> "music-artist"
            path == "/api/music/playlists" -> "playlists"
            path.startsWith("/api/music/playlists/") -> "playlist"
            path.endsWith("/lyrics") -> "music-lyrics"
            path == "/api/books/home" -> "books-home"
            path == "/api/books/21" -> "book-comic-volume"
            path == "/api/books/20" -> "book-comic"
            path.startsWith("/api/books/") -> "book-audiobook"
            path.matches(Regex("/api/comics/\\d+/pages")) -> "comic-pages"
            else -> return null
        }
        val answer = apiSample(sample)
        // The sample's pages are 800 by 1200.
        return json(if (sample == "comic-pages") answer.replace("1200", "${comicPageSize.second}").replace("800", "${comicPageSize.first}") else answer)
    }

    private fun channels(guide: Boolean): String {
        val start = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS)
        fun program(channel: Int, hour: Int) =
            """{"id":"$channel-$hour","itemId":${100 + hour},"kind":"movie","title":"Programme $hour","start":"${start.plusSeconds(3600L * hour)}","end":"${start.plusSeconds(3600L * (hour + 1))}"}"""
        return (1..channelCount).joinToString(",", """{"canCreate":true,"canManage":true,"channels":[""", "]}") { channel ->
            """{"id":$channel,"number":$channel,"name":"Channel $channel","category":"Films","auto":true,"enabled":true,"favorite":${channel == 2},""" +
                (if (guide) """"programs":[${(0..5).joinToString(",") { program(channel, it) }}]""" else """"now":${program(channel, 0)},"next":${program(channel, 1)}""") + "}"
        }
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun image(path: String): MockResponse {
        val bytes = images.getOrPut(path) { render(path) }
        return MockResponse()
            .setHeader("Content-Type", "image/png")
            .setHeader("Cache-Control", "private, max-age=604800")
            .setBody(Buffer().write(bytes))
    }

    /** A PNG in a colour of its own with the last path segment as a label. */
    private fun render(path: String): ByteArray {
        if (path.endsWith("/logo")) return renderLogo()
        val portrait = path.endsWith("/poster") || path.contains("/cast/")
        val (w, h) = if (path.startsWith("/api/comics/")) comicPageSize else if (portrait) 200 to 300 else 480 to 270
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val hue = ((path.hashCode().toLong() * 2654435761L) ushr 8).mod(360L).toFloat()
        canvas.drawColor(Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.62f)))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = h / 5f
            textAlign = Paint.Align.CENTER
        }
        val label = java.net.URLDecoder.decode(path.substringAfterLast('/'), "UTF-8").take(10)
        canvas.drawText(label, w / 2f, h / 2f + paint.textSize / 3, paint)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    /** A title logo: white type on nothing (transparent), 4 : 1 like a wordmark, so it is wider than any box it is put in. */
    private fun renderLogo(): ByteArray {
        val bitmap = Bitmap.createBitmap(LOGO_WIDTH, LOGO_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textSize = LOGO_HEIGHT * 0.62f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("TEST SHOW", LOGO_WIDTH / 2f, LOGO_HEIGHT * 0.72f, paint)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    // A separate history has its own Continue Watching: what this device watched.
    private val continueCards: String
        get() {
            val own = if (deviceHistory != null) {
                movieCard(MOVIE_ID + 10, progress = 0.6)
            } else {
                "${episodeCard(EPISODE_IDS[1], 1, 2, progress = 0.4)},${movieCard(MOVIE_ID, progress = 0.3)}"
            }
            return if (onlineHome) "$onlineCards,$own" else own
        }

    /** The addon's own place in a film off the library, and Anna's in a show (a card of the Family's Continue, with its `viewer`). */
    private val onlineCards: String
        get() = listOf(
            """{"id":0,"kind":"movie","title":"Far Away Film","subtitle":"0:10:00","tmdbKind":"movie","tmdbId":$OUTSIDE_TMDB,"resumeSec":600,"addonId":"alpha",
                "key":"addon:alpha:movie-$OUTSIDE_TMDB","poster":"/api/images/local/outside/poster","backdrop":"/api/images/local/outside/backdrop"}""",
            """{"id":0,"kind":"series","title":"Far Away Show","subtitle":"Anna · 0:43","tmdbKind":"series","tmdbId":$OUTSIDE_SERIES_TMDB,"season":1,"episode":2,"addonId":"alpha",
                "key":"addon:alpha:series-$OUTSIDE_SERIES_TMDB","poster":"/api/images/local/outside/poster","backdrop":"/api/images/local/outside/backdrop",
                "viewer":{"userId":2,"name":"Anna","avatar":"grad-2","positionMs":43000}}""",
        ).joinToString(",")

    /**
     * «Вышло новое» as the server sends it: a followed title in the library is its own card; one off the library is the
     * TMDB title with id 0, so two of them share kind and id (the apps crashed on that repeated key).
     */
    private val trackedCards: String
        get() = listOf(
            seriesCard(),
            """{"id":0,"kind":"series","title":"Far Away Show","subtitle":"S2 · E1","tmdbKind":"series","tmdbId":9001,"season":2,"episode":1}""",
            """{"id":0,"kind":"series","title":"Another Far Show","subtitle":"S1 · E3","tmdbKind":"series","tmdbId":9002,"season":1,"episode":3}""",
            """{"id":0,"kind":"movie","title":"Far Away Film","tmdbKind":"movie","tmdbId":9003}""",
        ).joinToString(",")

    private fun home(): String = """
        {"hero":[${seriesCard()}],
         "shelves":[
           {"id":"continue","title":"Continue Watching","cards":[$continueCards]},
           {"id":"tracked-new","title":"New Releases","cards":[$trackedCards]},
           {"id":"recent-series","title":"New Series","cards":[${seriesCard()}]},
           {"id":"recent-movies","title":"New Movies","cards":[${(0 until 6).joinToString(",") { movieCard(MOVIE_ID + it, watched = it % 3 == 1) }}]}
         ]}
    """.trimIndent()

    private fun movies(): String =
        """{"items":[${(0 until MOVIE_COUNT).joinToString(",") { movieCard(MOVIE_ID + it, watched = it % 4 == 1) }}],"total":$MOVIE_COUNT}"""

    private fun shows(): String =
        """{"items":[${(0 until SHOW_COUNT).joinToString(",") { i -> if (i == 0) seriesCard() else seriesCard(SERIES_ID + 100 + i, "Show ${i + 1}", watched = i % 5 == 2) }}],"total":$SHOW_COUNT}"""

    private fun movieCard(id: Long, progress: Double = 0.0, watched: Boolean = false) =
        """{"id":$id,"kind":"movie","title":"Movie ${id - MOVIE_ID + 1}","year":${2000 + (id % 20)},
            "poster":"/api/images/local/$id/poster","backdrop":"/api/images/local/$id/backdrop","progress":$progress,
            "badges":["1080p"]${if (watched) ""","watched":true""" else ""}}"""

    private fun seriesCard(id: Long = SERIES_ID, title: String = "The Test Show", watched: Boolean = false) =
        """{"id":$id,"kind":"series","title":"$title","year":2021,"poster":"/api/images/local/$id/poster",
            "backdrop":"/api/images/local/$id/backdrop"${logoField(id)}${if (watched) ""","watched":true""" else ""}}"""

    /** The `"logo"` key of a series card or page: the series' logo when [logos] is on. */
    private fun logoField(id: Long) = if (logos) ""","logo":"/api/images/local/$id/logo"""" else ""

    private fun episodeCard(id: Long, season: Int, number: Int, progress: Double = 0.0, watched: Boolean = false, guide: Boolean = false) =
        """{"id":$id,"kind":"episode","title":"Episode $number","subtitle":"The Test Show · S$season:E$number",
            "poster":"/api/images/local/$SERIES_ID/poster","backdrop":"/api/images/local/$SERIES_ID/backdrop",
            "thumb":"/api/images/frame/$id","progress":$progress,"seriesId":$SERIES_ID,
            ${if (guide) """"seasonNo":$season,"episodeNo":$number,"durationMs":2700000,"overview":"What happens in episode $number.",""" else """"season":$season,"episode":$number,"""}
            "watched":$watched}"""

    private fun item(id: Long): String = when (id) {
        SERIES_ID -> """
            {"id":$SERIES_ID,"kind":"series","title":"The Test Show","year":2021,"poster":"/api/images/local/$SERIES_ID/poster",
             ${if (addons || animeSeasons) """"tmdbId":$SERIES_TMDB,""" else ""}
             "backdrop":"/api/images/local/$SERIES_ID/backdrop"${logoField(SERIES_ID)},"overview":"${if (longHeader) "A test series about testing things on a television, told at length. ".repeat(8) else "A test series about testing things on a television."}"${if (longHeader) ""","originalTitle":"The Original Test Show"""" else ""},
             "genres":["Drama","Comedy"],"rating":"16+","cast":${cast()},
             "seasons":[
               {"id":${SERIES_ID + 1},"number":1,"title":"Season 1","episodes":[
                 ${seasonOne.mapIndexed { i, e -> episodeCard(e, 1, i + 1, progress = if (i == 1) 0.4 else 0.0, watched = i == 0, guide = true) }.joinToString(",")}
               ]},
               {"id":${SERIES_ID + 2},"number":2,"title":"Season 2","episodes":[
                 ${EPISODE_IDS.drop(4).mapIndexed { i, e -> episodeCard(e, 2, i + 1, guide = true) }.joinToString(",")}
               ]}
             ],
             "next":${episodeCard(EPISODE_IDS[1], 1, 2, progress = 0.4, guide = true)}}
        """.trimIndent()
        in EPISODE_IDS, in MORE_EPISODES..MORE_EPISODES + 99 -> """{"id":$id,"kind":"episode","title":"Episode","seriesId":$SERIES_ID,"files":[{"id":${id + 1000},"durationMs":2700000,"audio":$audioJson}]}"""
        else -> """
            {"id":$id,"kind":"movie","title":"Movie ${id - MOVIE_ID + 1}","year":2019,"poster":"/api/images/local/$id/poster",
             ${if (addons) """"tmdbId":${MOVIE_TMDB + (id - MOVIE_ID)},""" else ""}
             "backdrop":"/api/images/local/$id/backdrop","overview":"A test movie.","genres":["Adventure"],"runtime":104,
             "cast":${cast()},"files":[{"id":${id + 1000},"durationMs":6240000,"audio":[],"subs":[]}],"actions":{"play":true}}
        """.trimIndent()
    }

    private fun trailers(id: Long): String = when (id) {
        MOVIE_ID -> """{"trailers":[
            {"name":"Official Trailer","site":"YouTube","key":"movieTrailer1","type":"Trailer","lang":"en","official":true,"url":"https://www.youtube.com/watch?v=movieTrailer1","play":"/api/trailers/movieTrailer1/play"},
            {"name":"Teaser","site":"YouTube","key":"movieTeaser2","type":"Teaser","lang":"en","official":true,"url":"https://www.youtube.com/watch?v=movieTeaser2"}]}"""
        SERIES_ID -> """{"trailers":[{"name":"Season 1 Trailer","site":"YouTube","key":"seriesTrailer","type":"Trailer","lang":"en","official":true,"url":"https://www.youtube.com/watch?v=seriesTrailer","play":"/api/trailers/seriesTrailer/play"}]}"""
        else -> """{"trailers":[]}"""
    }

    companion object {
        const val SERVER_ID = "fedcba9876543210fedcba9876543210"
        /** The size of a logo picture: 4 : 1. */
        private const val LOGO_WIDTH = 800
        private const val LOGO_HEIGHT = 200

        const val SERIES_ID = 500L
        const val MOVIE_ID = 100L
        /** TMDB ids: the library movie 100 (its neighbours follow by offset), the series, and a title off the library. */
        const val MOVIE_TMDB = 603L
        const val SERIES_TMDB = 1399L
        const val OUTSIDE_TMDB = 9001L

        /** A series the addon's search finds that is not in the library. */
        const val OUTSIDE_SERIES_TMDB = 9002L

        /** A movie a kid profile may not ask for (above its age limit). */
        const val BLOCKED_TMDB = 9009L
        private const val SEARCH_HOLD_SEC = 15L

        /** The way of the addon's search cards. */
        private const val CARD_WAY = "fetch"

        private val SAMPLE_CARD_STATES = mapOf(
            "c-busy" to """{"active":true,"fraction":0.4,"text":"Downloading 40%","cancel":true}""",
            "c-error" to """{"active":false,"text":"This clip is not available"}""",
        )

        /** The addon's answer to a link: four good cards (idle, working, in the library, failed) among broken ones. */
        private val CARDS_SEARCH = """{"titles":[],"cards":[
            {"ref":"c-idle","way":"fetch","label":"Download","title":"A very long clip title that has to wrap onto a second line and then be cut off at the very end","detail":"Sample channel · 12:34","poster":"/api/images/local/41/poster","extra":true},
            {"ref":"c-busy","way":"fetch","label":"Download","title":"Second clip","detail":"Sample channel · 1:02:03","state":{"active":true,"fraction":0.4,"text":"Downloading 40%","cancel":true}},
            {"ref":"c-have","way":"fetch","label":"Download","title":"Third clip","detail":"Already in the library","libraryItemId":42},
            {"ref":"c-error","way":"fetch","label":"Download","title":"Fourth clip","state":{"active":false,"text":"This clip is not available"}},
            "junk", 7, null,
            {"way":"fetch","label":"Download","title":"No ref"},
            {"ref":"c-noway","label":"Download","title":"No way"},
            {"ref":"c-blank","way":"fetch","label":"  ","title":"Blank label"},
            {"ref":"c-number","way":"fetch","label":"Download","title":7},
            {"ref":"c-idle","way":"fetch","label":"Download","title":"Same ref again"}
        ]}""".trimIndent()

        const val MOVIE_COUNT = 23
        const val SHOW_COUNT = 30
        val EPISODE_IDS = (601L..606L).toList()

        /** The id of episode `n` past the fourth of a [longSeason] is this plus `n`. */
        private const val MORE_EPISODES = 700L

        /** Trailers listed with `play`; the movie's teaser has none (an older server: embedded player). */
        val PLAYABLE_TRAILERS = setOf("movieTrailer1", "seriesTrailer")
        private const val ME = """{"id":1,"name":"Alex","avatar":"grad-3","hasPassword":false,"isAdmin":true,"isKid":false}"""
        private val CAST = """[
            {"name":"Ada Lovelace","character":"The Countess","photo":"/api/images/cast/Ada%20Lovelace"},
            {"name":"Alan Turing","character":"The Mathematician","photo":"/api/images/cast/Alan%20Turing"},
            {"name":"Grace Hopper","character":"The Admiral"},
            {"name":"Edsger Dijkstra","character":"The Professor","photo":"/api/images/cast/Edsger%20Dijkstra"},
            {"name":"Barbara Liskov","character":"The Engineer","photo":"/api/images/cast/Barbara%20Liskov"},
            {"name":"Donald Knuth","character":"The Author","photo":"/api/images/cast/Donald%20Knuth"}
        ]""".trimIndent()
    }
}

/** An answer of a real server kept in `core/src/test/resources/api-samples`, by its name there. */
fun apiSample(name: String): String =
    requireNotNull(FakeServer::class.java.getResourceAsStream("/api-samples/$name.json")) { "no sample $name" }.use { it.readBytes().decodeToString() }
