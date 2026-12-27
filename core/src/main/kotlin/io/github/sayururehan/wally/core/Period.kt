package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * One of the user's months. It starts on the day they choose, such as payday, and is named after the
 * calendar month it starts in. If that month is too short for the day, it starts on the last day.
 */
data class Period(val month: YearMonth, val startDay: Int) {
    val start: LocalDate = month.atDay(minOf(startDay, month.lengthOfMonth()))
    /** The first day after the period. */
    val end: LocalDate = month.plusMonths(1).let { it.atDay(minOf(startDay, it.lengthOfMonth())) }
    val last: LocalDate get() = end.minusDays(1)
    val days: Int = ChronoUnit.DAYS.between(start, end).toInt()

    operator fun contains(day: LocalDate) = day >= start && day < end
    fun previous() = Period(month.minusMonths(1), startDay)
    fun next() = Period(month.plusMonths(1), startDay)

    /** "December 2026", or "25 Dec to 24 Jan" when it doesn't match a calendar month. */
    val label: String
        get() = if (startDay == 1) month.format(MONTH) else "${start.format(DAY)} to ${last.format(DAY)}"

    /** "Jan" for 25 Dec to 24 Jan: the calendar month that most of the days fall in. */
    val shortName: String get() = start.plusDays(days / 2L).format(SHORT)

    companion object {
        private val SHORT = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
        private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
        private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        fun of(day: LocalDate, startDay: Int): Period {
            val p = Period(YearMonth.from(day), startDay)
            return if (day < p.start) p.previous() else p
        }
    }
}
