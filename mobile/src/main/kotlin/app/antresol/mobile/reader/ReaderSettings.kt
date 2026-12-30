package app.antresol.mobile.reader

import android.content.Context
import app.antresol.core.reading.ReaderPrefs
import kotlin.math.roundToInt

/** This device's settings of the book reader. */
class ReaderSettings(context: Context) {
    private val stored = context.applicationContext.getSharedPreferences("antresol_reader", Context.MODE_PRIVATE)
    private val systemFontScale = context.resources.configuration.fontScale

    /** Nothing chosen yet: the size follows the phone's text size. */
    fun load(): ReaderPrefs = stored.getString(KEY, null)?.let(ReaderPrefs::parse)
        ?: ReaderPrefs().scaled(((systemFontScale - 1f) * 10).roundToInt())

    fun save(prefs: ReaderPrefs) {
        stored.edit().putString(KEY, prefs.toJson().toString()).apply()
    }

    private companion object {
        const val KEY = "prefs"
    }
}
