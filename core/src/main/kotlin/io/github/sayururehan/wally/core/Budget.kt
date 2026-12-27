package io.github.sayururehan.wally.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Income from [month] onwards, or for that month alone when [once]. */
interface IncomeEntry {
    val month: String
    val once: Boolean
    val amountMinor: Long
}

/** Saving goal from [month] onwards: a share of income or a fixed amount. Both null means no goal. */
interface GoalEntry {
    val month: String
    val percent: Double?
    val amountMinor: Long?
}

data class Budget(
    val period: Period,
    val incomeMinor: Long,
    /** Null if the user has no goal. */
    val goalMinor: Long?,
    val spentMinor: Long,
    /** Monthly payments that should still arrive in this period. */
    val billsDueMinor: Long,
    val billsDue: Int,
    /** Days left including today. Zero once the period is over. */
    val daysLeft: Int,
) {
    val finished get() = daysLeft == 0
    val leftMinor get() = incomeMinor - (goalMinor ?: 0) - spentMinor - billsDueMinor
    val perDayMinor get() = if (daysLeft > 0 && leftMinor > 0) leftMinor / daysLeft else 0
    val savedMinor get() = incomeMinor - spentMinor
    val savedPercent get() = if (incomeMinor > 0) Math.floorDiv(savedMinor * 100, incomeMinor).toInt() else 0
    val goalReached get() = goalMinor?.let { savedMinor >= it }
}

object Budgets {
    // Months are stored as "2026-12", so comparing the text compares the dates.
    fun income(entries: List<IncomeEntry>, p: Period): Long? {
        val m = p.month.toString()
        return (entries.firstOrNull { it.once && it.month == m } ?: entries.filter { !it.once && it.month <= m }.maxByOrNull { it.month })
            ?.amountMinor?.takeIf { it > 0 }
    }

    fun goalEntry(entries: List<GoalEntry>, p: Period): GoalEntry? =
        entries.filter { it.month <= p.month.toString() }.maxByOrNull { it.month }?.takeIf { it.percent != null || it.amountMinor != null }

    fun goalMinor(g: GoalEntry, income: Long): Long = g.percent?.let {
        BigDecimal.valueOf(income).multiply(BigDecimal.valueOf(it)).movePointLeft(2).setScale(0, RoundingMode.HALF_UP).toLong()
    } ?: g.amountMinor ?: 0

    /** Null if there is no income for the period. */
    fun of(
        p: Period, today: LocalDate, spentMinor: Long, incomes: List<IncomeEntry>, goals: List<GoalEntry>, monthly: List<MonthlyPayment>,
    ): Budget? {
        val income = income(incomes, p) ?: return null
        val due = if (today in p) monthly.filter { !it.stopped && it.nextDue < p.end } else emptyList()
        return Budget(
            p, income, goalEntry(goals, p)?.let { goalMinor(it, income) }, spentMinor,
            billsDueMinor = due.sumOf { it.lkrMinor ?: 0 }, billsDue = due.size,
            daysLeft = if (today < p.end) ChronoUnit.DAYS.between(maxOf(today, p.start), p.end).toInt() else 0,
        )
    }

    /** Finished periods with an income and some spending, newest first. */
    fun history(
        txns: List<Spend>, current: Period, zone: ZoneId, countCash: Boolean, incomes: List<IncomeEntry>, goals: List<GoalEntry>, limit: Int = 12,
    ): List<Budget> {
        val spent = Spending.byPeriod(txns, current.startDay, zone, countCash)
        return generateSequence(current.previous()) { it.previous() }.take(limit)
            .filter { it.month in spent }
            .mapNotNull { of(it, current.start, spent.getValue(it.month).values.sum(), incomes, goals, emptyList()) }.toList()
    }
}

data class LimitUse(val category: Category, val limitMinor: Long, val spentMinor: Long) {
    val percent: Int get() = if (limitMinor > 0) (spentMinor.coerceAtLeast(0) * 100 / limitMinor).toInt() else 0
    /** 0, 80 (close to the limit) or 100 (at or over it). */
    val level: Int get() = if (percent >= 100) 100 else if (percent >= 80) 80 else 0
}

object Limits {
    fun use(limits: Map<Category, Long>, spent: Map<Category, Long>): List<LimitUse> =
        limits.map { (c, l) -> LimitUse(c, l, spent[c] ?: 0) }.sortedByDescending { it.percent }

    /** What the user usually spends on a category: the average of up to three finished periods. */
    fun usual(txns: List<Spend>, current: Period, zone: ZoneId, countCash: Boolean): Map<Category, Long> {
        val spent = Spending.byPeriod(txns, current.startDay, zone, countCash)
        val past = generateSequence(current.previous()) { it.previous() }.take(3).mapNotNull { spent[it.month] }.toList()
        if (past.isEmpty()) return emptyMap()
        return past.flatMap { it.keys }.toSet().associateWith { c -> past.sumOf { it[c] ?: 0 } / past.size }.filterValues { it > 0 }
    }
}
