package app.antresol.ui.cache

import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.antresol.core.cache.JsonCache
import app.antresol.ui.R
import coil.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** The folder of the app's [JsonCache] under its cache directory. */
const val JSON_CACHE_DIR = "api"

/**
 * «Кэш» in Settings: how much the kept answers of the main screens ([JsonCache]) and the pictures (Coil's disk cache)
 * take, and «Очистить кэш», which empties both (and the pictures held in memory). Nothing else is touched: sign-ins,
 * settings, downloaded books stay.
 */
class CacheModel(
    private val json: JsonCache?,
    private val imageBytes: suspend () -> Long,
    private val clearImages: suspend () -> Unit,
) : ViewModel() {
    /** What the caches take, or null until measured. */
    var bytes: Long? by mutableStateOf(null)
        private set

    /** «Очистить кэш» is under way. */
    var clearing: Boolean by mutableStateOf(false)
        private set

    fun refresh() {
        viewModelScope.launch { bytes = measure() }
    }

    fun clear() {
        if (clearing) return
        clearing = true
        viewModelScope.launch {
            try {
                runCatching { json?.clear() }
                runCatching { clearImages() }
                bytes = measure()
            } finally {
                clearing = false
            }
        }
    }

    private suspend fun measure(): Long =
        runCatching { json?.sizeBytes() ?: 0L }.getOrDefault(0L) + runCatching { imageBytes() }.getOrDefault(0L)

    companion object {
        /** The model for the app's [json] cache and the pictures of [images] (the app's Coil loader). */
        fun of(json: JsonCache?, images: () -> ImageLoader): CacheModel = CacheModel(
            json = json,
            imageBytes = { withContext(Dispatchers.IO) { images().diskCache?.size ?: 0L } },
            clearImages = {
                val loader = images()
                withContext(Dispatchers.IO) { loader.diskCache?.clear() }
                loader.memoryCache?.clear()
            },
        )
    }
}

/** «85 МБ»: whole megabytes, one decimal under ten («0,4 МБ»), in the interface's language. */
fun cacheSizeText(bytes: Long, resources: Resources): String {
    val mb = bytes / (1024.0 * 1024.0)
    val locale: Locale = resources.configuration.locales[0] ?: Locale.getDefault()
    val number = when {
        bytes == 0L -> "0"
        mb < 10 -> String.format(locale, "%.1f", mb)
        else -> String.format(locale, "%.0f", mb)
    }
    return resources.getString(R.string.settings_cache_size, number)
}
