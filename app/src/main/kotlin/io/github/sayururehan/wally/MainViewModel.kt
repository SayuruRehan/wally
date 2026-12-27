package io.github.sayururehan.wally

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sayururehan.wally.core.Alert
import io.github.sayururehan.wally.core.Alerts
import io.github.sayururehan.wally.core.Budget
import io.github.sayururehan.wally.core.Budgets
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.LimitUse
import io.github.sayururehan.wally.core.Limits
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Monthly
import io.github.sayururehan.wally.core.MonthlyPayment
import io.github.sayururehan.wally.core.MonthSummary
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.TrendMonth
import io.github.sayururehan.wally.core.Trends
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Backup
import io.github.sayururehan.wally.data.CategoryLimit
import io.github.sayururehan.wally.data.Goal
import io.github.sayururehan.wally.data.Income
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

data class Filter(val query: String = "", val category: Category? = null, val period: Period? = null, val needsRupees: Boolean = false)

data class UiState(
    val txns: List<Txn>,
    val reviews: List<Review>,
    val summary: MonthSummary,
    val first: Period,
    val current: Period,
    val prefs: Prefs,
    val monthly: List<MonthlyPayment>,
    /** For the period on screen. Null until the user enters an income for it. */
    val budget: Budget?,
    val limits: List<LimitUse>,
    val plan: Plan,
    /** Finished periods, newest first. */
    val history: List<Budget>,
    /** What the user usually spends per category. */
    val usual: Map<Category, Long>,
    val alerts: List<Alert>,
    /** Oldest first, ending with the running month. */
    val trends: List<TrendMonth>,
)

data class Plan(val incomes: List<Income>, val goals: List<Goal>, val limits: List<CategoryLimit>)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val wally = app as WallyApp
    private val repo = wally.repository
    private val settings = wally.settings

    /** The period on screen. Null means the current one. */
    private val month = MutableStateFlow<YearMonth?>(null)
    val filter = MutableStateFlow(Filter())
    val smsAllowed = MutableStateFlow(repo.canReadSms())
    val skippedSms = MutableStateFlow(settings.skippedSms)
    val canNotify = MutableStateFlow(Notifications.allowed(app))
    val skippedNotifications = MutableStateFlow(settings.skippedNotifications)
    val importing = MutableStateFlow(false)
    val update = MutableStateFlow<Release?>(null)
    val updateStatus = Updater.status
    /** A short message to show once at the bottom of the screen. */
    val notice = MutableStateFlow<String?>(null)

    private val plan = combine(repo.incomes, repo.goals, repo.limits, ::Plan)

    val state = combine(repo.txns, repo.reviews, settings.prefs, month, combine(repo.monthly, plan, settings.dismissed, ::Triple)) { txns, reviews, prefs, m, (choices, plan, dismissed) ->
        val today = LocalDate.now()
        val current = Period.of(today, prefs.startDay)
        val shown = m?.let { Period(it, prefs.startDay) } ?: current
        val summary = Spending.summarise(txns, shown, today, zone, prefs.countCash)
        val monthly = Monthly.list(txns, choices, today, zone)
        UiState(
            txns, reviews, summary,
            first = txns.lastOrNull()?.let { Period.of(dayOf(it.occurredAt), prefs.startDay) } ?: current,
            current = current, prefs = prefs, monthly = monthly,
            budget = Budgets.of(shown, today, summary.spentMinor, plan.incomes, plan.goals, monthly),
            limits = Limits.use(plan.limits.associate { it.category to it.amountMinor }, summary.byCategory.associate { it.key to it.minor }),
            plan = plan,
            history = Budgets.history(txns, current, zone, prefs.countCash, plan.incomes, plan.goals),
            usual = Limits.usual(txns, current, zone, prefs.countCash),
            alerts = if (prefs.paymentAlerts) Alerts.find(txns, monthly, System.currentTimeMillis()).filter { it.id !in dismissed } else emptyList(),
            trends = Trends.months(txns, current, zone, prefs.countCash),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Runs whenever the app comes to the front. */
    fun refresh() {
        smsAllowed.value = repo.canReadSms()
        canNotify.value = Notifications.allowed(getApplication())
        viewModelScope.launch {
            if (smsAllowed.value) {
                importing.value = settings.scannedTo == 0L
                try { repo.scanInbox() } finally { importing.value = false }
            }
            repo.retryReviews()
            repo.cleanVendors(BuildConfig.VERSION_CODE)
            repo.convertForeign()
            wally.limitAlerts.check(notify = false) // The user is looking at the app, so there's no need.
            wally.paymentAlerts.check(notify = false)
        }
        val due = System.currentTimeMillis() - settings.updateCheckedAt > 86_400_000L
        if (settings.prefs.value.checkUpdates && due) checkForUpdate(quiet = true)
    }

    fun show(p: Period) { month.value = p.month.takeIf { p != state.value?.current } }
    fun skipSms() { settings.skippedSms = true; skippedSms.value = true }
    fun skipNotifications() { settings.skippedNotifications = true; skippedNotifications.value = true }
    fun dismiss(a: Alert) = settings.dismiss(a.id)
    fun setPrefs(p: Prefs) {
        val before = settings.prefs.value
        settings.save(p)
        if (p.startDay != before.startDay) month.value = null
        if (p.startDay != before.startDay || p.countCash != before.countCash) viewModelScope.launch {
            repo.carryBudget(Period.of(LocalDate.now(), before.startDay), Period.of(LocalDate.now(), p.startDay))
            wally.limitAlerts.check(notify = false)
        }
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
    /** [from] is the first period the income applies to. */
    fun saveIncome(from: Period, once: Boolean, amountMinor: Long) =
        viewModelScope.launch { repo.saveIncome(Income(from.month.toString(), once, amountMinor)) }
    fun saveGoal(from: Period, percent: Double?, amountMinor: Long?) =
        viewModelScope.launch { repo.saveGoal(Goal(from.month.toString(), percent, amountMinor)) }
    fun saveLimit(c: Category, amountMinor: Long?) = viewModelScope.launch {
        repo.saveLimit(c, amountMinor)
        wally.limitAlerts.check(notify = false)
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
