package app.antresol.mobile.reader

import android.content.Context
import app.antresol.core.reading.UnsentPlace
import app.antresol.core.reading.UnsentPlaces
import kotlinx.serialization.json.Json

private const val FILE = "antresol_reader_places"

/** The unsent places of the profile [owner] (`serverId/userId`), kept on this device until the server has them. */
class StoredPlaces(context: Context, owner: String) : UnsentPlaces() {
    private val stored = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val prefix = "$owner/"

    override fun load(bookId: Long): UnsentPlace? = stored.getString(prefix + bookId, null)?.let {
        runCatching { Json.decodeFromString<UnsentPlace>(it) }.getOrNull()
    }

    override fun save(bookId: Long, place: UnsentPlace) {
        stored.edit().putString(prefix + bookId, Json.encodeToString(UnsentPlace.serializer(), place)).apply()
    }

    override fun remove(bookId: Long) {
        stored.edit().remove(prefix + bookId).apply()
    }

    override fun books(): List<Long> = stored.all.keys.mapNotNull { if (it.startsWith(prefix)) it.removePrefix(prefix).toLongOrNull() else null }
}
