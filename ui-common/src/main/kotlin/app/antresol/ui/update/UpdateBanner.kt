package app.antresol.ui.update

import android.content.Context

/** What the «Доступно обновление» banner (phone) and card (TV) show. */
sealed interface UpdateBanner {
    data object Hidden : UpdateBanner

    /**
     * «Доступно обновление» [Обновить] [Позже]; a [required] one (Play priority ≥ 4) has no «Позже» and opens the full-screen
     * flow. [versionName] is known for a release the server told of («Доступно обновление (1.0.0 · 93)»); [fromGitHub]: the
     * app was not installed from Google Play, «Обновить» opens the GitHub release.
     */
    data class Available(
        val versionCode: Int,
        val required: Boolean,
        val versionName: String? = null,
        val fromGitHub: Boolean = false,
    ) : UpdateBanner

    /** «Загружается обновление…», [fraction] 0..1 or null while unknown (Play's flexible update, phone). */
    data class Downloading(val fraction: Float?) : UpdateBanner

    /** «Обновление загружено» [Перезапустить] (Play's flexible update, phone). */
    data object Downloaded : UpdateBanner
}

/** The version code whose banner the viewer put off with «Позже». */
interface DismissedUpdate {
    var versionCode: Int
}

/** [DismissedUpdate] in the app's private preferences. */
class PrefsDismissedUpdate(context: Context) : DismissedUpdate {
    private val prefs = context.getSharedPreferences("antresol_app_update", Context.MODE_PRIVATE)
    override var versionCode: Int
        get() = prefs.getInt(KEY, 0)
        set(value) = prefs.edit().putInt(KEY, value).apply()

    private companion object {
        const val KEY = "dismissed_version_code"
    }
}
