package io.github.sayururehan.wally.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony.Sms
import androidx.room.withTransaction
import io.github.sayururehan.wally.core.Alert
import io.github.sayururehan.wally.core.Alerts
import io.github.sayururehan.wally.core.BankParser
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Budget
import io.github.sayururehan.wally.core.Budgets
import io.github.sayururehan.wally.core.CardBill
import io.github.sayururehan.wally.core.CardBills
import io.github.sayururehan.wally.core.Categories
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.LimitUse
import io.github.sayururehan.wally.core.Limits
import io.github.sayururehan.wally.core.Matching
import io.github.sayururehan.wally.core.Merchant
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.MonthSummary
import io.github.sayururehan.wally.core.Monthly
import io.github.sayururehan.wally.core.ParseResult
import io.github.sayururehan.wally.core.ParsedTxn
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Rates
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.dayOf
import io.github.sayururehan.wally.net.RateTable
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class Repository(private val context: Context, private val db: WallyDb, private val settings: Settings) {
    private val dao = db.dao()
    private val writing = Mutex()

    val txns = dao.txns()
    val reviews = dao.reviews()
    val monthly = dao.monthly()
    val incomes = dao.incomes()
    val goals = dao.goals()
    val limits = dao.limits()
    val categories = dao.categories()
    val leaveOuts = dao.leaveOuts()
    val groups = combine(dao.groups(), dao.people(), dao.shared(), dao.parts(), Group::all)

    fun canReadSms() = listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Records one message. Safe to call more than once with the same message.
     * Returns true if the same text was already recorded moments ago.
     */
    suspend fun handleSms(sender: String, body: String, sentAt: Long): Boolean = writing.withLock {
        db.withTransaction { store(sender, body, sentAt) }
    }

    private suspend fun store(sender: String, body: String, sentAt: Long): Boolean {
        val bank = Banks.forSender(sender) ?: return false
        val result = bank.parse(body)
        if (result == ParseResult.Ignored) return false
        val hash = fingerprint(sender, body)
        if (dao.seen(hash, sentAt - SAME_MESSAGE_MS, sentAt + SAME_MESSAGE_MS)) return true
        dao.insert(SeenSms(hash, sentAt))
        when (result) {
            is ParseResult.Transaction -> record(result.txn, bank.bankName, sentAt)
            else -> dao.insert(Review(sender = sender, body = body, sentAt = sentAt))
        }
        return false
    }

    /**
     * Two charges in the same minute bring two messages with the same text. [store] keeps the first.
     * This adds the others if the inbox shows the bank sent them at different times. One SMS that the
     * network delivered twice has the same sending time, so it stays one entry.
     */
    private suspend fun storeRepeats(sender: String, body: String, sentTimes: List<Long>) {
        // With a balance in the text, a real second payment would read differently. So this is the same one sent again.
        if (balance.containsMatchIn(body)) return
        val bank = Banks.forSender(sender) ?: return
        val txn = (bank.parse(body) as? ParseResult.Transaction)?.txn ?: return
        val hash = fingerprint(sender, body)
        var rest = sentTimes.distinct().sorted()
        while (rest.isNotEmpty()) {
            val group = rest.takeWhile { it <= rest.first() + SAME_MESSAGE_MS }
            rest = rest.drop(group.size)
            val seen = dao.seenTimes(hash, group.first() - SAME_MESSAGE_MS, group.last() + SAME_MESSAGE_MS)
            group.filter { it !in seen }.take((group.size - seen.size).coerceAtLeast(0)).forEach { at ->
                dao.insert(SeenSms(hash, at))
                record(txn, bank.bankName, at)
            }
        }
    }

    /** Saves a parsed message, unless it is about something already here. See [Matching]. */
    private suspend fun record(p: ParsedTxn, bank: String, sentAt: Long) {
        val t = toTxn(p, bank, sentAt)
        val near = dao.between(t.occurredAt - Matching.WINDOW_MS, t.occurredAt + Matching.WINDOW_MS)
        when (val match = Matching.check(t, p.beforeApproval, near)) {
            Matching.Result.New -> dao.insert(t)
            Matching.Result.Known -> Unit
            is Matching.Result.Same -> {
                val old = match.old
                val named = if (old.merchantKey == ONLINE_TRANSFER_KEY) t else old
                // Keep a name or category the user has already typed in.
                val untouched = old.merchantKey != ONLINE_TRANSFER_KEY || old.merchant == Merchants.ONLINE_TRANSFER
                val amount = maxOf(old.amountMinor, t.amountMinor) // The larger one includes the bank's fee.
                dao.update(
                    old.copy(
                        type = named.type, merchantKey = named.merchantKey, account = old.account ?: t.account,
                        merchant = if (untouched) named.merchant else old.merchant, category = if (untouched) named.category else old.category,
                        amountMinor = amount, lkrMinor = if (old.currency == "LKR") amount else old.lkrMinor,
                    ),
                )
            }
            is Matching.Result.OwnTransfer -> {
                val other = match.other
                dao.update(other.copy(excluded = true, note = other.note.ifEmpty { OWN_TRANSFER }))
                dao.insert(t.copy(excluded = true, note = OWN_TRANSFER))
            }
        }
    }

    private suspend fun toTxn(p: ParsedTxn, bank: String, sentAt: Long): Txn {
        val guess = Merchants.identify(p.rawMerchant, p.type)
        val rule = dao.rule(guess.key)
        val paid = p.type == TxnType.PURCHASE || p.type == TxnType.TRANSFER_OUT
        val leaveOut = p.ownTransfer || (paid && dao.leaveOut(guess.key) == true) || (p.type == TxnType.CREDIT && guess.key == CardBills.RECEIVED_KEY)
        // A category the user has hidden is one they don't want to see filled.
        val category = rule?.category ?: guess.category.takeIf { c -> dao.allCategories().none { it.category == c && it.hidden } } ?: Category.OTHER
        return Txn(
            type = p.type, amountMinor = p.amountMinor, currency = p.currency, lkrMinor = p.lkrMinor,
            merchant = rule?.name ?: guess.name, merchantKey = guess.key, category = category,
            occurredAt = p.occurredAt ?: sentAt, account = p.account, bank = bank, excluded = leaveOut,
        )
    }

    /** True if the next scan reads old messages, which can take a moment. */
    fun hasUnreadHistory() = settings.scannedTo == 0L || Banks.all.any { it.bankName !in settings.banksRead }

    /**
     * Reads bank messages that arrived since the last scan. The first time, and for banks that an
     * update has added, it reads the whole inbox.
     */
    suspend fun scanInbox() = withContext(Dispatchers.IO) {
        if (!canReadSms()) return@withContext
        var newest = settings.scannedTo
        val found = mutableListOf<Triple<String, String, Long>>()
        val sentTimes = mutableMapOf<Pair<String, String>, MutableList<Long>>()

        fun read(banks: List<BankParser>, since: Long) {
            val likes = banks.flatMap { it.senderLike }
            if (likes.isEmpty()) return
            context.contentResolver.query(
                Sms.Inbox.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT),
                "(${likes.joinToString(" OR ") { "${Sms.ADDRESS} LIKE ?" }}) AND ${Sms.DATE} >= ?",
                (likes + since.toString()).toTypedArray(), "${Sms.DATE} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val sender = c.getString(0) ?: continue
                    val body = c.getString(1) ?: continue
                    val arrived = c.getLong(2)
                    val sent = c.getLong(3).takeIf { it > 0 } ?: arrived
                    newest = maxOf(newest, arrived)
                    found += Triple(sender, body, sent)
                    if (c.getLong(3) > 0) sentTimes.getOrPut(sender to body) { mutableListOf() } += sent
                }
            }
        }

        val (known, added) = Banks.all.partition { settings.scannedTo > 0 && it.bankName in settings.banksRead }
        // Look back a little further than needed, as duplicates are skipped anyway.
        read(known, (settings.scannedTo - 2 * DAY_MS).coerceAtLeast(0))
        read(added, 0)
        // In time order across banks, so that two sides of one transfer find each other.
        found.sortBy { it.third }

        writing.withLock {
            db.withTransaction {
                found.forEach { (s, b, t) -> store(s, b, t) }
                sentTimes.filterValues { it.size > 1 }.forEach { (message, times) -> storeRepeats(message.first, message.second, times) }
            }
        }
        settings.scannedTo = newest
        settings.banksRead = Banks.all.map { it.bankName }.toSet()
    }

    /** Tries waiting messages again, because an update may have taught the parser their format. */
    suspend fun retryReviews() = writing.withLock {
        db.withTransaction {
            dao.allReviews().forEach { r ->
                val bank = Banks.forSender(r.sender) ?: return@forEach
                when (val result = bank.parse(r.body)) {
                    is ParseResult.Transaction -> { record(result.txn, bank.bankName, r.sentAt); dao.deleteReview(r.id) }
                    ParseResult.Ignored -> dao.deleteReview(r.id)
                    ParseResult.Unrecognised -> Unit
                }
            }
        }
    }

    /** Applies this version's vendor clean-up to entries saved by an older version. Runs once per version. */
    suspend fun cleanVendors(version: Int) {
        if (settings.cleanedBy == version) return
        writing.withLock {
            db.withTransaction {
                // Older versions kept support numbers in the name, and so in the key that rules match on.
                dao.allRules().forEach { r ->
                    val short = r.merchantKey.replace(Regex("""\d{8,}.*$"""), "")
                    if (short.isEmpty() || short == r.merchantKey) return@forEach
                    val key = Merchants.identify(short, TxnType.PURCHASE).key
                    dao.deleteRule(r.merchantKey); dao.upsert(r.copy(merchantKey = key)); dao.rekey(r.merchantKey, key)
                }
                if (settings.cleanedBy < 600) dao.leaveOutReceived(CardBills.RECEIVED_KEY)
                val ruled = dao.allRules().map { it.merchantKey }.toSet()
                dao.allTxns().filter { it.bank != null && it.merchantKey !in ruled && !namedByUser(it) }.forEach { t ->
                    val m = Merchants.refresh(t.merchant, t.type)
                    val better = t.copy(merchant = m.name, merchantKey = m.key, category = if (t.category == Category.OTHER) m.category else t.category)
                    if (better != t) dao.update(better)
                }
            }
        }
        settings.cleanedBy = version
    }

    /** A transfer or card purchase where the bank gave no name, so the one it has is the user's own. */
    private fun namedByUser(t: Txn) = Merchants.isCatchAll(t.merchantKey) && Merchant.keyOf(t.merchant) != t.merchantKey

    /** Estimates rupee amounts for foreign payments that have none. Without a connection, tries again next time. */
    suspend fun convertForeign() = withContext(Dispatchers.IO) {
        val prefs = settings.prefs.value
        if (!prefs.convertForeign) return@withContext
        try {
            dao.unconverted().forEach { t ->
                val rate = rateOn(dayOf(t.occurredAt), t.currency) ?: return@forEach
                val lkr = Rates.toLkr(t.amountMinor, rate, prefs.bankCharge)
                if (lkr != t.lkrMinor) dao.setEstimate(t.id, t.amountMinor, lkr)
            }
        } catch (_: IOException) {
            // Offline. The payments stay marked as needing a rupee amount.
        }
    }

    private suspend fun rateOn(day: LocalDate, currency: String): Double? {
        dao.rate(day.toString(), currency)?.let { r -> return r.lkrPerUnit.takeIf { it > 0 } }
        // A table can be missing for a day, so fall back to the days just before.
        val rate = (0L..4L).firstNotNullOfOrNull { back -> RateTable.fetch(day.minusDays(back)) }
            ?.let { Rates.lkrPerUnit(it, currency) }
        // Today's table may not be out yet, so only remember the answer once the day has settled.
        if (day <= LocalDate.now().minusDays(2)) dao.upsert(Rate(day.toString(), currency, rate ?: 0.0))
        return rate
    }

    suspend fun clearEstimates() = dao.clearEstimates()

    suspend fun saveMonthly(m: MonthlyEntry) = dao.upsert(m)
    suspend fun monthlyEntry(key: String) = dao.allMonthly().firstOrNull { it.merchantKey == key }
    suspend fun putBackMonthly(key: String, m: MonthlyEntry?) = if (m == null) dao.deleteMonthly(key) else dao.upsert(m)

    suspend fun saveIncome(i: Income) = db.withTransaction {
        if (!i.once) dao.deleteOnce(i.month) // The new amount applies to this month too.
        dao.upsert(i)
    }
    suspend fun saveGoal(g: Goal) = dao.upsert(g)

    /**
     * Changing the start day can move today into a month that began earlier, before the income and
     * goal were entered. They still describe the user's present, so they come along.
     */
    suspend fun carryBudget(from: Period, to: Period) = db.withTransaction {
        val incomes = dao.allIncomes()
        val goals = dao.allGoals()
        val income = Budgets.income(incomes, from)
        if (income != null && Budgets.income(incomes, to) == null) dao.upsert(Income(to.month.toString(), once = false, income))
        val goal = Budgets.goalEntry(goals, from)
        if (goal != null && goals.none { it.month <= to.month.toString() }) dao.upsert(Goal(to.month.toString(), goal.percent, goal.amountMinor))
    }

    /** Null removes the limit. */
    suspend fun saveLimit(c: Category, amountMinor: Long?) =
        if (amountMinor == null) dao.deleteLimit(c) else dao.upsert(CategoryLimit(c, amountMinor))

    /** Payments worth checking, without those the user has marked as fine. */
    suspend fun alerts(): List<Alert> {
        val txns = dao.allTxns()
        val monthly = Monthly.list(txns, dao.allMonthly(), LocalDate.now(), ZoneId.systemDefault())
        return Alerts.find(txns, monthly, System.currentTimeMillis()).filter { it.id !in settings.dismissed.value }
    }

    /** How much of each limit is used in the period that contains [today]. */
    suspend fun limitUse(today: LocalDate): Pair<Period, List<LimitUse>> {
        val prefs = settings.prefs.value
        val period = Period.of(today, prefs.startDay)
        val limits = dao.allLimits().associate { it.category to it.amountMinor }
        if (limits.isEmpty()) return period to emptyList()
        val spent = Spending.byPeriod(dao.allTxns(), prefs.startDay, ZoneId.systemDefault(), prefs.countCash)[period.month].orEmpty()
        return period to Limits.use(limits, spent)
    }

    /**
     * Saves an edited or new entry. Changing the vendor name or category of a bank entry applies to
     * every entry from that vendor when [forVendor] is set. So does leaving it out of the spending, if that changed.
     */
    suspend fun save(t: Txn, forVendor: Boolean, resolves: Review? = null) = writing.withLock {
        db.withTransaction {
            val before = if (t.id == 0L) null else dao.txn(t.id)
            if (t.id == 0L) dao.insert(t) else dao.update(t)
            if (forVendor) {
                dao.upsert(VendorRule(t.merchantKey, t.merchant, t.category))
                dao.applyRule(t.merchantKey, t.merchant, t.category)
                if (before != null && before.excluded != t.excluded) {
                    dao.upsertLeaveOuts(listOf(LeaveOut(t.merchantKey, t.excluded)))
                    dao.setVendorExcluded(t.merchantKey, t.excluded)
                }
            }
            resolves?.let { dao.deleteReview(it.id) }
        }
    }

    /**
     * Says who these transfers were for, and returns them as they were. Where the bank gives an account
     * number, that applies to every transfer to the account, also later ones.
     */
    suspend fun name(t: List<Txn>, name: String, c: Category): List<Txn> = writing.withLock {
        db.withTransaction {
            val keys = t.map { it.merchantKey }.filter { !Merchants.isCatchAll(it) }.toSet()
            val ids = t.map { it.id }.toSet()
            val before = dao.allTxns().filter { it.id in ids || it.merchantKey in keys }
            dao.upsertTxns(before.filter { it.id in ids }.map { it.copy(merchant = name, category = c) })
            keys.forEach { dao.upsert(VendorRule(it, name, c)); dao.applyRule(it, name, c) }
            before
        }
    }
    suspend fun unname(before: List<Txn>) = db.withTransaction {
        before.map { it.merchantKey }.toSet().filter { !Merchants.isCatchAll(it) }.forEach { dao.deleteRule(it) }
        dao.upsertTxns(before)
    }

    suspend fun monthlyPayments(today: LocalDate) = Monthly.list(dao.allTxns(), dao.allMonthly(), today, ZoneId.systemDefault())

    /** Total spending of every month that has any. */
    suspend fun spentByMonth(): Map<YearMonth, Long> = settings.prefs.value.let { p ->
        Spending.byPeriod(dao.allTxns(), p.startDay, ZoneId.systemDefault(), p.countCash).mapValues { (_, l) -> l.values.sum() }
    }

    /** The running month, with its budget if there is an income. */
    suspend fun standing(today: LocalDate = LocalDate.now()): Pair<MonthSummary, Budget?> {
        val prefs = settings.prefs.value
        val period = Period.of(today, prefs.startDay)
        val month = Spending.summarise(dao.allTxns(), period, today, ZoneId.systemDefault(), prefs.countCash)
        return month to Budgets.of(period, today, month.spentMinor, dao.allIncomes(), dao.allGoals(), monthlyPayments(today))
    }

    // SQLite takes a limited number of values at once.
    suspend fun setCategory(t: List<Txn>, c: Category) = db.withTransaction { t.chunked(500) { l -> l.map { it.id } }.forEach { dao.setCategory(it, c) } }
    suspend fun setExcluded(t: List<Txn>, excluded: Boolean) = db.withTransaction { t.chunked(500) { l -> l.map { it.id } }.forEach { dao.setExcluded(it, excluded) } }
    suspend fun delete(t: List<Txn>) = db.withTransaction { t.chunked(500) { l -> l.map { it.id } }.forEach { dao.deleteTxns(it) } }
    /** Undoes any change to these entries, including deleting them. */
    suspend fun putBack(t: List<Txn>) = dao.upsertTxns(t)

    suspend fun dismiss(r: List<Review>) = db.withTransaction { r.forEach { dao.deleteReview(it.id) } }
    suspend fun putBackReviews(r: List<Review>) = dao.insertReviews(r)

    /** Remembers the answer for this payee's future bills too. */
    suspend fun answer(b: CardBill<Txn>, leaveOut: Boolean) = db.withTransaction {
        dao.upsertLeaveOuts(b.answerKeys.map { LeaveOut(it, leaveOut) })
        if (leaveOut) setExcluded(b.payments, true)
    }
    suspend fun forgetAnswer(b: CardBill<Txn>) = db.withTransaction { dao.deleteLeaveOuts(b.answerKeys); dao.upsertTxns(b.payments) }

    suspend fun saveCategory(c: CategoryRow) = dao.upsert(c)
    /** Removes one of the user's own categories. Its payments and vendors move to Other. */
    suspend fun deleteCategory(c: Category) = writing.withLock {
        db.withTransaction {
            dao.moveTxns(c, Category.OTHER); dao.moveRules(c, Category.OTHER); dao.moveMonthly(c, Category.OTHER)
            dao.deleteLimit(c); dao.deleteCategory(c)
        }
    }
    suspend fun categoryNames() = Categories(dao.allCategories())

    /** People without an id are new, and those missing from [people] are removed. Returns the group's id. */
    suspend fun saveGroup(g: SplitGroup, people: List<SplitPerson>): Long = db.withTransaction {
        val id = if (g.id == 0L) dao.insert(g) else g.id.also { dao.update(g) }
        val kept = people.map { it.id }.toSet()
        dao.people(id).filter { it.id !in kept }.forEach { dao.deletePerson(it.id) }
        people.forEach { p -> if (p.id == 0L) dao.insert(p.copy(groupId = id)) else dao.update(p) }
        id
    }

    /** Removes the group only. The user's payments keep counting the way they did. */
    suspend fun deleteGroup(g: Group) = db.withTransaction {
        g.shared.forEach { dao.deleteParts(it.expense.id); dao.deleteShared(it.expense.id) }
        g.people.forEach { dao.deletePerson(it.id) }
        dao.deleteGroup(g.id)
    }
    suspend fun putBack(g: Group) = db.withTransaction {
        dao.insert(g.info); dao.insertPeople(g.people); dao.insertShared(g.shared.map { it.expense }); dao.insertParts(g.shared.flatMap { it.parts })
    }

    /**
     * Saves a shared expense, and makes the user's own spending count only their part of it.
     * [payment] is the entry they paid it with. If there is none, one is added: what they paid, or if a friend paid, their part.
     */
    suspend fun saveShared(e: SplitExpense, parts: List<SplitPart>, payment: Long?) = writing.withLock {
        db.withTransaction {
            val old = if (e.id == 0L) null else dao.shared(e.id)
            val own = old?.takeIf { it.ownTxn }?.txnId?.let { dao.txn(it) }
            if (old != null && !old.ownTxn && old.txnId != payment) letGo(old)
            val me = dao.people(e.groupId).firstOrNull { it.isMe }?.id
            val paid = parts.firstOrNull { it.person == me }?.paidMinor ?: 0
            val owed = parts.firstOrNull { it.person == me }?.owedMinor ?: 0
            val linked = payment?.let { dao.txn(it) }
            val txnId: Long? = when {
                linked != null -> {
                    dao.update(
                        if (e.settlement) linked.copy(excluded = true, note = linked.note.ifEmpty { SETTLED })
                        else linked.copy(shareMinor = owed, category = e.category),
                    )
                    linked.id
                }
                e.settlement || (paid == 0L && owed == 0L) -> null
                else -> {
                    val amount = if (paid > 0) paid else owed
                    val t = (own ?: Txn(
                        type = TxnType.PURCHASE, amountMinor = 0, currency = "LKR", lkrMinor = null, merchant = "", merchantKey = "", category = e.category,
                        occurredAt = e.occurredAt, account = null, bank = null,
                    )).copy(
                        amountMinor = amount, lkrMinor = amount, merchant = e.title, merchantKey = Merchant.keyOf(e.title), category = e.category, occurredAt = e.occurredAt,
                        shareMinor = if (paid > 0) owed else null,
                    )
                    if (own == null) dao.insert(t) else { dao.update(t); t.id }
                }
            }
            if (own != null && own.id != txnId) dao.deleteTxns(listOf(own.id))
            val saved = e.copy(txnId = txnId, ownTxn = txnId != null && linked == null)
            val id = if (e.id == 0L) dao.insert(saved) else e.id.also { dao.update(saved); dao.deleteParts(it) }
            dao.insertParts(parts.map { it.copy(expenseId = id) })
        }
    }

    /** The payment behind [e] counts in full again. */
    private suspend fun letGo(e: SplitExpense) {
        val t = e.txnId?.let { dao.txn(it) } ?: return
        dao.update(if (e.settlement) t.copy(excluded = false, note = if (t.note == SETTLED) "" else t.note) else t.copy(shareMinor = null))
    }

    /** Returns the payment behind it as it was, for [putBackShared]. */
    suspend fun deleteShared(s: Shared): Txn? = writing.withLock {
        db.withTransaction {
            val t = s.expense.txnId?.let { dao.txn(it) }
            if (!s.expense.ownTxn) letGo(s.expense) else if (t != null) dao.deleteTxns(listOf(t.id))
            dao.deleteParts(s.expense.id); dao.deleteShared(s.expense.id)
            t
        }
    }
    suspend fun putBackShared(s: Shared, t: Txn?) = db.withTransaction {
        t?.let { dao.upsertTxns(listOf(it)) }
        dao.insertShared(listOf(s.expense)); dao.insertParts(s.parts)
    }

    private suspend fun splitsFor(txns: List<Txn>): List<Backup.Split> {
        val place = txns.withIndex().associate { it.value.id to it.index.toLong() }
        return Group.all(dao.allGroups(), dao.allPeople(), dao.allShared(), dao.allParts()).map { g ->
            val person = g.people.withIndex().associate { it.value.id to it.index.toLong() }
            Backup.Split(g.info, g.people, g.shared.map { s ->
                val txn = s.expense.txnId?.let { place[it] }
                s.expense.copy(txnId = txn, ownTxn = txn != null && s.expense.ownTxn) to s.parts.mapNotNull { p -> person[p.person]?.let { p.copy(person = it) } }
            })
        }
    }

    suspend fun export(): String = Backup.write(db.withTransaction {
        val txns = dao.allTxns()
        Backup.Data(txns, dao.allRules(), dao.allReviews(), dao.allSeen(), dao.allMonthly(), dao.allIncomes(), dao.allGoals(), dao.allLimits(), dao.allCategories(), dao.allLeaveOuts(), settings.prefs.value.startDay, splitsFor(txns))
    })

    /** Replaces everything. The file is read completely first, so a bad file changes nothing. */
    suspend fun restore(json: String): Int {
        val data = Backup.read(json)
        writing.withLock {
            db.withTransaction {
                dao.clearTxns(); dao.clearRules(); dao.clearReviews(); dao.clearSeen(); dao.clearMonthly()
                dao.clearIncomes(); dao.clearGoals(); dao.clearLimits(); dao.clearCategories(); dao.clearLeaveOuts()
                dao.clearGroups(); dao.clearPeople(); dao.clearShared(); dao.clearParts()
                val ids = dao.insertAll(data.txns); dao.upsertRules(data.rules); dao.insertReviews(data.reviews); dao.insertSeen(data.seen); dao.upsertMonthly(data.monthly)
                dao.upsertIncomes(data.incomes); dao.upsertGoals(data.goals); dao.upsertLimits(data.limits)
                dao.upsertCategories(data.categories); dao.upsertLeaveOuts(data.leaveOuts)
                data.splits.forEach { s ->
                    val group = dao.insert(s.group.copy(id = 0))
                    val people = s.people.map { dao.insert(it.copy(id = 0, groupId = group)) }
                    s.shared.forEach { (e, parts) ->
                        val txn = e.txnId?.let { ids.getOrNull(it.toInt()) }
                        val id = dao.insert(e.copy(id = 0, groupId = group, txnId = txn, ownTxn = txn != null && e.ownTxn))
                        dao.insertParts(parts.mapNotNull { p -> people.getOrNull(p.person.toInt())?.let { p.copy(expenseId = id, person = it) } })
                    }
                }
            }
        }
        data.startDay?.let { settings.save(settings.prefs.value.copy(startDay = it)) }
        settings.cleanedBy = 0 // The backup may be from an older version.
        settings.scannedTo = 0 // Pick up messages that are newer than the backup.
        return data.txns.size
    }

    private fun fingerprint(sender: String, body: String): String =
        MessageDigest.getInstance("SHA-256").digest("${sender.uppercase()}\n${body.trim()}".toByteArray())
            .take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SAME_MESSAGE_MS = 2 * 60_000L
        const val DAY_MS = 86_400_000L
        const val OWN_TRANSFER = "Between your own accounts"
        const val SETTLED = "Settling shared expenses"
        val balance = Regex("""(?:\b|_)bal(?:ance)?\b""", RegexOption.IGNORE_CASE)
        val ONLINE_TRANSFER_KEY = Merchant.keyOf(Merchants.ONLINE_TRANSFER)
    }
}
