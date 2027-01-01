package io.github.sayururehan.wally.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the totals need to know about a transaction. */
interface Spend {
    val id: Long
    val type: TxnType
    val amountMinor: Long
    val currency: String
    val lkrMinor: Long?
    val merchant: String
    val merchantKey: String
    val category: Category
    val occurredAt: Long
    val excluded: Boolean
    /** The user's own part, if they shared this with friends. Null if it is all theirs. */
    val shareMinor: Long? get() = null
}

data class Slice<T>(val key: T, val minor: Long, val count: Int)

data class MonthSummary(
    val period: Period,
    val spentMinor: Long,
    val moneyInMinor: Long,
    /** Spending in the period before, up to the same day if [period] is still running. Null if there is no earlier data. */
    val previousMinor: Long?,
    val byCategory: List<Slice<Category>>,
    val byMerchant: List<Slice<String>>,
    /** One entry per day of the period. */
    val byDay: List<Long>,
    /** Foreign spending with no rupee value yet, so not part of [spentMinor]. */
    val missingLkr: Int,
)

object Spending {
    /** Rupees this adds to spending: negative for refunds, zero for what doesn't count. */
    fun countedMinor(t: Spend, countCash: Boolean): Long {
        val value = t.shareMinor ?: t.lkrMinor ?: return 0
        if (t.excluded) return 0
        return when (t.type) {
            TxnType.PURCHASE, TxnType.TRANSFER_OUT -> value
            TxnType.WITHDRAWAL -> if (countCash) value else 0
            TxnType.REFUND -> -value
            TxnType.CREDIT, TxnType.DECLINED -> 0
        }
    }

    /** Counted spending by category, for every period that has any. */
    fun byPeriod(all: List<Spend>, startDay: Int, zone: ZoneId, countCash: Boolean): Map<YearMonth, Map<Category, Long>> =
        all.groupBy { Period.of(day(it, zone), startDay).month }.mapValues { (_, list) ->
            list.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { countedMinor(it, countCash) } }.filterValues { it != 0L }
        }.filterValues { it.isNotEmpty() }

    private fun day(t: Spend, zone: ZoneId) = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    fun summarise(all: List<Spend>, period: Period, today: LocalDate, zone: ZoneId, countCash: Boolean): MonthSummary {
        val dated = all.map { it to day(it, zone) }
        val here = dated.filter { it.second in period }
        val counted = here.map { (t, d) -> Triple(t, d, countedMinor(t, countCash)) }.filter { it.third != 0L }

        val before = period.previous()
        val until = if (today in period) minOf(before.end, before.start.plusDays(ChronoUnit.DAYS.between(period.start, today) + 1)) else before.end
        val previous = dated.filter { it.second in before && it.second < until }
        val hasEarlier = dated.any { it.second < period.start }

        val days = LongArray(period.days)
        counted.forEach { (_, d, v) -> days[ChronoUnit.DAYS.between(period.start, d).toInt()] += v }

        fun <K> slices(key: (Spend) -> K) = counted.groupBy { key(it.first) }
            .map { (k, v) -> Slice(k, v.sumOf { it.third }, v.size) }
            .sortedByDescending { it.minor }

        return MonthSummary(
            period = period,
            spentMinor = counted.sumOf { it.third },
            moneyInMinor = here.filter { it.first.type == TxnType.CREDIT && !it.first.excluded }.sumOf { it.first.lkrMinor ?: 0 },
            previousMinor = if (hasEarlier) previous.sumOf { countedMinor(it.first, countCash) } else null,
            byCategory = slices { it.category },
            byMerchant = slices { it.merchant },
            byDay = days.toList(),
            missingLkr = here.count { (t, _) ->
                t.lkrMinor == null && t.shareMinor == null && !t.excluded && t.type != TxnType.CREDIT && t.type != TxnType.DECLINED
            },
        )
    }
}
