package io.github.sayururehan.wally.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A payment that comes round every month, such as a subscription or a phone bill. */
data class MonthlyPayment(
    val merchantKey: String,
    val name: String,
    val category: Category,
    val currency: String,
    val amountMinor: Long,
    val lkrMinor: Long?,
    /** Null if the user added it and no payment has been seen yet. */
    val lastPaid: LocalDate?,
    val nextDue: LocalDate,
    /** True if a payment was expected well before today but never came. */
    val stopped: Boolean,
    val addedByUser: Boolean,
    /** What the payment a month earlier was. Null if there wasn't one. */
    val previousMinor: Long? = null,
)

/** What the user has said about a vendor: that it is monthly, or ([hidden]) that it isn't. */
interface MonthlyChoice {
    val merchantKey: String
    val name: String
    val category: Category
    val currency: String
    val amountMinor: Long
    val day: Int
    val hidden: Boolean
}

object Monthly {
    /** Card payments, and transfers to someone known, such as a landlord. */
    private fun isBill(t: Spend) = (t.type == TxnType.PURCHASE || t.type == TxnType.TRANSFER_OUT) && Transfers.payeeKey(t) != null

    private val GAP = 25L..36L
    private const val LATE_DAYS = 10L

    // Two payments a month apart are enough for the kinds of vendor that usually bill monthly.
    private val usuallyMonthly = setOf(Category.SOFTWARE, Category.ENTERTAINMENT, Category.BILLS)

    fun list(txns: List<Spend>, choices: List<MonthlyChoice>, today: LocalDate, zone: ZoneId): List<MonthlyPayment> {
        fun day(t: Spend) = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()
        val byVendor = txns.filter { isBill(it) }.groupBy { Transfers.payeeKey(it)!! }
        val chosen = choices.associateBy { it.merchantKey }

        val found = byVendor.filterKeys { it !in chosen }.mapNotNull { (_, all) ->
            all.filter { !it.excluded }.groupBy { it.currency }.values
                .mapNotNull { run(it.map { t -> t to day(t) }.sortedBy { p -> p.second }) }
                .maxByOrNull { it.second }
                ?.let { (t, last) -> payment(t, last, last.plusMonths(1), today, addedByUser = false, monthBefore(t, last, all, ::day)) }
        }
        val added = choices.filter { !it.hidden }.map { c ->
            val latest = byVendor[c.merchantKey]?.maxByOrNull { it.occurredAt }
            if (latest != null) payment(latest, day(latest), day(latest).plusMonths(1), today, addedByUser = true, monthBefore(latest, day(latest), byVendor.getValue(c.merchantKey), ::day))
            else MonthlyPayment(
                c.merchantKey, c.name, c.category, c.currency, c.amountMinor, c.amountMinor.takeIf { c.currency == "LKR" },
                lastPaid = null, nextDue = nextOn(c.day, today), stopped = false, addedByUser = true,
            )
        }
        return (found + added).sortedWith(compareBy({ it.stopped }, { it.nextDue }))
    }

    private fun payment(t: Spend, last: LocalDate, due: LocalDate, today: LocalDate, addedByUser: Boolean, before: Long?) = MonthlyPayment(
        Transfers.payeeKey(t)!!, t.merchant, t.category, t.currency, t.amountMinor, t.lkrMinor, last, due,
        stopped = today > due.plusDays(LATE_DAYS), addedByUser = addedByUser, previousMinor = before,
    )

    private fun monthBefore(t: Spend, on: LocalDate, all: List<Spend>, day: (Spend) -> LocalDate): Long? =
        all.filter { it.currency == t.currency && ChronoUnit.DAYS.between(day(it), on) in GAP }
            .minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(day(it), on.minusMonths(1))) }?.amountMinor

    /**
     * The latest payment of the longest run of payments about a month apart, or null.
     * Other payments to the vendor may fall in between, but not so many that the run looks like chance:
     * someone who shops at a supermarket every few days always has two visits a month apart.
     */
    private fun run(sorted: List<Pair<Spend, LocalDate>>): Pair<Spend, LocalDate>? {
        val needed = if (sorted.last().first.category in usuallyMonthly) 2 else 3
        val best = sorted.indices.reversed().map { chainBack(sorted, it) }
            .filter { chain ->
                val between = sorted.count { it.second in chain.last().second..chain.first().second }
                chain.size >= needed && between <= chain.size * 3 / 2
            }
            .maxByOrNull { it.size }?.first() ?: return null
        return followPrice(sorted, best)
    }

    /** A subscription is still the same one after a price change, as long as it keeps its rhythm. */
    private fun followPrice(sorted: List<Pair<Spend, LocalDate>>, last: Pair<Spend, LocalDate>): Pair<Spend, LocalDate> {
        var now = last
        while (true) {
            now = sorted.filter { (t, d) ->
                ChronoUnit.DAYS.between(now.second, d) in GAP &&
                    t.amountMinor <= now.first.amountMinor * 3 && t.amountMinor * 3 >= now.first.amountMinor
            }.minByOrNull { (_, d) -> kotlin.math.abs(ChronoUnit.DAYS.between(now.second.plusMonths(1), d)) } ?: return now
        }
    }

    private fun chainBack(sorted: List<Pair<Spend, LocalDate>>, from: Int): List<Pair<Spend, LocalDate>> {
        val chain = mutableListOf(sorted[from])
        while (true) {
            val (t, d) = chain.last()
            chain += sorted.filter { (p, pd) -> ChronoUnit.DAYS.between(pd, d) in GAP && similar(p, t) }
                .minByOrNull { (_, pd) -> kotlin.math.abs(ChronoUnit.DAYS.between(pd, d.minusMonths(1))) } ?: return chain
        }
    }

    /** Subscriptions keep their price. Bills go up and down. */
    private fun similar(a: Spend, b: Spend): Boolean {
        val limit = if (a.category == Category.BILLS) 2.5 else 1.25
        return maxOf(a.amountMinor, b.amountMinor) <= minOf(a.amountMinor, b.amountMinor) * limit
    }

    private fun nextOn(day: Int, today: LocalDate): LocalDate {
        fun on(m: LocalDate) = m.withDayOfMonth(minOf(day, m.lengthOfMonth()))
        return on(today).takeIf { it >= today } ?: on(today.plusMonths(1).withDayOfMonth(1))
    }
}
