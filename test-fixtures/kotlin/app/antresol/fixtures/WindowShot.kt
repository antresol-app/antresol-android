package app.antresol.fixtures

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View

/**
 * [activity]'s window with every window over it, in the order they were opened: a bottom sheet or a dialog is a window of its
 * own, so the activity's view alone shows the page without it. Call on the UI thread.
 */
fun shotOfAllWindows(activity: Activity): Bitmap {
    val page = activity.window.decorView
    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val windows = openWindows()
    (windows.drop(windows.indexOf(page).coerceAtLeast(0))).ifEmpty { listOf(page) }.forEach { view ->
        val at = IntArray(2).also(view::getLocationOnScreen)
        canvas.save()
        canvas.translate(at[0].toFloat(), at[1].toFloat())
        view.draw(canvas)
        canvas.restore()
    }
    return bitmap
}

/** The root views of the process's windows; Android gives no public way to list them. */
private fun openWindows(): List<View> {
    val type = Class.forName("android.view.WindowManagerGlobal")
    val global = type.getMethod("getInstance").invoke(null)
    @Suppress("UNCHECKED_CAST")
    return (type.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<View>).toList()
}
