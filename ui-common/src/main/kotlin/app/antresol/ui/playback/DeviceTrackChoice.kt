package app.antresol.ui.playback

import android.content.Context
import android.content.SharedPreferences

/**
 * The languages picked last on this device ([app.antresol.core.playback.TrackPicker.langKey]; subtitles "": off), as the
 * web player keeps them: they count only while the profile keeps the household's languages.
 */
internal class DeviceTrackChoice(context: Context) {
    private val prefs: SharedPreferences by lazy { context.getSharedPreferences("antresol_tracks", Context.MODE_PRIVATE) }

    var audio: String?
        get() = prefs.getString(AUDIO, null)
        set(value) = prefs.edit().putString(AUDIO, value).apply()

    var subtitle: String?
        get() = prefs.getString(SUBTITLE, null)
        set(value) = prefs.edit().putString(SUBTITLE, value).apply()

    private companion object {
        const val AUDIO = "audio"
        const val SUBTITLE = "subtitle"
    }
}
