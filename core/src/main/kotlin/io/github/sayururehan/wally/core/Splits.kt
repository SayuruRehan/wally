package io.github.sayururehan.wally.core

import java.math.BigInteger

enum class SplitBy(val label: String) { EQUAL("Equally"), AMOUNTS("Amounts"), PERCENT("Percent"), SHARES("Shares") }

/** What one person paid towards an expense, and what their part of it is. */
interface Part {
    val person: Long
    val paidMinor: Long
    val owedMinor: Long
}

data class Debt(val from: Long, val to: Long, val minor: Long)

/** An expense divided between people. [owed] is null until the numbers add up, and [left] is what is still missing (or, below zero, too much). */
class Division(val owed: Map<Long, Long>?, val left: Long)

/** The arithmetic of shared expenses. Every cent ends up with someone. */
object Splits {
    private const val WHOLE = 100_00L
    private const val NEARLY = 10L // Three times 33.33% is as good as 100%.

    /** [weights] are cents for AMOUNTS, hundredths of a percent for PERCENT, and any number for SHARES. For EQUAL, everyone with a weight takes part. */
    fun divide(by: SplitBy, totalMinor: Long, weights: Map<Long, Long>): Division {
        val w = weights.filterValues { it > 0 }
        val sum = w.values.sum()
        val left = when (by) { SplitBy.AMOUNTS -> totalMinor - sum; SplitBy.PERCENT -> WHOLE - sum; else -> 0 }
        val fits = totalMinor > 0 && w.isNotEmpty() && when (by) { SplitBy.AMOUNTS -> left == 0L; SplitBy.PERCENT -> kotlin.math.abs(left) <= NEARLY; else -> true }
        if (!fits) return Division(null, left)
        val parts = portions(totalMinor, if (by == SplitBy.EQUAL) w.map { 1L } else w.values.toList())
        return Division(w.keys.zip(parts).toMap(), left)
    }

    /** Divides in proportion. Cents that don't divide go to those who were rounded down the most. */
    fun portions(total: Long, weights: List<Long>): List<Long> {
        val sum = BigInteger.valueOf(weights.sum())
        val exact = weights.map { (BigInteger.valueOf(total) * BigInteger.valueOf(it)).divideAndRemainder(sum) }
        val parts = exact.map { it[0].toLong() }.toMutableList()
        exact.indices.sortedByDescending { exact[it][1] }.take((total - parts.sum()).toInt()).forEach { parts[it]++ }
        return parts
    }

    /** What each person should get back. Below zero, they still have to pay. */
    fun balances(expenses: List<List<Part>>): Map<Long, Long> =
        expenses.flatten().groupBy { it.person }.mapValues { (_, l) -> l.sumOf { it.paidMinor - it.owedMinor } }

    /** The fewest payments this can find that settle everyone. Two people may pay each other without ever having shared an expense. */
    fun simplest(balances: Map<Long, Long>): List<Debt> {
        val rest = balances.filterValues { it != 0L }.toMutableMap()
        val debts = mutableListOf<Debt>()
        fun pay(from: Long, to: Long, minor: Long) {
            debts += Debt(from, to, minor)
            listOf(from to minor, to to -minor).forEach { (p, change) -> rest[p] = rest.getValue(p) + change; if (rest[p] == 0L) rest.remove(p) }
        }
        // Two people who owe and are owed the same amount settle in one go.
        rest.filterValues { it < 0 }.toList().sortedBy { it.second }.forEach { (from, minor) ->
            rest.entries.firstOrNull { it.value == -minor }?.key?.let { pay(from, it, -minor) }
        }
        while (rest.values.any { it < 0 } && rest.values.any { it > 0 }) {
            val from = rest.minBy { it.value }; val to = rest.maxBy { it.value }
            pay(from.key, to.key, minOf(-from.value, to.value))
        }
        return debts.sortedByDescending { it.minor }
    }

    /** Who owes whom from the expenses they shared, without passing debts on through others. */
    fun direct(expenses: List<List<Part>>): List<Debt> {
        val between = mutableMapOf<Pair<Long, Long>, Long>()
        for (e in expenses) simplest(balances(listOf(e))).forEach { d ->
            // One number per pair of people, counted from the lower id to the higher.
            if (d.from < d.to) between.merge(d.from to d.to, d.minor, Long::plus) else between.merge(d.to to d.from, -d.minor, Long::plus)
        }
        return between.mapNotNull { (pair, v) -> if (v > 0) Debt(pair.first, pair.second, v) else if (v < 0) Debt(pair.second, pair.first, -v) else null }.sortedByDescending { it.minor }
    }
}
