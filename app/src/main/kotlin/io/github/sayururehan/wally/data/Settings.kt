package io.github.sayururehan.wally.data

import android.content.Context
import androidx.core.content.edit
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Rates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Prefs(
    val countCash: Boolean,
    val checkUpdates: Boolean,
    /** Look up exchange rates to estimate foreign payments in rupees. */
    val convertForeign: Boolean,
    /** The percentage the bank adds to the exchange rate. */
    val bankCharge: Double,
    /** The day of the month that the user's month starts on, 1 to 31. */
    val startDay: Int,
)

class Settings(context: Context) {
    private val sp = context.getSharedPreferences("wally", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Prefs(
            sp.getBoolean("countCash", true), sp.getBoolean("checkUpdates", true), sp.getBoolean("convertForeign", true),
            sp.getString("bankCharge", null)?.toDoubleOrNull() ?: Rates.DEFAULT_CHARGE, sp.getInt("startDay", 1),
        ),
    )
    val prefs: StateFlow<Prefs> = state

    fun save(p: Prefs) {
        sp.edit {
            putBoolean("countCash", p.countCash); putBoolean("checkUpdates", p.checkUpdates)
            putBoolean("convertForeign", p.convertForeign); putString("bankCharge", p.bankCharge.toString())
            putInt("startDay", p.startDay)
        }
        state.value = p
    }

    /** Arrival time of the newest inbox message already handled. Zero means import everything. */
    var scannedTo: Long
        get() = sp.getLong("scannedTo", 0)
        set(v) = sp.edit { putLong("scannedTo", v) }

    /** The app version whose vendor clean-up has been applied to stored entries. */
    var cleanedBy: Int
        get() = sp.getInt("cleanedBy", 0)
        set(v) = sp.edit { putInt("cleanedBy", v) }

    /** The highest limit warning (0, 80 or 100) already given for a category in a period. */
    fun warned(c: Category, p: Period): Int =
        sp.getString("warned:${c.name}", null)?.split(":")?.takeIf { it.size == 2 && it[0] == p.start.toString() }?.get(1)?.toIntOrNull() ?: 0

    fun setWarned(c: Category, p: Period, level: Int) = sp.edit { putString("warned:${c.name}", "${p.start}:$level") }

    var updateCheckedAt: Long
        get() = sp.getLong("updateCheckedAt", 0)
        set(v) = sp.edit { putLong("updateCheckedAt", v) }

    /** Set if the user chose to use the app without SMS access. */
    var skippedSms: Boolean
        get() = sp.getBoolean("skippedSms", false)
        set(v) = sp.edit { putBoolean("skippedSms", v) }
}
