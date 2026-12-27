package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val zone = ZoneId.of("Asia/Colombo")
    private data class T(
        override val type: TxnType, override val amountMinor: Long, val day: String,
        override val merchant: String = "Shop", override val category: Category = Category.OTHER,
        override val currency: String = "LKR", override val lkrMinor: Long? = amountMinor, override val excluded: Boolean = false,
    ) : Spend { override val id = 0L
       
        override val merchantKey = Merchant.keyOf(merchant)
        override val occurredAt = LocalDate.parse(day).atTime(12, 0).atZone(ZoneId.of("Asia/Colombo")).toInstant().toEpochMilli()
    }
    private fun sum(vararg t: T, today: String = "2026-12-15", month: String = "2026-12", cash: Boolean = true) =
        Spending.summarise(t.toList(), Period(YearMonth.parse(month), 1), LocalDate.parse(today), zone, cash)

    @Test fun totalsCountOnlySpending() {
        val s = sum(
            T(TxnType.PURCHASE, 1000, "2026-12-01"), T(TxnType.REFUND, 300, "2026-12-02"),
            T(TxnType.DECLINED, 9999, "2026-12-03"), T(TxnType.CREDIT, 50000, "2026-12-03"),
            T(TxnType.WITHDRAWAL, 200, "2026-12-04"), T(TxnType.PURCHASE, 700, "2026-12-05", excluded = true),
        )
        assertEquals(900L, s.spentMinor); assertEquals(50000L, s.moneyInMinor)
        assertEquals(31, s.byDay.size); assertEquals(1000L, s.byDay[0]); assertEquals(-300L, s.byDay[1])
    }
    @Test fun cashCanBeLeftOut() = assertEquals(0L, sum(T(TxnType.WITHDRAWAL, 200, "2026-12-04"), cash = false).spentMinor)
    @Test fun runningMonthComparesToTheSameDay() {
        val s = sum(T(TxnType.PURCHASE, 100, "2026-11-10"), T(TxnType.PURCHASE, 5000, "2026-11-20"))
        assertEquals(100L, s.previousMinor)
    }
    @Test fun finishedMonthComparesToTheWholeMonth() =
        assertEquals(5100L, sum(T(TxnType.PURCHASE, 100, "2026-10-10"), T(TxnType.PURCHASE, 5000, "2026-10-20"), month = "2026-11").previousMinor)
    @Test fun noComparisonWithoutHistory() = assertNull(sum(T(TxnType.PURCHASE, 100, "2026-12-10")).previousMinor)
    @Test fun foreignSpendIsFlaggedNotGuessed() {
        val s = sum(T(TxnType.PURCHASE, 999, "2026-12-01", currency = "USD", lkrMinor = null))
        assertEquals(0L, s.spentMinor); assertEquals(1, s.missingLkr)
    }
    @Test fun merchants() {
        fun m(s: String, t: TxnType = TxnType.PURCHASE) = Merchants.identify(s, t)
        assertEquals(Merchant("Uber Eats", Category.FOOD), m("UBER   *EATS COLOMBO LK"))
        assertEquals(Merchant("Uber", Category.TRANSPORT), m("UBER *TRIP HELP.UBER.COM"))
        assertEquals("Mintpay", m("MINTPAY PVT LTD").name)
        assertEquals(Merchant("Lakmal Pharmacy", Category.HEALTH), m("LAKMAL PHARMACY COLOMBO 03 LK"))
        assertEquals(Merchant("Nimal", Category.TRANSFERS), m("NIMAL", TxnType.TRANSFER_OUT))
        assertEquals("Colombo", m("COLOMBO").name)
        assertEquals(Merchant("Cloudflare", Category.SOFTWARE), m("CLOUDFLARE +15550100000 US"))
        assertEquals(Merchant("ChatGPT", Category.SOFTWARE), m("OPENAI *CHATGPT SUBSCR +15550100000 US"))
        assertEquals("Some APP", m("SOME APP +15550100000 CA US").name)
        assertEquals(Merchant("ATM Moratuwa", Category.CASH), m("Moratuwa-------------- Moratuwa----- LK", TxnType.WITHDRAWAL))
        assertEquals("AWS", m("Amazon web services").name)
        assertEquals(Merchant("ChatGPT", Category.SOFTWARE), Merchants.refresh("Openai Chatgpt Subscr +15550100000 US", TxnType.PURCHASE))
        assertEquals("ATM Kandy Branch", Merchants.refresh("ATM Kandy Branch", TxnType.WITHDRAWAL).name)
        assertEquals(m("ABC HARDWARE LK").key, m("Abc  Hardware").key)
    }
    @Test fun money() {
        assertEquals(123450L, Money.parse("1,234.5")); assertNull(Money.parse("abc")); assertNull(Money.parse("-5"))
        assertEquals("Rs 1,234.50", Money.format(123450)); assertEquals("USD 9.99", Money.format(999, "USD"))
        assertEquals("−Rs 3", Money.format(-300, cents = false)); assertEquals("1234.50", Money.plain(123450))
    }
    @Test fun versions() {
        assertTrue(Versions.isNewer("v0.10.0", "0.9.9")); assertFalse(Versions.isNewer("v1.0.0", "1.0.0"))
        assertFalse(Versions.isNewer("v0.9.0", "1.0.0")); assertFalse(Versions.isNewer("nightly", "1.0.0"))
    }
}
