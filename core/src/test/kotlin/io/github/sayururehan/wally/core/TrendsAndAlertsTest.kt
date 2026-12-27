package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendsAndAlertsTest {
    private val zone = ZoneId.of("Asia/Colombo")
    private var next = 1L
    private inner class T(
        at: String, override val merchant: String, rupees: Long, override val category: Category = Category.FOOD,
        override val type: TxnType = TxnType.PURCHASE, override val currency: String = "LKR", override val excluded: Boolean = false,
    ) : Spend {
        override val id = next++
        override val amountMinor = rupees * 100
        override val lkrMinor = amountMinor
        override val merchantKey = Merchant.keyOf(merchant)
        override val occurredAt = LocalDateTime.parse(if ("T" in at) at else "${at}T12:00").atZone(zone).toInstant().toEpochMilli()
    }
    private val dec = Period(YearMonth.parse("2026-12"), 1)
    private fun months(t: List<Spend>) = Trends.months(t, dec, zone, true)
    private fun compare(t: List<Spend>, m: String) = months(t).let { ms -> Trends.compare(t, ms, ms.first { it.period.month.toString() == m }, zone, true) }

    private val year = listOf(
        T("2026-08-20", "Cafe", 9999), // Only part of August is known.
        T("2026-09-05", "Cafe", 3000), T("2026-10-05", "Cafe", 5000), T("2026-11-05", "Uber Eats", 9000), T("2026-11-06", "Cafe", 4000),
        T("2026-09-07", "Shop", 2000, Category.SHOPPING), T("2026-12-02", "Cafe", 100),
    )
    @Test fun monthsKnowWhichAreComplete() {
        val m = months(year)
        assertEquals(listOf("2026-08", "2026-09", "2026-10", "2026-11", "2026-12"), m.map { it.period.month.toString() })
        assertEquals(listOf(false, true, true, true, false), m.map { it.complete })
        assertEquals((5000L + 5000 + 13000) * 100 / 3, Trends.average(m)); assertEquals(200000L / 3, Trends.average(m, setOf(Category.SHOPPING)))
        assertEquals(Trends.average(m), Trends.average(m, setOf(Category.SHOPPING, Category.FOOD)))
    }
    @Test fun monthsWithoutSpendingStillCount() {
        val m = months(listOf(T("2026-09-01", "Cafe", 100), T("2026-11-01", "Cafe", 300)))
        assertEquals(listOf(10000L, 0L, 30000L, 0L), m.map { it.total })
    }
    @Test fun atMostTwelveMonths() = assertEquals(12, months(listOf(T("2024-01-01", "Cafe", 1))).size)
    @Test fun saysWhatChangedAndWhy() {
        val c = compare(year, "2026-11")!!
        assertEquals(2, c.months); val food = c.changes.first()
        assertEquals(Category.FOOD, food.category); assertEquals(900000L, food.diff); assertEquals("Uber Eats", food.vendor)
        val shop = c.changes[1]; assertEquals(-100000L, shop.diff); assertEquals("Shop", shop.vendor)
    }
    @Test fun unfinishedMonthsAreNotCompared() { assertNull(compare(year, "2026-12")); assertNull(compare(year, "2026-08")); assertNull(compare(year, "2026-09")) }

    private fun alerts(vararg t: Spend, today: String = "2026-12-27") = LocalDate.parse(today).let { d ->
        Alerts.find(t.toList(), Monthly.list(t.toList(), emptyList(), d, zone), d.atTime(23, 0).atZone(zone).toInstant().toEpochMilli())
    }
    @Test fun doubleCharge() {
        val a = alerts(T("2026-12-20T10:00", "Cafe", 500), T("2026-12-20T10:03", "Cafe", 500)).single()
        assertEquals(Alert.Kind.DOUBLE_CHARGE, a.kind); assertEquals("Two payments of Rs 500.00, 3 minutes apart.", a.detail)
        assertEquals(1, alerts(T("2026-12-20T10:00", "Cafe", 500), T("2026-12-20T10:00", "Cafe", 500)).size)
    }
    @Test fun notADoubleCharge() {
        assertEquals(0, alerts(T("2026-12-20T10:00", "Cafe", 500), T("2026-12-20T10:30", "Cafe", 500)).size)
        assertEquals(0, alerts(T("2026-12-20T10:00", "Cafe", 500), T("2026-12-20T10:03", "Cafe", 600)).size)
        assertEquals(0, alerts(T("2026-12-20T10:00", "Cafe", 500), T("2026-12-20T10:03", "Cafe", 500), T("2026-12-21", "Cafe", 500, type = TxnType.REFUND)).size)
        assertEquals(0, alerts(T("2026-11-20T10:00", "Cafe", 500), T("2026-11-20T10:03", "Cafe", 500)).size)
    }
    private fun sub(vararg price: Long, c: Category = Category.SOFTWARE) =
        price.mapIndexed { i, p -> T(LocalDate.parse("2026-12-20").minusMonths(price.size - 1L - i).toString(), "App", p, c, currency = "USD") }.toTypedArray()
    @Test fun priceRise() {
        val a = alerts(*sub(20, 20, 30)).single()
        assertEquals(Alert.Kind.PRICE_RISE, a.kind); assertEquals("USD 30.00 this time, up from USD 20.00.", a.detail)
        assertEquals(1, alerts(*sub(20, 20, 21)).size)
    }
    @Test fun samePriceLowerPriceAndBillsAreFine() {
        assertEquals(0, alerts(*sub(20, 20, 20)).size); assertEquals(0, alerts(*sub(20, 20, 15)).size); assertEquals(0, alerts(*sub(20, 20, 30, c = Category.BILLS)).size)
    }
    @Test fun aNewPriceDoesntEndTheSubscription() {
        val m = Monthly.list(sub(20, 20, 30).toList(), emptyList(), LocalDate.parse("2026-12-27"), zone).single()
        assertEquals(3000L, m.amountMinor); assertEquals(2000L, m.previousMinor); assertEquals(LocalDate.parse("2027-01-20"), m.nextDue)
    }
    @Test fun largeForThatVendor() {
        val usual = (1..4).map { T("2026-12-0$it", "Market", 2000, Category.GROCERIES) }.toTypedArray()
        val a = alerts(*usual, T("2026-12-20", "Market", 9000, Category.GROCERIES)).single()
        assertEquals("Unusually large payment at Market", a.title); assertTrue(a.detail.contains("around Rs 2,000 there"))
        assertEquals(0, alerts(*usual, T("2026-12-20", "Market", 5000, Category.GROCERIES)).size)
    }
    @Test fun noAlertsAboutWhatTheUserTypedIn() {
        fun typed(t: Spend) = object : Recorded, Spend by t { override val bank: String? = null; override val account: String? = null }
        val twice = listOf(T("2026-12-20T10:00", "Cafe", 500), T("2026-12-20T10:03", "Cafe", 500))
        assertEquals(1, alerts(*twice.toTypedArray()).size); assertEquals(0, alerts(*twice.map { typed(it) }.toTypedArray()).size)
    }
    @Test fun largestInThreeMonths() {
        val usual = (1..20).map { T("2026-11-%02d".format(it), "Shop $it", 3000, Category.SHOPPING) }.toTypedArray()
        assertEquals("Large payment at Tv Store", alerts(*usual, T("2026-12-20", "Tv Store", 80000, Category.SHOPPING)).single().title)
        assertEquals(0, alerts(*usual.take(5).toTypedArray(), T("2026-12-20", "Tv Store", 80000, Category.SHOPPING)).size)
    }
}
