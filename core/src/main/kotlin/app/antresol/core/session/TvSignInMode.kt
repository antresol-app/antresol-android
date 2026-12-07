package app.antresol.core.session

/**
 * «Вход на ТВ», the server's setting for how a TV switches profiles (`GET /api/auth/tv-signin`).
 *
 * - [Legacy]: a server from before the setting (it answered 404): today's behaviour, like [Ask].
 * - [Ask]: a profile with a password is confirmed (QR or password) at every switch into it; its token is revoked when
 *   the TV leaves it.
 * - [Remember]: the TV keeps every profile's token and switches without asking, except from a kid's profile into a
 *   grown-up's one.
 */
enum class TvSignInMode {
    Legacy,
    Ask,
    Remember,
    ;

    /** How [SessionState.lastMode] keeps it. */
    val key: String get() = name.lowercase()

    companion object {
        /** The mode [key] names, null for none (never recorded, or an unknown word). */
        fun of(key: String?): TvSignInMode? = entries.firstOrNull { it.key == key }
    }
}
