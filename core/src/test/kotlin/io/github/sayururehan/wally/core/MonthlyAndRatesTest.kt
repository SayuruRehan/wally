package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class MonthlyAndRatesTest {
    private val zone = ZoneId.of("Asia/Colombo")
    private inner class T(val day: String, override val merchant: String, override val amountMinor: Long, override val category: Category, override val currency: String = "LKR") : Spend { override val id = 0L
       
        override val type = TxnType.PURCHASE
        override val merchantKey = Merchant.keyOf(merchant)
        override val lkrMinor = amountMinor.takeIf { currency == "LKR" }
        override val excluded = false
        override val occurredAt = LocalDate.parse(day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }
    private data class C(override val merchantKey: String, override val hidden: Boolean, override val name: String = "Gym", override val day: Int = 31) : MonthlyChoice {
        override val category = Category.HEALTH; override val currency = "LKR"; override val amountMinor = 500000L
    }
    private fun list(vararg t: T, choices: List<C> = emptyList(), today: String = "2026-12-27") = Monthly.list(t.toList(), choices, LocalDate.parse(today), zone)

    @Test fun findsASubscription() {
        val m = list(T("2026-10-09", "App", 2000, Category.SOFTWARE, "USD"), T("2026-11-09", "App", 2000, Category.SOFTWARE, "USD"), T("2026-12-09", "App", 2000, Category.SOFTWARE, "USD")).single()
        assertEquals(LocalDate.parse("2027-01-09"), m.nextDue); assertFalse(m.stopped); assertFalse(m.addedByUser)
    }
    @Test fun twoAreEnoughOnlyForUsualKinds() {
        assertEquals(1, list(T("2026-11-20", "Phone", 100000, Category.BILLS), T("2026-12-20", "Phone", 180000, Category.BILLS)).size)
        assertEquals(0, list(T("2026-11-20", "Shoes", 100000, Category.SHOPPING), T("2026-12-20", "Shoes", 100000, Category.SHOPPING)).size)
    }
    @Test fun topUpsAreNotMonthly() =
        assertEquals(0, list(T("2026-10-11", "Pod", 1000, Category.SOFTWARE, "USD"), T("2026-10-24", "Pod", 1000, Category.SOFTWARE, "USD")).size)
    @Test fun frequentShoppingIsNotMonthly() {
        val visits = (0L until 90L step 5).map { T(LocalDate.parse("2026-09-25").plusDays(it).toString(), "Market", 500000, Category.GROCERIES) }
        assertEquals(0, list(*visits.toTypedArray()).size)
    }
    @Test fun differentPricesAreNotASubscription() =
        assertEquals(0, list(T("2026-11-09", "App", 1000, Category.SOFTWARE), T("2026-12-09", "App", 5000, Category.SOFTWARE)).size)
    @Test fun noticesWhenOneStops() =
        assertTrue(list(T("2026-08-09", "App", 1000, Category.SOFTWARE), T("2026-09-09", "App", 1000, Category.SOFTWARE)).single().stopped)
    @Test fun userChoicesWin() {
        val app = arrayOf(T("2026-11-09", "App", 1000, Category.SOFTWARE), T("2026-12-09", "App", 1000, Category.SOFTWARE))
        assertEquals(0, list(*app, choices = listOf(C("app", hidden = true))).size)
        assertTrue(list(*app, choices = listOf(C("app", hidden = false))).single().addedByUser)
        val gym = list(choices = listOf(C("gym", hidden = false)), today = "2026-02-10").single()
        assertEquals(LocalDate.parse("2026-02-28"), gym.nextDue); assertNull(gym.lastPaid)
    }
    @Test fun convertsWithTheBanksCharge() {
        assertEquals(665944L, Rates.toLkr(2000, 332.97180004, 0.0))
        assertEquals(689252L, Rates.toLkr(2000, 332.97180004, 3.5))
        val table = mapOf("LKR" to 300.0, "EUR" to 0.75)
        assertEquals(400.0, Rates.lkrPerUnit(table::get, "EUR")!!, 1e-9)
        assertEquals(300.0, Rates.lkrPerUnit(table::get, "USD")!!, 1e-9)
        assertNull(Rates.lkrPerUnit(table::get, "XYZ"))
    }
}
