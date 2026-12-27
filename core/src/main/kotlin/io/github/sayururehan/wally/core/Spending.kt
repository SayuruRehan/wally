package io.github.sayururehan.wally.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** What the totals need to know about a transaction. */
interface Spend {
    val type: TxnType
    val amountMinor: Long
    val currency: String
    val lkrMinor: Long?
    val merchant: String
    val merchantKey: String
    val category: Category
    val occurredAt: Long
    val excluded: Boolean
}

data class Slice<T>(val key: T, val minor: Long, val count: Int)

data class MonthSummary(
    val month: YearMonth,
    val spentMinor: Long,
    val moneyInMinor: Long,
    /** Last month's spending, up to the same day if [month] is still running. Null if there is no earlier data. */
    val previousMinor: Long?,
    val byCategory: List<Slice<Category>>,
    val byMerchant: List<Slice<String>>,
    /** One entry per day of the month. */
    val byDay: List<Long>,
    /** Foreign spending with no rupee value yet, so not part of [spentMinor]. */
    val missingLkr: Int,
)

object Spending {
    /** Rupees this adds to spending: negative for refunds, zero for what doesn't count. */
    fun countedMinor(t: Spend, countCash: Boolean): Long {
        val value = t.lkrMinor ?: return 0
        if (t.excluded) return 0
        return when (t.type) {
            TxnType.PURCHASE, TxnType.TRANSFER_OUT -> value
            TxnType.WITHDRAWAL -> if (countCash) value else 0
            TxnType.REFUND -> -value
            TxnType.CREDIT, TxnType.DECLINED -> 0
        }
    }

    fun summarise(all: List<Spend>, month: YearMonth, today: LocalDate, zone: ZoneId, countCash: Boolean): MonthSummary {
        fun day(t: Spend) = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()
        val dated = all.map { it to day(it) }
        val here = dated.filter { YearMonth.from(it.second) == month }
        val counted = here.map { (t, d) -> Triple(t, d, countedMinor(t, countCash)) }.filter { it.third != 0L }

        val before = month.minusMonths(1)
        val lastDay = if (month == YearMonth.from(today)) today.dayOfMonth else 31
        val previous = dated.filter { YearMonth.from(it.second) == before && it.second.dayOfMonth <= lastDay }
        val hasEarlier = dated.any { it.second < month.atDay(1) }

        val days = LongArray(month.lengthOfMonth())
        counted.forEach { (_, d, v) -> days[d.dayOfMonth - 1] += v }

        fun <K> slices(key: (Spend) -> K) = counted.groupBy { key(it.first) }
            .map { (k, v) -> Slice(k, v.sumOf { it.third }, v.size) }
            .sortedByDescending { it.minor }

        return MonthSummary(
            month = month,
            spentMinor = counted.sumOf { it.third },
            moneyInMinor = here.filter { it.first.type == TxnType.CREDIT && !it.first.excluded }.sumOf { it.first.lkrMinor ?: 0 },
            previousMinor = if (hasEarlier) previous.sumOf { countedMinor(it.first, countCash) } else null,
            byCategory = slices { it.category },
            byMerchant = slices { it.merchant },
            byDay = days.toList(),
            missingLkr = here.count { (t, _) ->
                t.lkrMinor == null && !t.excluded && t.type != TxnType.CREDIT && t.type != TxnType.DECLINED
            },
        )
    }
}
