package app.antresol.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/** Where this install came from, and the way to its Play page. */
object InstallOrigin {
    /** The Google Play Store app. */
    const val PLAY_STORE = "com.android.vending"

    /**
     * True when Google Play installed this app. An APK from GitHub, another store or `adb install` is not: Play cannot
     * update those, so their «Обновить» opens the GitHub release and the in-app update library is never asked.
     */
    fun isFromPlay(context: Context): Boolean = installer(context) == PLAY_STORE

    fun installer(context: Context): String? = runCatching {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(context.packageName)
        }
    }.getOrNull()

    /** The public Android repository's releases: where an install not from Play gets its updates. */
    const val GITHUB_RELEASES = "https://github.com/antresol-app/antresol-android/releases/latest"

    /**
     * Where this install gets a newer version: the Play page for an install from Play; otherwise [releasePage] (a GitHub
     * release page), or the repository's latest release.
     */
    fun openUpdatePage(context: Context, releasePage: String? = null) {
        if (isFromPlay(context)) {
            openStorePage(context)
            return
        }
        val url = releasePage?.takeIf { it.startsWith("https://github.com/") } ?: GITHUB_RELEASES
        open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** Opens the app's page in the Play Store app, or on the web where there is none. */
    fun openStorePage(context: Context) {
        val id = context.packageName
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage(PLAY_STORE)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))
        for (intent in listOf(market, web)) if (open(context, intent)) return
    }

    private fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
