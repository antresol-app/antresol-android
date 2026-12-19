package app.antresol.mobile.together

import android.content.Context
import app.antresol.core.together.BALANCE_KEY
import app.antresol.core.together.clampBalance
import app.antresol.ui.together.TogetherBalanceStore

/** This device's film/voices balance in SharedPreferences (`together.balance`); not synced to the server or to the others. */
class TogetherBalancePrefs(context: Context) : TogetherBalanceStore {
    private val prefs = (context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun load(): Double? =
        if (prefs.contains(BALANCE_KEY)) clampBalance(prefs.getFloat(BALANCE_KEY, 0.5f).toDouble()) else null

    override fun save(balance: Double) {
        prefs.edit().putFloat(BALANCE_KEY, clampBalance(balance).toFloat()).apply()
    }

    private companion object {
        const val FILE = "antresol_together"
    }
}
