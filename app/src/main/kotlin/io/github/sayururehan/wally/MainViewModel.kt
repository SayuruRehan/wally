package io.github.sayururehan.wally

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Monthly
import io.github.sayururehan.wally.core.MonthlyPayment
import io.github.sayururehan.wally.core.MonthSummary
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Backup
import io.github.sayururehan.wally.data.MonthlyEntry
import io.github.sayururehan.wally.data.Prefs
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.update.Release
import io.github.sayururehan.wally.update.Updater
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val zone: ZoneId get() = ZoneId.systemDefault()
fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

data class Filter(val query: String = "", val category: Category? = null, val month: YearMonth? = null, val needsRupees: Boolean = false)

data class UiState(
    val txns: List<Txn>,
    val reviews: List<Review>,
    val summary: MonthSummary,
    val firstMonth: YearMonth,
    val prefs: Prefs,
    val monthly: List<MonthlyPayment>,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val wally = app as WallyApp
    private val repo = wally.repository
    private val settings = wally.settings

    private val month = MutableStateFlow(YearMonth.now())
    val filter = MutableStateFlow(Filter())
    val smsAllowed = MutableStateFlow(repo.canReadSms())
    val skippedSms = MutableStateFlow(settings.skippedSms)
    val importing = MutableStateFlow(false)
    val update = MutableStateFlow<Release?>(null)
    val updateStatus = Updater.status
    /** A short message to show once at the bottom of the screen. */
    val notice = MutableStateFlow<String?>(null)

    val state = combine(repo.txns, repo.reviews, settings.prefs, month, repo.monthly) { txns, reviews, prefs, m, choices ->
        UiState(
            txns, reviews,
            Spending.summarise(txns, m, LocalDate.now(), zone, prefs.countCash),
            txns.lastOrNull()?.let { YearMonth.from(dayOf(it.occurredAt)) } ?: YearMonth.now(),
            prefs,
            Monthly.list(txns, choices, LocalDate.now(), zone),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Runs whenever the app comes to the front. */
    fun refresh() {
        smsAllowed.value = repo.canReadSms()
        viewModelScope.launch {
            if (smsAllowed.value) {
                importing.value = settings.scannedTo == 0L
                try { repo.scanInbox() } finally { importing.value = false }
            }
            repo.retryReviews()
            repo.cleanVendors(BuildConfig.VERSION_CODE)
            repo.convertForeign()
        }
        val due = System.currentTimeMillis() - settings.updateCheckedAt > 86_400_000L
        if (settings.prefs.value.checkUpdates && due) checkForUpdate(quiet = true)
    }

    fun showMonth(m: YearMonth) { month.value = m }
    fun skipSms() { settings.skippedSms = true; skippedSms.value = true }
    fun setPrefs(p: Prefs) {
        val before = settings.prefs.value
        settings.save(p)
        if (p.convertForeign == before.convertForeign && p.bankCharge == before.bankCharge) return
        viewModelScope.launch { if (p.convertForeign) repo.convertForeign() else repo.clearEstimates() }
    }

    /** [monthly] is null if the user left that switch alone. */
    fun save(t: Txn, forVendor: Boolean, monthly: Boolean?, resolves: Review?) = viewModelScope.launch {
        repo.save(t, forVendor, resolves)
        if (monthly != null) repo.saveMonthly(
            MonthlyEntry(t.merchantKey, t.merchant, t.category, t.currency, t.amountMinor, dayOf(t.occurredAt).dayOfMonth, hidden = !monthly),
        )
        repo.convertForeign()
    }
    fun addMonthly(name: String, amountMinor: Long, day: Int) = viewModelScope.launch {
        val known = Merchants.identify(name, TxnType.PURCHASE)
        repo.saveMonthly(MonthlyEntry(known.key, name.trim(), known.category, "LKR", amountMinor, day, hidden = false))
    }
    fun removeMonthly(p: MonthlyPayment) = viewModelScope.launch {
        repo.saveMonthly(MonthlyEntry(p.merchantKey, p.name, p.category, p.currency, p.amountMinor, p.nextDue.dayOfMonth, hidden = true))
    }
    fun delete(t: Txn) = viewModelScope.launch { repo.delete(t) }
    fun dismiss(r: Review) = viewModelScope.launch { repo.dismiss(r) }

    fun checkForUpdate(quiet: Boolean) = viewModelScope.launch {
        try {
            update.value = wally.updater.findUpdate()
            settings.updateCheckedAt = System.currentTimeMillis()
            if (!quiet && update.value == null) notice.value = "You have the latest version"
        } catch (_: IOException) {
            if (!quiet) notice.value = "Couldn't reach GitHub. Check your connection."
        }
    }
    fun canInstall() = wally.updater.canInstall()
    fun install(r: Release) = viewModelScope.launch { wally.updater.install(r) }

    fun export(to: Uri) = viewModelScope.launch {
        notice.value = try {
            val text = repo.export()
            withContext(Dispatchers.IO) {
                (getApplication<Application>().contentResolver.openOutputStream(to, "wt") ?: throw IOException())
                    .use { it.write(text.toByteArray()) }
            }
            "Backup saved"
        } catch (_: IOException) {
            "Couldn't save the backup there"
        }
    }

    fun restore(from: Uri) = viewModelScope.launch {
        notice.value = try {
            val text = withContext(Dispatchers.IO) {
                (getApplication<Application>().contentResolver.openInputStream(from) ?: throw IOException())
                    .use { it.readBytes().decodeToString() }
            }
            val n = repo.restore(text)
            refresh()
            "Restored $n transactions"
        } catch (e: Backup.InvalidBackup) {
            e.message
        } catch (_: IOException) {
            "Couldn't open that file"
        }
    }
}
