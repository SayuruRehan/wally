package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.ZoneId

/** The parts of a month's summary that no other screen has. */
data class Recap<T : Spend>(val biggest: List<T>, val payments: Int, val quietDays: Int)

object Recaps {
    private const val NEWS_DAYS = 10L

    fun <T : Spend> of(txns: List<T>, s: MonthSummary, zone: ZoneId, countCash: Boolean): Recap<T> {
        val counted = txns.filter { java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() in s.period && Spending.countedMinor(it, countCash) > 0 }
        return Recap(counted.sortedByDescending { Spending.countedMinor(it, countCash) }.take(5), counted.size, s.byDay.count { it == 0L })
    }

    /** The month that has just ended, if it is recent enough to be news and has [spent] in it. */
    fun ready(current: Period, today: LocalDate, spent: (Period) -> Boolean): Period? =
        current.previous().takeIf { today < current.start.plusDays(NEWS_DAYS) && spent(it) }
}

/** Bills that are nearly due. */
object Reminders {
    private const val DAYS_BEFORE = 2L

    fun due(monthly: List<MonthlyPayment>, today: LocalDate): List<MonthlyPayment> =
        monthly.filter { !it.stopped && it.nextDue >= today && it.nextDue <= today.plusDays(DAYS_BEFORE) }.sortedBy { it.nextDue }

    /** Changes when the next one comes round, so each bill is announced once a month. */
    fun id(m: MonthlyPayment) = "${m.merchantKey}:${m.nextDue}"

    /** Nobody wants to hear about a bill at night. */
    fun goodTime(hour: Int) = hour in 8..21
}
