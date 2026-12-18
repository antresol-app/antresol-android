package app.antresol.core.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds `Authorization: Bearer`, `Accept-Language`, `X-Vault-Caps`, `X-Antresol-Client` ([ClientProtocol]) and strips
 * `Origin` on requests to the Antresol server only, so the same OkHttpClient can serve Coil and ExoPlayer safely. A `426`
 * of the server marks the app too old ([ClientProtocol.tooOld]).
 *
 * The providers are read on every request, so a sign-in or language change applies at once.
 */
class AntresolHeadersInterceptor(
    private val baseUrl: () -> String?,
    private val token: () -> String?,
    private val language: () -> String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val server = baseUrl()?.toHttpUrlOrNull()
        if (server == null || !request.url.isSameOrigin(server)) return chain.proceed(request)

        val builder = request.newBuilder().removeHeader("Origin")
        if (request.header("Accept-Language") == null) builder.header("Accept-Language", language())
        // This client lists external voice-over files and cleaned tracks (index 2000+, `src`, «Очищено»).
        if (request.header(CAPS_HEADER) == null) builder.header(CAPS_HEADER, CAPS)
        ClientProtocol.header?.let { if (request.header(ClientProtocol.HEADER) == null) builder.header(ClientProtocol.HEADER, it) }
        val bearer = token()
        if (bearer != null && request.header("Authorization") == null && request.url.queryParameter("mk") == null) {
            builder.header("Authorization", "Bearer $bearer")
        }
        val response = chain.proceed(builder.build())
        if (response.code == HTTP_UPGRADE_REQUIRED) ClientProtocol.reportTooOld()
        return response
    }
}

/** The server's answer to an app below its platform's client protocol level. */
private const val HTTP_UPGRADE_REQUIRED = 426

/** What the app understands beyond the first builds; without it the server hides external audio. */
const val CAPS_HEADER = "X-Vault-Caps"
const val CAPS = "external-audio"

/**
 * [CAPS] and "subs-partial": the caller asks again for a subtitle track the server answers partly (marked
 * `X-Vault-Partial`), so the server may answer with the cues so far at once instead of holding the request.
 */
const val CAPS_SUBS_PARTIAL = "$CAPS,subs-partial"

/** Same scheme, host and port: the only URLs that may receive the device token. */
internal fun HttpUrl.isSameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

/** Maps a locale language to what the server understands. The server defaults to Russian. */
object ServerLanguage {
    const val EN = "en"
    const val RU = "ru"

    fun from(languageTag: String): String = if (languageTag.lowercase().startsWith("ru")) RU else EN
}
