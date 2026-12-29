package app.antresol.core.model

import kotlinx.serialization.Serializable

/** `GET /api/me/screen-time`: what is left of a kid profile's day («Экранное время»). Another profile is not [limited]. */
@Serializable
data class ScreenTime(
    val limited: Boolean = false,
    val video: Category = Category(),
) {
    /** One kind of playback; [remainingSec] is null when nothing limits it. */
    @Serializable
    data class Category(
        val allowed: Boolean = true,
        val remainingSec: Long? = null,
        /** For the child, when it is not [allowed]. */
        val message: String = "",
    )
}
