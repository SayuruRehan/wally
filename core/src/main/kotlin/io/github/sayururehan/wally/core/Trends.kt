package io.github.sayururehan.wally.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class TrendMonth(
    val period: Period,
    val byCategory: Map<Category, Long>,
    /** False for the running month, and for a first month that Wally only knows part of. */
    val complete: Boolean,
) {
    val total: Long = byCategory.values.sum()
    /** Spending in the [chosen] categories, or in all of them if none are chosen. */
    fun spent(chosen: Set<Category> = emptySet()): Long = if (chosen.isEmpty()) total else chosen.sumOf { byCategory[it] ?: 0 }
}

/** How a category moved against the average of the months before. */
data class Change(
    val category: Category,
    val minor: Long,
    val before: Long,
    /** The vendor behind at least half of the change, if there is one. */
    val vendor: String?,
) {
    val diff get() = minor - before
}

data class Comparison(val changes: List<Change>, val months: Int)

object Trends {
    private const val MONTHS = 12
    private const val WORTH_MENTIONING = 50_000L // Rs 500

    /** Up to the last 12 months, oldest first, ending with the running one. */
    fun months(txns: List<Spend>, current: Period, zone: ZoneId, countCash: Boolean): List<TrendMonth> {
        val oldest = txns.minByOrNull { it.occurredAt }?.let { day(it, zone) } ?: return emptyList()
        val first = Period.of(oldest, current.startDay)
        // Messages that begin mid-month would make that month look cheap.
        val firstIsWhole = ChronoUnit.DAYS.between(first.start, oldest) < 7
        val spent = Spending.byPeriod(txns, current.startDay, zone, countCash)
        return generateSequence(current) { it.previous() }.take(MONTHS).takeWhile { it.month >= first.month }
            .map { TrendMonth(it, spent[it.month].orEmpty(), complete = it != current && (it != first || firstIsWhole)) }
            .toList().reversed()
    }

    /** Average of the complete months. Null with fewer than two, as that isn't an average yet. */
    fun average(months: List<TrendMonth>, chosen: Set<Category> = emptySet()): Long? =
        months.filter { it.complete }.takeIf { it.size >= 2 }?.let { l -> l.sumOf { it.spent(chosen) } / l.size }

    /** [month] against the average of up to three complete months before it. Null if either side is missing. */
    fun compare(txns: List<Spend>, months: List<TrendMonth>, month: TrendMonth, zone: ZoneId, countCash: Boolean): Comparison? {
        if (!month.complete) return null
        val before = months.filter { it.complete && it.period.month < month.period.month }.takeLast(3)
        if (before.isEmpty()) return null
        val vendors = byVendor(txns, month.period, zone, countCash)
        val vendorsBefore = before.map { byVendor(txns, it.period, zone, countCash) }
        val changes = (before.flatMap { it.byCategory.keys } + month.byCategory.keys).toSet().map { c ->
            val now = month.spent(setOf(c))
            val was = before.sumOf { it.spent(setOf(c)) } / before.size
            val diff = now - was
            val vendor = (vendors.keys + vendorsBefore.flatMap { it.keys }).filter { it.first == c }.toSet()
                .map { k -> k.second to (vendors[k] ?: 0) - vendorsBefore.sumOf { it[k] ?: 0 } / before.size }
                .filter { (it.second > 0) == (diff > 0) }
                .maxByOrNull { kotlin.math.abs(it.second) }
                ?.takeIf { kotlin.math.abs(it.second) * 2 >= kotlin.math.abs(diff) }?.first
            Change(c, now, was, vendor)
        }.filter { ch -> kotlin.math.abs(ch.diff).let { it >= WORTH_MENTIONING && it * 10 >= ch.before } }
            .sortedByDescending { kotlin.math.abs(it.diff) }
        return Comparison(changes, before.size)
    }

    private fun byVendor(txns: List<Spend>, p: Period, zone: ZoneId, countCash: Boolean): Map<Pair<Category, String>, Long> =
        txns.filter { day(it, zone) in p }.groupBy { it.category to it.merchant }
            .mapValues { (_, l) -> l.sumOf { Spending.countedMinor(it, countCash) } }

    private fun day(t: Spend, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()
}
