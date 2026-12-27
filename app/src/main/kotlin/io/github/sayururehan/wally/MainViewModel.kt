package io.github.sayururehan.wally

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.MonthSummary
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.data.Backup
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

data class Filter(val query: String = "", val category: Category? = null, val month: YearMonth? = null)

data class UiState(
    val txns: List<Txn>,
    val reviews: List<Review>,
    val summary: MonthSummary,
    val firstMonth: YearMonth,
    val prefs: Prefs,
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

    val state = combine(repo.txns, repo.reviews, settings.prefs, month) { txns, reviews, prefs, m ->
        UiState(
            txns, reviews,
            Spending.summarise(txns, m, LocalDate.now(), zone, prefs.countCash),
            txns.lastOrNull()?.let { YearMonth.from(dayOf(it.occurredAt)) } ?: YearMonth.now(),
            prefs,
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
        }
        val due = System.currentTimeMillis() - settings.updateCheckedAt > 86_400_000L
        if (settings.prefs.value.checkUpdates && due) checkForUpdate(quiet = true)
    }

    fun showMonth(m: YearMonth) { month.value = m }
    fun skipSms() { settings.skippedSms = true; skippedSms.value = true }
    fun setPrefs(p: Prefs) = settings.save(p)

    fun save(t: Txn, forVendor: Boolean, resolves: Review?) = viewModelScope.launch { repo.save(t, forVendor, resolves) }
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
