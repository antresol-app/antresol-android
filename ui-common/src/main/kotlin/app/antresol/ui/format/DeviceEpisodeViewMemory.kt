package app.antresol.ui.format

import android.content.Context
import android.content.SharedPreferences
import app.antresol.core.library.EpisodeViewMemory
import app.antresol.core.library.GuideView

/**
 * [EpisodeViewMemory] in the device's preferences: per series (kind and TMDB id) the view of its episode guide the
 * viewer left it in. Stays on this device, never sent. Only a title in [GuideView.Tmdb] is stored; the default,
 * [GuideView.Released], removes the entry, so the file holds just the choices that differ.
 */
class DeviceEpisodeViewMemory(context: Context) : EpisodeViewMemory {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun get(kind: String, tmdbId: Long): GuideView = GuideView.of(prefs.getString(key(kind, tmdbId), null))

    override fun set(kind: String, tmdbId: Long, view: GuideView) {
        val edit = prefs.edit()
        if (view == GuideView.Released) edit.remove(key(kind, tmdbId)) else edit.putString(key(kind, tmdbId), view.key)
        edit.apply()
    }

    private fun key(kind: String, tmdbId: Long) = "$kind/$tmdbId"

    private companion object {
        const val FILE = "episode_views"
    }
}
