package app.antresol.core.together

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.RawResponse
import app.antresol.core.api.awaitRaw
import app.antresol.core.model.ErrorBody
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The server calls of «Смотреть вместе» (`/api/me/together/...`); [AntresolClient.togetherApi] is the real one. Refusals
 * are an [ApiException] with the server's text (`{"error": …}`): 400 (no one chosen, a title that cannot be watched
 * together), 403 (the title or a profile may not be asked, or this profile is not yet in the session), 404 (the session
 * is gone, ended or not this profile's), 409 (the session is full; a joined profile cannot decline), 410 (the
 * invitation is out of date: after 30 minutes), 503 (the server has no voice service).
 */
interface TogetherApi {
    /** Whether the feature is there ([TogetherConfig.available]); a server without it (404, 405) says no. */
    suspend fun config(): TogetherConfig

    /** The profiles that may be asked to watch [itemId] with this one, those who may not with the reason. */
    suspend fun people(itemId: Long): List<TogetherPerson>

    /** Starts a session for [itemId] and asks [invite]; this profile has joined it already. */
    suspend fun create(itemId: Long, invite: List<Long>): TogetherSessionView

    /** The sessions this profile is asked to (for 30 minutes) or in: what the banner shows after the event stream opens. */
    suspend fun mine(): List<TogetherSessionView>

    suspend fun session(id: Long): TogetherSessionView

    /** Comes in: the session as it stands and the voice room's address and token. */
    suspend fun join(id: Long): TogetherJoin

    suspend fun leave(id: Long)

    suspend fun decline(id: Long)

    suspend fun invite(id: Long, users: List<Long>)

    /**
     * Offers [state] (a joined member only); the server keeps it when its [TogetherState.seq] is greater than its own,
     * else answers 409 with its own ([TogetherStateResult.Stale]). A new [TogetherState.itemId] moves everyone on to
     * that title.
     */
    suspend fun putState(id: Long, state: TogetherState): TogetherStateResult

    /**
     * One report of this device's voice ([VoiceDiag]; the server logs it as one line, keeps nothing), every [VOICE_DIAG_EVERY_MS]
     * while in the room. A joined member only (403 otherwise), 429 when sooner than the server's 4 s, 400 for a report that is not one.
     */
    suspend fun diag(id: Long, report: VoiceDiag)

    /** The server's clock in milliseconds. */
    suspend fun clock(): Long
}

/** One round trip to the server's clock, for [estimateOffset]; [localMs] is this device's clock. */
suspend fun TogetherApi.sampleClock(localMs: () -> Long = System::currentTimeMillis): ClockSample {
    val sent = localMs()
    val server = clock()
    val received = localMs()
    return ClockSample(sentMs = sent, serverMs = server, recvMs = received)
}

fun AntresolClient.togetherApi(): TogetherApi = HttpTogetherApi(this)

/**
 * Goes by the client's own OkHttp (its headers, its token) and reports a 401 as the client's calls do; nothing it asks
 * is kept in the client's cache, and its writes do not touch the cache.
 */
private class HttpTogetherApi(private val client: AntresolClient) : TogetherApi {
    private val json = AntresolClient.json

    override suspend fun config(): TogetherConfig = try {
        get("config", TogetherConfig.serializer())
    } catch (e: ApiException) {
        if (e.status == 404 || e.status == 405) TogetherConfig() else throw e
    }

    override suspend fun people(itemId: Long): List<TogetherPerson> =
        get("people", ListSerializer(TogetherPerson.serializer())) { addQueryParameter("item", itemId.toString()) }

    override suspend fun create(itemId: Long, invite: List<Long>): TogetherSessionView =
        decode(
            ok(raw("POST", url(), body(TogetherCreateBody.serializer(), TogetherCreateBody(itemId, invite)))),
            TogetherSessionView.serializer(),
        )

    override suspend fun mine(): List<TogetherSessionView> =
        get(null, ListSerializer(TogetherSessionView.serializer()))

