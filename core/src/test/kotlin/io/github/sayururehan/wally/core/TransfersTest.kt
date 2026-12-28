package io.github.sayururehan.wally.core

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransfersTest {
    private val zone = ZoneId.of("Asia/Colombo")
    private var next = 0L
    private data class T(
        override val id: Long, override val merchant: String, val rupees: Long, override val occurredAt: Long, override val category: Category,
        override val merchantKey: String, override val excluded: Boolean = false, override val type: TxnType = TxnType.TRANSFER_OUT, override val bank: String? = "ComBank",
    ) : Recorded {
        override val amountMinor = rupees * 100; override val currency = "LKR"; override val lkrMinor = amountMinor; override val account: String? = null
    }
    private val noName = Merchant.keyOf(Merchants.ONLINE_TRANSFER)
    private fun t(day: String, rupees: Long, name: String = Merchants.ONLINE_TRANSFER, category: Category = Category.TRANSFERS, key: String = noName) =
        T(++next, name, rupees, LocalDate.parse(day).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(), category, key)
    private val rent = Category("own:rent")

    @Test fun findsTransfersWithoutAName() {
        val plain = t("2026-12-01", 2000); val byAccount = t("2026-12-02", 1900, "Account ending 8871", key = "accountending8871")
        val list = listOf(
            plain, byAccount, t("2026-12-03", 100, "Nimal"), t("2026-12-04", 100, "Nimal Perera", key = "nimalperera"),
            t("2026-12-05", 5).copy(excluded = true), t("2026-12-06", 5).copy(bank = null), t("2026-12-07", 5).copy(type = TxnType.PURCHASE),
        )
        assertEquals(listOf(plain, byAccount), Transfers.unnamed(list))
    }
    @Test fun suggestsWhoGotTheSameAmountFirst() {
        val past = listOf(
            t("2026-10-01", 45000, "Landlord", rent), t("2026-11-01", 45000, "Landlord", rent),
            t("2026-10-05", 2000, "Nimal"), t("2026-10-15", 2500, "Nimal"), t("2026-11-05", 1500, "nimal", Category.FOOD),
            t("2026-11-09", 5200, "Kamala"),
            t("2026-11-10", 45000, "Credit card").copy(excluded = true),
        )
        fun names(rupees: Long, typed: String = "") = Transfers.suggest(t("2026-12-01", rupees), past, typed).map { it.name }
        assertEquals(listOf("Landlord", "nimal", "Kamala"), names(45000)); assertEquals("Kamala", names(5000).first()); assertEquals("nimal", names(9999).first())
        assertEquals(listOf("Landlord"), names(2000, "land")); assertEquals(rent, Transfers.suggest(t("2026-12-01", 45000), past).first().category)
        assertEquals("the latest choice", Category.FOOD, Transfers.suggest(t("2026-12-01", 2000), past).first().category)
    }
    @Test fun knowsThePayee() {
        assertNull(Transfers.payeeKey(t("2026-12-01", 1))); assertEquals("landlord", Transfers.payeeKey(t("2026-12-01", 1, "Landlord")))
        assertEquals("keells", Transfers.payeeKey(t("2026-12-01", 1, "My shop", key = "keells")))
    }
    @Test fun aNamedMonthlyTransferIsABill() {
        val today = LocalDate.parse("2026-12-20")
        val named = listOf("2026-10-01", "2026-11-01", "2026-12-01").map { t(it, 45000, "Landlord", rent) }
        val m = Monthly.list(named, emptyList(), today, zone).single()
        assertEquals("landlord", m.merchantKey); assertEquals(LocalDate.parse("2027-01-01"), m.nextDue)
        assertEquals(0, Monthly.list(listOf("2026-10-01", "2026-11-01", "2026-12-01").map { t(it, 45000) }, emptyList(), today, zone).size)
    }
    @Test fun remindsTwoDaysBeforeAndOncePerMonth() {
        val named = listOf("2026-10-01", "2026-11-01", "2026-12-01").map { t(it, 45000, "Landlord", rent) }
        fun due(day: String) = LocalDate.parse(day).let { Reminders.due(Monthly.list(named, emptyList(), it, zone), it) }
        assertEquals(0, due("2026-12-29").size); assertEquals(1, due("2026-12-30").size); assertEquals(1, due("2027-01-01").size); assertEquals(0, due("2027-01-02").size)
        assertEquals("landlord:2027-01-01", Reminders.id(due("2026-12-31").single()))
        assertFalse(Reminders.goodTime(3)); assertTrue(Reminders.goodTime(9)); assertFalse(Reminders.goodTime(22))
    }
    @Test fun recapOfAMonth() {
        val list = listOf(t("2026-11-02", 500), t("2026-11-02", 900), t("2026-11-09", 100), t("2026-11-10", 9000).copy(excluded = true), t("2026-12-01", 7000)) + (1..5).map { t("2026-11-20", 10) }
        val p = Period.of(LocalDate.parse("2026-11-15"), 1)
        val r = Recaps.of(list, Spending.summarise(list, p, LocalDate.parse("2026-12-02"), zone, true), zone, true)
        assertEquals(listOf(900L, 500L, 100L, 10L, 10L), r.biggest.map { it.rupees }); assertEquals(8, r.payments); assertEquals(27, r.quietDays)
    }
    @Test fun recapIsNewsForTenDays() {
        val now = Period.of(LocalDate.parse("2026-12-05"), 1)
        fun ready(day: String, spent: Boolean = true) = Recaps.ready(now, LocalDate.parse(day)) { spent }
        assertEquals(now.previous(), ready("2026-12-01")); assertEquals(now.previous(), ready("2026-12-10")); assertNull(ready("2026-12-11")); assertNull(ready("2026-12-01", false))
    }
}
