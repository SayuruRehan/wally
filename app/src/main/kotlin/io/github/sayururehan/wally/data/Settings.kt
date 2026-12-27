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
    /** Point out double charges, price rises and unusually large payments. */
    val paymentAlerts: Boolean,
)

class Settings(context: Context) {
    private val sp = context.getSharedPreferences("wally", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Prefs(
            sp.getBoolean("countCash", true), sp.getBoolean("checkUpdates", true), sp.getBoolean("convertForeign", true),
            sp.getString("bankCharge", null)?.toDoubleOrNull() ?: Rates.DEFAULT_CHARGE, sp.getInt("startDay", 1), sp.getBoolean("paymentAlerts", true),
        ),
    )
    val prefs: StateFlow<Prefs> = state

    fun save(p: Prefs) {
        sp.edit {
            putBoolean("countCash", p.countCash); putBoolean("checkUpdates", p.checkUpdates)
            putBoolean("convertForeign", p.convertForeign); putString("bankCharge", p.bankCharge.toString())
            putInt("startDay", p.startDay); putBoolean("paymentAlerts", p.paymentAlerts)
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

    /** Ids of payment alerts the user has already been told about. */
    var announced: Set<String>
        get() = sp.getStringSet("announced", null).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("announced", v) }

    private val dismissedState = MutableStateFlow(sp.getStringSet("dismissed", null).orEmpty().toSet())
    /** Ids of payment alerts the user has marked as fine. */
    val dismissed: StateFlow<Set<String>> = dismissedState

    fun dismiss(id: String) {
        // Alerts only cover two weeks, so older ids can go. The third part of an id is the payment's time.
        val old = System.currentTimeMillis() - 30 * 86_400_000L
        val ids = dismissedState.value.filter { (it.split(":").getOrNull(2)?.toLongOrNull() ?: 0) > old }.toSet() + id
        sp.edit { putStringSet("dismissed", ids) }
        dismissedState.value = ids
    }

    /** Set if the user said no to notifications on the Home screen. */
    var skippedNotifications: Boolean
        get() = sp.getBoolean("skippedNotifications", false)
        set(v) = sp.edit { putBoolean("skippedNotifications", v) }

    var updateCheckedAt: Long
        get() = sp.getLong("updateCheckedAt", 0)
        set(v) = sp.edit { putLong("updateCheckedAt", v) }

    /** Banks whose old messages have been imported. Before version 0.5 there was only one. */
    var banksRead: Set<String>
        get() = sp.getStringSet("banksRead", null)?.toSet() ?: if (scannedTo > 0) setOf("Commercial Bank") else emptySet()
        set(v) = sp.edit { putStringSet("banksRead", v) }

    /** Set if the user chose to use the app without SMS access. */
    var skippedSms: Boolean
        get() = sp.getBoolean("skippedSms", false)
        set(v) = sp.edit { putBoolean("skippedSms", v) }
}
