package io.github.sayururehan.wally.data

import android.content.Context
import androidx.core.content.edit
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
)

class Settings(context: Context) {
    private val sp = context.getSharedPreferences("wally", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Prefs(
            sp.getBoolean("countCash", true), sp.getBoolean("checkUpdates", true), sp.getBoolean("convertForeign", true),
            sp.getString("bankCharge", null)?.toDoubleOrNull() ?: Rates.DEFAULT_CHARGE,
        ),
    )
    val prefs: StateFlow<Prefs> = state

    fun save(p: Prefs) {
        sp.edit {
            putBoolean("countCash", p.countCash); putBoolean("checkUpdates", p.checkUpdates)
            putBoolean("convertForeign", p.convertForeign); putString("bankCharge", p.bankCharge.toString())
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

    var updateCheckedAt: Long
        get() = sp.getLong("updateCheckedAt", 0)
        set(v) = sp.edit { putLong("updateCheckedAt", v) }

    /** Set if the user chose to use the app without SMS access. */
    var skippedSms: Boolean
        get() = sp.getBoolean("skippedSms", false)
        set(v) = sp.edit { putBoolean("skippedSms", v) }
}
