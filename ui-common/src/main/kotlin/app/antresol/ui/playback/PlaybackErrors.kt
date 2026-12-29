package app.antresol.ui.playback

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.model.ErrorBody

/** The server's answer the stream failed with, when it was one. */
@get:OptIn(UnstableApi::class)
internal val PlaybackException.httpAnswer: HttpDataSource.InvalidResponseCodeException?
    get() = generateSequence<Throwable>(this) { it.cause }.firstNotNullOfOrNull { it as? HttpDataSource.InvalidResponseCodeException }

/** The server's words when it refused the stream because a kid's time is over (403 `screen_time`), else null. */
@get:OptIn(UnstableApi::class)
internal val PlaybackException.screenTimeRefusal: String?
    get() {
        val answer = httpAnswer?.takeIf { it.responseCode == 403 } ?: return null
        val body = runCatching { AntresolClient.json.decodeFromString<ErrorBody>(answer.responseBody.decodeToString()) }.getOrNull()
        return body?.takeIf { it.code == ApiException.SCREEN_TIME }?.error
    }

/**
 * The stream was refused with a 401: the device session behind its Bearer header or media key was
 * revoked. Streams are fetched outside `AntresolClient`, so the player asks an authenticated call
 * (`me()`) to report it; the session then returns the app to the profile picker.
 */
internal val PlaybackException.isUnauthorized: Boolean get() = httpAnswer?.responseCode == 401

/** A failure that may pass by itself: the network, or a server that is busy or restarting. */
@get:OptIn(UnstableApi::class)
internal val PlaybackException.isPassing: Boolean
    get() {
        val status = httpAnswer?.responseCode
        if (status != null) return status == 408 || status == 429 || status >= 500
        return errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
    }
