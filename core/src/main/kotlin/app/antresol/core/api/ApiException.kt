package app.antresol.core.api

import java.io.IOException

/**
 * A non-2xx answer from the server. [message] is the server's localized `error` text
 * (fall back to the HTTP status when the body was not JSON), [code] the optional machine code.
 */
class ApiException(
    val status: Int,
    message: String,
    val code: String? = null,
    val retryAfterSec: Long? = null,
) : IOException(message) {
    val isUnauthorized: Boolean get() = status == 401
    val isNotFound: Boolean get() = status == 404

    /** The profile already holds the maximum number of HLS sessions. */
    val isTooManySessions: Boolean get() = status == 429

    companion object {
        /** The `code` of a 403 for a profile without a password used from outside the home network. */
        const val REMOTE_PASSWORDLESS = "remote-passwordless"

        /** The `code` of a 403 for a kid profile whose time is over («Экранное время»); the message says so to the child. */
        const val SCREEN_TIME = "screen_time"
    }
}

/**
 * An error the whole app answers, not the screen that met it: the session is gone (401, the app goes back to the profile
 * picker), the profile may not be used from here (403 `remote-passwordless`), or the server is out of reach (a transport
 * failure, not an answer). Another page of the same title would meet the same wall, so a failed start does not open one.
 */
val Throwable.isAppWide: Boolean
    get() = when (this) {
        is ApiException -> isUnauthorized || (status == 403 && code == ApiException.REMOTE_PASSWORDLESS)
        is IOException -> true
        else -> false
    }
