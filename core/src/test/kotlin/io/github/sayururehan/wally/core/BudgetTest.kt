package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetTest {
    private val zone = ZoneId.of("Asia/Colombo")
    private fun d(s: String) = LocalDate.parse(s)
    private fun period(m: String, day: Int) = Period(YearMonth.parse(m), day)
    private data class In(override val month: String, override val amountMinor: Long, override val once: Boolean = false) : IncomeEntry
    private data class Go(override val month: String, override val percent: Double?, override val amountMinor: Long? = null) : GoalEntry
    private inner class T(day: String, override val amountMinor: Long, override val category: Category = Category.FOOD) : Spend { override val id = 0L
       
        override val type = TxnType.PURCHASE; override val currency = "LKR"; override val lkrMinor = amountMinor
        override val merchant = "Shop"; override val merchantKey = "shop"; override val excluded = false
        override val occurredAt = d(day).atTime(23, 30).atZone(zone).toInstant().toEpochMilli()
    }
    private fun bill(due: String, lkr: Long?, stopped: Boolean = false) =
        MonthlyPayment("k$due", "Bill", Category.BILLS, "LKR", lkr ?: 1, lkr, null, d(due), stopped, true)

    @Test fun monthFromPayday() {
        val p = Period.of(d("2026-12-27"), 25)
        assertEquals(d("2026-12-25"), p.start); assertEquals(d("2027-01-24"), p.last); assertEquals(31, p.days)
        assertEquals("25 Dec to 24 Jan", p.label); assertEquals("December 2026", period("2026-12", 1).label)
        assertEquals(YearMonth.parse("2026-11"), Period.of(d("2026-12-24"), 25).month)
    }
    @Test fun namedAfterTheMonthItMostlyCovers() {
        assertEquals("Jan", period("2026-12", 25).shortName); assertEquals("Dec", period("2026-12", 5).shortName)
        assertEquals("Dec", period("2026-11", 31).shortName); assertEquals("Feb", period("2026-02", 1).shortName)
    }
    @Test fun everyDayIsInExactlyOnePeriod() {
        for (start in 1..31) {
            var p = Period.of(d("2026-01-01"), start)
            var day = d("2026-01-01")
            repeat(800) {
                if (day !in p) { p = p.next() }
                assertTrue("$day start $start", day in p); assertEquals(p, Period.of(day, start))
                day = day.plusDays(1)
            }
        }
    }
    @Test fun shortMonthsStartOnTheirLastDay() {
        assertEquals(d("2026-02-28"), period("2026-02", 31).start); assertEquals(d("2026-03-30"), period("2026-02", 31).last)
    }
    @Test fun summaryFollowsThePeriod() {
        val s = Spending.summarise(
            listOf(T("2026-12-24", 100), T("2026-12-25", 200), T("2027-01-02", 300), T("2026-11-25", 10), T("2026-11-27", 20), T("2026-11-28", 40)),
            period("2026-12", 25), d("2026-12-27"), zone, true,
        )
        assertEquals(500L, s.spentMinor); assertEquals(31, s.byDay.size); assertEquals(200L, s.byDay[0]); assertEquals(300L, s.byDay[8])
        assertEquals(30L, s.previousMinor) // 25 to 27 November, the first three days
    }
    @Test fun leftToSpend() {
        val b = Budgets.of(
            period("2026-12", 1), d("2026-12-20"), 9_200_000, listOf(In("2026-10", 20_000_000)), listOf(Go("2026-10", 20.0)),
            listOf(bill("2026-12-28", 800_000), bill("2027-01-05", 999_999), bill("2026-12-25", 777, stopped = true)),
        )!!
        assertEquals(4_000_000L, b.goalMinor); assertEquals(800_000L, b.billsDueMinor); assertEquals(1, b.billsDue)
        assertEquals(6_000_000L, b.leftMinor); assertEquals(12, b.daysLeft); assertEquals(500_000L, b.perDayMinor)
    }
    @Test fun overspentHasNoDailyAmount() {
        val b = Budgets.of(period("2026-12", 1), d("2026-12-31"), 500, listOf(In("2026-12", 400)), emptyList(), emptyList())!!
        assertEquals(-100L, b.leftMinor); assertEquals(0L, b.perDayMinor); assertEquals(1, b.daysLeft); assertNull(b.goalMinor); assertEquals(-25, b.savedPercent)
    }
    @Test fun incomeCanChangeForOneMonthOrFromAMonth() {
        val e = listOf(In("2026-10", 100), In("2026-12", 200), In("2026-11", 150, once = true))
        fun at(m: String) = Budgets.income(e, period(m, 1))
        assertNull(at("2026-09")); assertEquals(100L, at("2026-10")); assertEquals(150L, at("2026-11")); assertEquals(200L, at("2027-03"))
    }
    @Test fun goalsCanBeFixedOrRemoved() {
        val g = listOf(Go("2026-10", 10.0), Go("2026-11", null, 5000), Go("2026-12", null))
        fun at(m: String) = Budgets.goalEntry(g, period(m, 1))?.let { Budgets.goalMinor(it, 20000) }
        assertEquals(2000L, at("2026-10")); assertEquals(5000L, at("2026-11")); assertNull(at("2026-12")); assertNull(at("2026-09"))
    }
    @Test fun historyJudgesFinishedMonthsOnly() {
        val h = Budgets.history(
            listOf(T("2026-12-05", 1), T("2026-11-05", 700), T("2026-10-05", 950), T("2026-08-05", 5)), period("2026-12", 1), zone, true,
            listOf(In("2026-10", 1000)), listOf(Go("2026-10", 20.0)),
        )
        assertEquals(listOf("2026-11", "2026-10"), h.map { it.period.month.toString() })
        assertEquals(listOf(true, false), h.map { it.goalReached }); assertEquals(listOf(30, 5), h.map { it.savedPercent }); assertTrue(h.all { it.finished })
    }
    @Test fun limitLevels() {
        fun level(spent: Long) = LimitUse(Category.FOOD, 1000, spent).level
        assertEquals(listOf(0, 80, 80, 100, 100), listOf(799L, 800L, 999L, 1000L, 5000L).map(::level)); assertEquals(0, level(-50))
    }
    @Test fun usualSpendingAveragesPastMonths() {
        val u = Limits.usual(listOf(T("2026-12-05", 9999), T("2026-11-05", 300), T("2026-10-05", 100)), period("2026-12", 1), zone, true)
        assertEquals(mapOf(Category.FOOD to 200L), u)
    }
}
