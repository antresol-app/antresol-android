package app.antresol.core.api

import app.antresol.core.model.About
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The client protocol (the server's docs/apps.md, «Updates of the apps and "too old"»): every call to the server says
 * `X-Antresol-Client: androidtv/1.0.0 proto=1`; a server that no longer serves this level answers `426` with
 * `{"error":"client_too_old"}` (and lists the lowest level of each platform in `/api/about`), and the app shows
 * «Обновите Антресоль» instead of failing call by call.
 */
object ClientProtocol {
    /**
     * The level of the server API this app speaks. Raise it when the app is changed for a server that drops something
     * older apps need, together with that platform's `minClientProto` on the server.
     */
    const val LEVEL = 1

    const val HEADER = "X-Antresol-Client"

    @Volatile
    var platform: String? = null
        private set

    /** The header's value; null until the app said what it is ([identify]). */
    @Volatile
    var header: String? = null
        private set

    private val _tooOld = MutableStateFlow(false)

    /** True once the server said this app is too old (a 426, or `/api/about`'s levels). */
    val tooOld: StateFlow<Boolean> = _tooOld.asStateFlow()

    /** Once at start: [platform] as the server names it ([app.antresol.core.model.DeviceInfo.ANDROID_TV], …). */
    fun identify(platform: String, versionName: String) {
        this.platform = platform
        header = "$platform/$versionName proto=$LEVEL"
    }

    fun reportTooOld() {
        _tooOld.value = true
    }

    /** This app is below its platform's lowest level in [about]. */
    fun isTooOld(about: About): Boolean {
        val min = platform?.let { about.minClientProto[it] } ?: return false
        return LEVEL < min
    }

    /** For tests: as before [identify]. */
    fun resetForTest() {
        platform = null
        header = null
        _tooOld.value = false
    }
}
