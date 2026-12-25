package app.antresol.ui.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * «Dolby Vision»: films with an HDR10 base layer go to the device's Dolby Vision decoder instead of
 * playing as HDR10 (see [baseLayerFirst]). This device's choice, not the profile's, and off by
 * default: whether the picture is right depends on the box, its settings and the TV together. Only
 * a device with such a decoder on a screen that takes Dolby Vision is asked ([available]).
 */
object DolbyVision {
    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY, false)

    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY, on).apply()

    /** Reads the codec list on first use: call off the main thread. */
    fun available(context: Context): Boolean = displayTakesIt(context) && DeviceCaps.hasDolbyVisionDecoder()

    /** What a new player does; the TV may have been changed since the choice was made. */
    internal fun plays(context: Context): Boolean = enabled(context) && displayTakesIt(context)

    @Suppress("DEPRECATION") // the per-mode list that replaces it (API 34) is empty on many TV devices
    private fun displayTakesIt(context: Context): Boolean = runCatching {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in display.hdrCapabilities.supportedHdrTypes
    }.getOrDefault(false)

    private fun prefs(context: Context) = context.getSharedPreferences("playback_device", Context.MODE_PRIVATE)

    private const val KEY = "dolby_vision"
}
