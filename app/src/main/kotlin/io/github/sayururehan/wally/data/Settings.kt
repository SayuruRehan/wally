package io.github.sayururehan.wally.data

import android.content.Context
import androidx.core.content.edit
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Rates
import io.github.sayururehan.wally.core.SealedFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Theme(val label: String) { SYSTEM("Same as phone"), LIGHT("Light"), DARK("Dark") }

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
    val theme: Theme,
    /** Ask for a fingerprint, face or the phone's PIN before showing anything. */
    val lock: Boolean,
    /** Say when a monthly payment is nearly due. */
    val billReminders: Boolean,
    /** Say when a month is over and its summary is ready. */
    val monthSummary: Boolean,
    /** Show amounts on the home screen widget even while the lock is on. */
    val widgetAmounts: Boolean,
)

/** What the user has already looked at or waved away on Home and Payments. */
data class Seen(
    /** The first day of the last month whose summary was opened or dismissed. */
    val recap: String?,
    /** Home doesn't ask about nameless transfers up to this time. */
    val namesUpTo: Long,
    val delayNote: Boolean,
)

/** How backups are set up, and how the last one went. */
data class BackupState(
    val hasPassword: Boolean,
    /** The folder for weekly backups, as a content URI. Null if they are off. */
    val folder: String?,
    /** When the last backup of either kind was saved. Zero if never. */
    val savedAt: Long,
    val weeklyAt: Long,
    /** True if the last weekly backup couldn't be saved. */
    val failed: Boolean,
)

class Settings(context: Context) {
    private val sp = context.getSharedPreferences("wally", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Prefs(
            sp.getBoolean("countCash", true), sp.getBoolean("checkUpdates", true), sp.getBoolean("convertForeign", true),
            sp.getString("bankCharge", null)?.toDoubleOrNull() ?: Rates.DEFAULT_CHARGE, sp.getInt("startDay", 1), sp.getBoolean("paymentAlerts", true),
            Theme.entries.firstOrNull { it.name == sp.getString("theme", null) } ?: Theme.SYSTEM, sp.getBoolean("lock", false),
            sp.getBoolean("billReminders", true), sp.getBoolean("monthSummary", true), sp.getBoolean("widgetAmounts", false),
        ),
    )
    val prefs: StateFlow<Prefs> = state

    fun save(p: Prefs) {
        sp.edit {
            putBoolean("countCash", p.countCash); putBoolean("checkUpdates", p.checkUpdates)
            putBoolean("convertForeign", p.convertForeign); putString("bankCharge", p.bankCharge.toString())
            putInt("startDay", p.startDay); putBoolean("paymentAlerts", p.paymentAlerts)
            putString("theme", p.theme.name); putBoolean("lock", p.lock)
            putBoolean("billReminders", p.billReminders); putBoolean("monthSummary", p.monthSummary); putBoolean("widgetAmounts", p.widgetAmounts)
        }
        state.value = p
    }

    private fun readBackup() = BackupState(
        backupKey != null, sp.getString("backupFolder", null), sp.getLong("backupSavedAt", 0), sp.getLong("backupWeeklyAt", 0), sp.getBoolean("backupFailed", false),
    )
    private val backupState by lazy { MutableStateFlow(readBackup()) }
    val backup: StateFlow<BackupState> get() = backupState

    /** Made from the user's backup password. The password itself isn't kept. */
    var backupKey: SealedFile.Key?
        get() = sp.getString("backupKey", null)?.let(SealedFile.Key::decode)
        set(v) { sp.edit { putString("backupKey", v?.encode()) }; backupState.value = readBackup() }

    fun saveBackupState(b: BackupState) {
        sp.edit {
            putString("backupFolder", b.folder); putLong("backupSavedAt", b.savedAt); putLong("backupWeeklyAt", b.weeklyAt); putBoolean("backupFailed", b.failed)
        }
        backupState.value = readBackup()
    }

    private val seenState = MutableStateFlow(Seen(sp.getString("seenRecap", null), sp.getLong("namesUpTo", 0), sp.getBoolean("delayNote", false)))
    val seen: StateFlow<Seen> = seenState
    fun saveSeen(s: Seen) {
        sp.edit { putString("seenRecap", s.recap); putLong("namesUpTo", s.namesUpTo); putBoolean("delayNote", s.delayNote) }
        seenState.value = s
    }

    /** Bills the user has been reminded of, see Reminders.id. */
    var toldBills: Set<String>
        get() = sp.getStringSet("toldBills", null).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("toldBills", v) }
    /** The first day of the last month whose summary was announced. */
    var toldMonth: String?
        get() = sp.getString("toldMonth", null)
        set(v) = sp.edit { putString("toldMonth", v) }

    /** Arrival time of the newest inbox message already handled. Zero means import everything. */
    var scannedTo: Long
        get() = sp.getLong("scannedTo", 0)
        set(v) = sp.edit { putLong("scannedTo", v) }

    /** How friends can pay the user, in their own words. Goes along when they share a group. */
    var payNote: String
        get() = sp.getString("payNote", null).orEmpty()
        set(v) = sp.edit { putString("payNote", v) }

    /** The app version whose vendor clean-up has been applied to stored entries. */
    var cleanedBy: Int
        get() = sp.getInt("cleanedBy", 0)
        set(v) = sp.edit { putInt("cleanedBy", v) }

    /** The highest limit warning (0, 80 or 100) already given for a category in a period. */
    fun warned(c: Category, p: Period): Int =
        sp.getString("warned:${c.id}", null)?.split(":")?.takeIf { it.size == 2 && it[0] == p.start.toString() }?.get(1)?.toIntOrNull() ?: 0

    fun setWarned(c: Category, p: Period, level: Int) = sp.edit { putString("warned:${c.id}", "${p.start}:$level") }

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
