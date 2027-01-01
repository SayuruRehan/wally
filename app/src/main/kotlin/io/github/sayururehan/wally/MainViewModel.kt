package io.github.sayururehan.wally

import android.app.Application
import android.app.UiModeManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sayururehan.wally.core.Alert
import io.github.sayururehan.wally.core.Alerts
import io.github.sayururehan.wally.core.Budget
import io.github.sayururehan.wally.core.Budgets
import io.github.sayururehan.wally.core.CardBill
import io.github.sayururehan.wally.core.CardBills
import io.github.sayururehan.wally.core.Categories
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.LimitUse
import io.github.sayururehan.wally.core.Limits
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Monthly
import io.github.sayururehan.wally.core.MonthlyPayment
import io.github.sayururehan.wally.core.MonthSummary
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Recaps
import io.github.sayururehan.wally.core.SealedFile
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.Transfers
import io.github.sayururehan.wally.core.TrendMonth
import io.github.sayururehan.wally.core.Trends
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Backup
import io.github.sayururehan.wally.data.CategoryLimit
import io.github.sayururehan.wally.data.CategoryRow
import io.github.sayururehan.wally.data.Goal
import io.github.sayururehan.wally.data.Group
import io.github.sayururehan.wally.data.Income
import io.github.sayururehan.wally.data.LeaveOut
import io.github.sayururehan.wally.data.MonthlyEntry
import io.github.sayururehan.wally.data.Prefs
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.Seen
import io.github.sayururehan.wally.data.Shared
import io.github.sayururehan.wally.data.SplitExpense
import io.github.sayururehan.wally.data.SplitGroup
import io.github.sayururehan.wally.data.SplitPart
import io.github.sayururehan.wally.data.SplitPerson
import io.github.sayururehan.wally.data.Theme
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.net.Http
import io.github.sayururehan.wally.update.Release
import io.github.sayururehan.wally.update.Updater
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val zone: ZoneId get() = ZoneId.systemDefault()
fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

/** Empty sets mean everything. */
data class Filter(
    val query: String = "", val categories: Set<Category> = emptySet(), val banks: Set<String> = emptySet(),
    val period: Period? = null, val needsRupees: Boolean = false,
)

/** A short message at the bottom of the screen, with a way back if it reports a change. */
class Notice(val text: String, val undo: (suspend () -> Unit)? = null)

