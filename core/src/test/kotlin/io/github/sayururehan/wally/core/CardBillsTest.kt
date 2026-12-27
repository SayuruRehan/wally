package io.github.sayururehan.wally.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CardBillsTest {
    private data class R(
        override val type: TxnType, override val merchant: String, val rupees: Long, val day: Int,
        override val excluded: Boolean = false, override val bank: String? = "A", override val currency: String = "LKR",
    ) : Recorded {
        override val id = 0L; override val amountMinor = rupees * 100; override val lkrMinor = amountMinor; override val category = Category.TRANSFERS
        override val account: String? = null; override val merchantKey = Merchant.keyOf(merchant); override val occurredAt = day * 86_400_000L
    }
    private val out = TxnType.TRANSFER_OUT
    private fun find(vararg t: R, answered: Set<String> = emptySet()) = CardBills.find(t.toList(), answered)

    @Test fun findsBillsByName() {
        for (n in listOf("Sampath Credit Card", "HNB CREDITCARD", "Amex payment", "NTB card bill", "Visa Card", "CC Settlement", "Card Payment 1234"))
            assertEquals(n, 1, find(R(out, n, 5000, 1)).size)
        for (n in listOf("Keells", "Cardiff Cafe", "Card purchase", "Dialog", "Visa Travel Agency", "Greeting Cards", "Gift Card Shop", "Nimal"))
            assertEquals(n, 0, find(R(out, n, 5000, 1)).size)
    }
    @Test fun findsATransferThatACardReceived() {
        val sent = R(out, Merchants.ONLINE_TRANSFER, 25000, 10)
        val got = R(TxnType.CREDIT, Merchants.CARD_PAYMENT, 25000, 12, excluded = true, bank = "B")
        assertEquals(listOf(sent), find(sent, got, R(out, Merchants.ONLINE_TRANSFER, 7000, 10)).single().payments)
        assertEquals(0, find(sent, got.copy(day = 20)).size); assertEquals(0, find(sent, got.copy(merchant = "Money in")).size)
    }
    @Test fun asksOncePerPayee() {
        val jan = R(out, "Sampath Credit Card", 5000, 1); val feb = R(out, "Sampath Credit Card", 6000, 31)
        val bill = find(jan, feb).single()
        assertEquals(1100000L, bill.totalMinor); assertEquals(listOf("sampathcreditcard"), bill.answerKeys)
        assertEquals(0, find(jan, feb, answered = bill.answerKeys.toSet()).size)
    }
    @Test fun aNamelessTransferIsAskedAboutByItself() {
        val got = R(TxnType.CREDIT, Merchants.CARD_PAYMENT, 25000, 12, bank = "B")
        val first = R(out, Merchants.ONLINE_TRANSFER, 25000, 11); val answered = find(first, got).single().answerKeys.toSet()
        assertEquals(1, find(first, got, R(out, Merchants.ONLINE_TRANSFER, 25000, 13), answered = answered).single().payments.size)
    }
    @Test fun whatIsLeftOutOrAddedByHandNeedsNoQuestion() {
        assertEquals(0, find(R(out, "Visa card", 5000, 1, excluded = true)).size); assertEquals(0, find(R(TxnType.PURCHASE, "Visa card", 5000, 1, bank = null)).size)
    }
    @Test fun aPaymentThatArrivesOnACardAtOnceIsTheUsersOwn() {
        val got = R(TxnType.CREDIT, Merchants.CARD_PAYMENT, 25000, 1, excluded = true, bank = "B")
        assertEquals(Matching.Result.OwnTransfer(got), Matching.check(R(out, Merchants.ONLINE_TRANSFER, 25000, 1), false, listOf(got)))
    }
}