    override suspend fun session(id: Long): TogetherSessionView = get(id.toString(), TogetherSessionView.serializer())

    override suspend fun join(id: Long): TogetherJoin =
        decode(ok(raw("POST", url(id.toString(), "join"), null)), TogetherJoin.serializer())

    override suspend fun leave(id: Long) {
        ok(raw("POST", url(id.toString(), "leave"), null))
    }

    override suspend fun decline(id: Long) {
        ok(raw("POST", url(id.toString(), "decline"), null))
    }

    override suspend fun invite(id: Long, users: List<Long>) {
        ok(raw("POST", url(id.toString(), "invite"), body(TogetherInviteBody.serializer(), TogetherInviteBody(users))))
    }

    override suspend fun putState(id: Long, state: TogetherState): TogetherStateResult {
        val response = raw("PUT", url(id.toString(), "state"), body(TogetherState.serializer(), state))
        if (response.status == 409) {
            // The body of a stale put is the server's own state (it has a seq), not an error text.
            val current = runCatching {
                val element = json.parseToJsonElement(response.body)
                if (element is JsonObject && "seq" in element) json.decodeFromJsonElement(TogetherState.serializer(), element) else null
            }.getOrNull()
            if (current != null) return TogetherStateResult.Stale(current)
        }
        return TogetherStateResult.Accepted(decode(ok(response), TogetherState.serializer()))
    }

    override suspend fun diag(id: Long, report: VoiceDiag) {
        ok(raw("POST", url(id.toString(), "diag"), body(VoiceDiag.serializer(), report)))
    }

    override suspend fun clock(): Long = get("clock", TogetherClock.serializer()).serverMs

    private suspend fun <T> get(
        segment: String?,
        serializer: KSerializer<T>,
        query: HttpUrl.Builder.() -> Unit = {},
    ): T = decode(ok(raw("GET", url(*listOfNotNull(segment).toTypedArray(), query = query), null)), serializer)

    private fun url(vararg segments: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl {
        val builder = client.urls.baseUrl.toHttpUrl().newBuilder()
        listOf("api", "me", "together").plus(segments).forEach { builder.addPathSegment(it) }
        return builder.apply(query).build()
    }

    private fun <T> body(serializer: KSerializer<T>, value: T): RequestBody =
        json.encodeToString(serializer, value).toRequestBody(JSON)

    /** Sends the request as this client's profile; any answer comes back, [ok] refuses the failed ones. */
    private suspend fun raw(method: String, url: HttpUrl, body: RequestBody?): RawResponse {
        val sentToken = client.token
        // OkHttp needs a body for POST and PUT; the server accepts an empty one.
        val effective = body ?: if (method == "GET") null else EMPTY_BODY
        val request = Request.Builder().url(url).method(method, effective).apply {
            if (sentToken != null) header("Authorization", "Bearer $sentToken")
        }.build()
        val response = client.httpClient.newCall(request).awaitRaw()
        if (response.status == 401 && sentToken != null) client.reportUnauthorized(sentToken)
        return response
    }

    private fun ok(response: RawResponse): RawResponse {
        if (response.status in 200..299) return response
        val text = runCatching { json.decodeFromString(ErrorBody.serializer(), response.body) }.getOrNull()
        throw ApiException(
            status = response.status,
            message = text?.error?.takeIf { it.isNotBlank() } ?: "HTTP ${response.status}",
            code = text?.code,
            retryAfterSec = response.headers["Retry-After"]?.trim()?.toLongOrNull(),
        )
    }

    private fun <T> decode(response: RawResponse, serializer: KSerializer<T>): T = try {
        json.decodeFromString(serializer, response.body)
    } catch (e: SerializationException) {
        throw ApiException(status = 200, message = "Unexpected server response: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw ApiException(status = 200, message = "Unexpected server response: ${e.message}")
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val EMPTY_BODY = ByteArray(0).toRequestBody(null)
    }
}
