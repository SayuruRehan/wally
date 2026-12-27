package io.github.sayururehan.wally.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingTest {
    private data class R(
        override val type: TxnType, val rupees: Long, override val merchant: String, val minute: Int,
        override val bank: String? = "A", override val account: String? = null, override val excluded: Boolean = false, override val currency: String = "LKR",
    ) : Recorded {
        override val id = 0L; override val amountMinor = rupees * 100; override val lkrMinor = amountMinor; override val category = Category.TRANSFERS
        override val merchantKey = Merchant.keyOf(merchant); override val occurredAt = minute * 60_000L
    }
    private val out = TxnType.TRANSFER_OUT
    private val name = Merchants.ONLINE_TRANSFER
    private fun check(new: R, vararg near: R, code: Boolean = false) = Matching.check(new, code, near.toList())

    @Test fun aCodeSentTwiceIsOneTransfer() {
        assertEquals(Matching.Result.Known, check(R(out, 500, name, 5), R(out, 500, name, 0), code = true))
        assertEquals(Matching.Result.New, check(R(out, 500, name, 20), R(out, 500, name, 0), code = true))
        assertEquals(Matching.Result.New, check(R(out, 700, name, 5), R(out, 500, name, 0), code = true))
    }
    @Test fun aConfirmationNamesTheTransfer() {
        val code = R(out, 500, name, 0)
        assertEquals(Matching.Result.Same(code), check(R(out, 500, "Nimal", 2), code))
        val debit = R(out, 5025, name, 0, account = "33")
        assertEquals(Matching.Result.Same(debit), check(R(out, 5000, "Nimal", 1), debit))
        assertEquals(Matching.Result.Same(debit), check(R(TxnType.PURCHASE, 5000, "Dialog", 1), debit))
        val named = R(out, 5000, "Nimal", 0)
        assertEquals(Matching.Result.Same(named), check(R(out, 5025, name, 1, account = "33"), named))
    }
    @Test fun separatePaymentsStaySeparate() {
        assertEquals(Matching.Result.New, check(R(out, 500, name, 2, account = "33"), R(out, 500, name, 0, account = "33")))
        assertEquals(Matching.Result.New, check(R(out, 500, "Nimal", 2), R(out, 500, "Kamal", 0)))
        assertEquals(Matching.Result.New, check(R(out, 500, "Nimal", 2), R(out, 5000, name, 0)))
        assertEquals(Matching.Result.New, check(R(out, 500, "Nimal", 2), R(out, 500, name, 0, bank = "B")))
        assertEquals(Matching.Result.New, check(R(TxnType.PURCHASE, 500, "Cafe", 2, account = "33"), R(TxnType.PURCHASE, 500, "Cafe", 0, account = "33")))
    }
    @Test fun movingMoneyBetweenOwnBanksIsNotSpending() {
        val sent = R(out, 10025, name, 0, bank = "A"); val got = R(TxnType.CREDIT, 10000, "Money in", 1, bank = "B", account = "9")
        assertEquals(Matching.Result.OwnTransfer(sent), check(got, sent)); assertEquals(Matching.Result.OwnTransfer(got), check(sent, got))
        assertTrue(check(got.copy(bank = "A", account = "2"), sent.copy(account = "1")) is Matching.Result.OwnTransfer)
    }
    @Test fun notEveryDepositIsTheUsersOwn() {
        val sent = R(out, 10000, name, 0, bank = "A", account = "1")
        assertEquals(Matching.Result.New, check(R(TxnType.CREDIT, 10000, "Money in", 25, bank = "B"), sent))
        assertEquals(Matching.Result.New, check(R(TxnType.CREDIT, 11000, "Money in", 1, bank = "B"), sent))
        assertEquals(Matching.Result.New, check(R(TxnType.CREDIT, 10000, "Money in", 1, bank = "A"), sent))
        assertEquals(Matching.Result.New, check(R(TxnType.CREDIT, 10000, "Money in", 1, bank = "B"), sent.copy(excluded = true)))
    }
}