/** A backup file the user has picked, waiting for their go-ahead. */
data class Restoring(val file: ByteArray, val locked: Boolean, val problem: String? = null)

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
    val categories: Categories,
    /** Payments that may be credit card bills, for the user to decide on. */
    val cardBills: List<CardBill<Txn>>,
    /** Transfers that nobody has said the payee of, newest first. */
    val unnamed: List<Txn>,
    /** A month that has just ended and whose summary the user hasn't seen. */
    val news: Period?,
    val seen: Seen,
    /** Groups of shared expenses, the one used last first. */
    val groups: List<Group>,
) {
    /** The shared expense that a payment belongs to. */
    val sharedBy: Map<Long, Shared> = groups.flatMap { it.shared }.mapNotNull { s -> s.expense.txnId?.let { it to s } }.toMap()
}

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
    val notice = MutableStateFlow<Notice?>(null)
    val prefs = settings.prefs
    val backup = settings.backup
    val restoring = MutableStateFlow<Restoring?>(null)
    /** True while a password is being worked on, which takes a second or two. */
    val busy = MutableStateFlow(false)
    val trendCategories = MutableStateFlow(emptySet<Category>())

    private fun say(text: String, undo: (suspend () -> Unit)? = null) { notice.value = Notice(text, undo) }

    fun noticeDone(n: Notice, undo: Boolean) {
        notice.compareAndSet(n, null)
        if (undo) viewModelScope.launch { n.undo?.invoke() }
    }

    /** True while the user still has to unlock Wally. */
    val locked = MutableStateFlow(settings.prefs.value.lock)
    private var leftAt = 0L
    fun left() { leftAt = SystemClock.elapsedRealtime() }
    /** Short trips, such as copying a number from another app, don't lock it. */
    fun returned() { if (leftAt > 0 && prefs.value.lock && SystemClock.elapsedRealtime() - leftAt > 60_000) locked.value = true }

    private class Choices(
        val monthly: List<MonthlyEntry>, val plan: Plan, val away: Triple<Set<String>, Seen, List<Group>>, val categories: List<CategoryRow>, val leaveOuts: List<LeaveOut>,
    )
    private val plan = combine(repo.incomes, repo.goals, repo.limits, ::Plan)

    val state = combine(repo.txns, repo.reviews, settings.prefs, month, combine(repo.monthly, plan, combine(settings.dismissed, settings.seen, repo.groups, ::Triple), repo.categories, repo.leaveOuts, ::Choices)) { txns, reviews, prefs, m, choices ->
        val plan = choices.plan
        val (dismissed, seen, groups) = choices.away
        val today = LocalDate.now()
        val current = Period.of(today, prefs.startDay)
        val shown = m?.let { Period(it, prefs.startDay) } ?: current
        val summary = Spending.summarise(txns, shown, today, zone, prefs.countCash)
        val monthly = Monthly.list(txns, choices.monthly, today, zone)
        val trends = Trends.months(txns, current, zone, prefs.countCash)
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
            trends = trends,
            categories = Categories(choices.categories),
            cardBills = CardBills.find(txns, choices.leaveOuts.map { it.key }.toSet()),
            unnamed = Transfers.unnamed(txns),
            news = Recaps.ready(current, today) { p -> trends.any { it.period == p && it.total > 0 } }?.takeIf { it.start.toString() != seen.recap },
            seen = seen,
            groups = groups,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Runs whenever the app comes to the front. */
    fun refresh() {
        smsAllowed.value = repo.canReadSms()
        canNotify.value = Notifications.allowed(getApplication())
        viewModelScope.launch {
            if (smsAllowed.value) {
                importing.value = repo.hasUnreadHistory()
                try { repo.scanInbox() } finally { importing.value = false }
            }
            repo.retryReviews()
            repo.cleanVendors(BuildConfig.VERSION_CODE)
            repo.convertForeign()
            wally.limitAlerts.check(notify = false) // The user is looking at the app, so there's no need.
            wally.paymentAlerts.check(notify = false)
            wally.backupFiles.saveWeekly()
        }
        val due = System.currentTimeMillis() - settings.updateCheckedAt > 86_400_000L
        if (settings.prefs.value.checkUpdates && due) checkForUpdate(quiet = true)
    }

    /** Runs every minute while Wally is on the screen. */
    fun checkInbox() = viewModelScope.launch {
        if (!smsAllowed.value) return@launch
        repo.scanInbox()
        wally.limitAlerts.check(notify = false)
        wally.paymentAlerts.check(notify = false)
    }

    /** Where a notification or the widget wants to go. The app clears it on arrival. */
    val opening = MutableStateFlow<Open?>(null)
    fun open(i: Intent) { Open.entries.firstOrNull { it.action == i.action }?.let { opening.value = it } }

    fun sawSummary(p: Period) = settings.saveSeen(settings.seen.value.copy(recap = p.start.toString()))
    var payNote by settings::payNote
    fun saveGroup(g: SplitGroup, people: List<SplitPerson>, done: (Long) -> Unit) = viewModelScope.launch {
        val id = repo.saveGroup(g, people)
        state.first { s -> s?.groups.orEmpty().any { it.id == id } } // So that it is there when the screen for it opens.
        done(id)
    }
    fun deleteGroup(g: Group) = viewModelScope.launch { repo.deleteGroup(g); say("Deleted ${g.name}") { repo.putBack(g) } }
    /** [payment] is the entry among the user's payments that this was paid with, if there is one. */
    fun saveShared(e: SplitExpense, parts: List<SplitPart>, payment: Long?) = viewModelScope.launch {
        repo.saveShared(e, parts, payment)
        if (e.settlement) say("Payment recorded")
        wally.limitAlerts.check(notify = false)
    }
    fun deleteShared(s: Shared) = viewModelScope.launch {
        val t = repo.deleteShared(s)
        say(if (s.expense.settlement) "Deleted the payment" else "Deleted ${s.expense.title}") { repo.putBackShared(s, t) }
    }
    /** Shares a link to the web page, after making sure that friends will find something there. */
    fun withPage(share: () -> Unit) = viewModelScope.launch {
        // Without a connection there is no telling, and the link will only be opened later.
        val there = try { withContext(Dispatchers.IO) { Http.exists(BuildConfig.SPLIT_PAGE) } } catch (_: IOException) { true }
        if (there) share() else say("The web page for links isn't online yet. Send the picture or message instead.")
    }

    fun skipNames() = settings.saveSeen(settings.seen.value.copy(namesUpTo = System.currentTimeMillis()))
    fun sawDelayNote() = settings.saveSeen(settings.seen.value.copy(delayNote = true))

    fun name(t: List<Txn>, name: String, c: Category) = viewModelScope.launch {
        val before = repo.name(t, name.trim(), c)
        say(if (before.size == 1) "Saved as ${name.trim()}" else "Saved ${before.size} transfers as ${name.trim()}") { repo.unname(before) }
        wally.limitAlerts.check(notify = false)
    }

    fun show(p: Period) { month.value = p.month.takeIf { p != state.value?.current } }
    fun skipSms() { settings.skippedSms = true; skippedSms.value = true }
    fun skipNotifications() { settings.skippedNotifications = true; skippedNotifications.value = true }
    fun dismiss(a: Alert) = settings.dismiss(a.id)
    fun setPrefs(p: Prefs) {
        val before = settings.prefs.value
        settings.save(p)
        if (p.theme != before.theme && Build.VERSION.SDK_INT >= 31) {
            // Tells Android too, so that the screen shown while Wally starts matches.
            getApplication<Application>().getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (p.theme) { Theme.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO; Theme.LIGHT -> UiModeManager.MODE_NIGHT_NO; Theme.DARK -> UiModeManager.MODE_NIGHT_YES },
            )
        }
        if (p.startDay != before.startDay) month.value = null
        if (p.lock != before.lock || p.widgetAmounts != before.widgetAmounts) wally.scope.launch { HomeWidget.update(wally) }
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
            MonthlyEntry(Transfers.payeeKey(t) ?: t.merchantKey, t.merchant, t.category, t.currency, t.amountMinor, dayOf(t.occurredAt).dayOfMonth, hidden = !monthly),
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
        val before = repo.monthlyEntry(p.merchantKey)
        repo.saveMonthly(MonthlyEntry(p.merchantKey, p.name, p.category, p.currency, p.amountMinor, p.nextDue.dayOfMonth, hidden = true))
        say("Removed ${p.name}. Your payments stay.") { repo.putBackMonthly(p.merchantKey, before) }
    }

    private fun payments(t: List<Txn>) = if (t.size == 1) t[0].merchant else "${t.size} payments"
    fun delete(t: List<Txn>) = viewModelScope.launch {
        repo.delete(t)
        say("Deleted ${payments(t)}") { repo.putBack(t) }
    }
    fun setCategory(t: List<Txn>, c: Category) = viewModelScope.launch {
        repo.setCategory(t, c)
        say("Moved ${payments(t)} to ${repo.categoryNames().label(c)}") { repo.putBack(t) }
        wally.limitAlerts.check(notify = false)
    }
    fun setExcluded(t: List<Txn>, excluded: Boolean) = viewModelScope.launch {
        repo.setExcluded(t, excluded)
        say(if (excluded) "Left out ${payments(t)}" else "Counting ${payments(t)}") { repo.putBack(t) }
        wally.limitAlerts.check(notify = false)
    }
    fun answer(b: CardBill<Txn>, leaveOut: Boolean) = viewModelScope.launch {
        repo.answer(b, leaveOut)
        say(if (leaveOut) "Left out of your spending" else "Still counted") { repo.forgetAnswer(b) }
    }
    fun dismiss(r: List<Review>) = viewModelScope.launch {
        repo.dismiss(r)
        say(if (r.size == 1) "Message removed" else "${r.size} messages removed") { repo.putBackReviews(r) }
    }

    /** [c] is null for a new category. */
    fun saveCategory(c: Category?, label: String, icon: String, hidden: Boolean) = viewModelScope.launch {
        repo.saveCategory(CategoryRow(c ?: Category("own:${UUID.randomUUID()}"), label.trim(), icon, hidden))
    }
    fun deleteCategory(c: Category) = viewModelScope.launch {
        val before = repo.export()
        val name = repo.categoryNames().label(c)
        repo.deleteCategory(c)
        trendCategories.value -= c
        filter.value = filter.value.let { it.copy(categories = it.categories - c) }
        say("Deleted $name") { repo.restore(before) }
    }

    fun checkForUpdate(quiet: Boolean) = viewModelScope.launch {
        try {
            update.value = wally.updater.findUpdate()
            settings.updateCheckedAt = System.currentTimeMillis()
            if (!quiet && update.value == null) say("You have the latest version")
        } catch (_: IOException) {
            if (!quiet) say("Couldn't reach GitHub. Check your connection.")
        }
    }
    fun canInstall() = wally.updater.canInstall()
    fun install(r: Release) = viewModelScope.launch { wally.updater.install(r) }

    /** @param locked with the backup password, which must be set. Otherwise anyone can read the file. */
    fun saveBackup(to: Uri, locked: Boolean) = viewModelScope.launch {
        say(try {
            wally.backupFiles.save(to, if (locked) settings.backupKey ?: return@launch else null)
            "Backup saved"
        } catch (_: IOException) {
            "Couldn't save the backup there"
        })
    }

    /** Older backups keep the password they were made with. */
    fun setBackupPassword(password: String, then: () -> Unit) = viewModelScope.launch {
        busy.value = true
        try { settings.backupKey = withContext(Dispatchers.Default) { SealedFile.Key.of(password) } } finally { busy.value = false }
        then()
    }

    /** Starts weekly backups to [folder], or stops them if it is null. Saves the first one right away. */
    fun setBackupFolder(folder: Uri?) = viewModelScope.launch {
        val resolver = getApplication<Application>().contentResolver
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val old = settings.backup.value.folder?.let(Uri::parse)
        try {
            if (folder != null) resolver.takePersistableUriPermission(folder, access)
            if (old != null && old != folder) resolver.releasePersistableUriPermission(old, access)
        } catch (_: SecurityException) {
            if (folder != null) { say("Wally can't keep using that folder. Choose another one."); return@launch }
        }
        settings.saveBackupState(settings.backup.value.copy(folder = folder?.toString(), weeklyAt = 0, failed = false))
        if (folder == null) return@launch
        wally.backupFiles.saveWeekly()
        if (!settings.backup.value.failed) say("Backup saved. The next one is in a week.")
    }

    fun openBackup(from: Uri) = viewModelScope.launch {
        try {
            val file = wally.backupFiles.read(from)
            restoring.value = Restoring(file, SealedFile.isSealed(file))
        } catch (_: IOException) {
            say("Couldn't open that file")
        }
    }

    fun restore(password: String?) = viewModelScope.launch {
        val r = restoring.value ?: return@launch
        busy.value = true
        try {
            val text = if (r.locked) withContext(Dispatchers.Default) { SealedFile.open(r.file, password.orEmpty()) } else r.file.decodeToString()
            val before = repo.export()
            val n = repo.restore(text)
            restoring.value = null
            refresh()
            say("Restored ${if (n == 1) "1 payment" else "$n payments"}") { repo.restore(before); refresh() }
        } catch (_: SealedFile.CannotOpen) {
            restoring.value = r.copy(problem = "That didn't open it. Check the password. If you're sure it's right, the file is damaged.")
        } catch (e: Backup.InvalidBackup) {
            restoring.value = null
            say(e.message!!)
        } finally { busy.value = false }
    }
}
