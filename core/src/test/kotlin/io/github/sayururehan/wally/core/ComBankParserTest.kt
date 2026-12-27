package io.github.sayururehan.wally.core

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented vendors, amounts and card numbers. Never commit a real message. */
class ComBankParserTest {
    private fun read(body: String): ParsedTxn {
        val r = ComBankParser.parse(body)
        assertTrue("expected a transaction, got $r for: $body", r is ParseResult.Transaction)
        return (r as ParseResult.Transaction).txn
    }
    private fun colombo(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.of("Asia/Colombo")).toInstant().toEpochMilli()

    @Test fun debitCardPurchase() {
        val t = read("Dear Cardholder, Purchase at UBER EATS COLOMBO LK for LKR 1,672.00 on 27/09/26 09:32 PM has been authorised on your debit card ending #1234.")
        assertEquals(TxnType.PURCHASE, t.type)
        assertEquals(167200L, t.amountMinor)
        assertEquals(167200L, t.lkrMinor)
        assertEquals("UBER EATS COLOMBO LK", t.rawMerchant)
        assertEquals("1234", t.account)
        assertEquals(colombo(2026, 9, 27, 21, 32), t.occurredAt)
    }
    @Test fun noonAndMidnight() {
        fun at(s: String) = read("Dear Cardholder, Purchase at X SHOP for LKR 5.00 on 01/02/26 $s has been authorised on your debit card ending #1234").occurredAt
        assertEquals(colombo(2026, 2, 1, 0, 5), at("12:05 AM"))
        assertEquals(colombo(2026, 2, 1, 12, 5), at("12:05 PM"))
    }
    @Test fun lineBreaksAndCreditCard() {
        val t = read("Dear Cardholder,\nPurchase at KEELLS SUPER\nfor LKR 90.5 on 01/12/26 08:00 AM has been authorised on your credit card ending #9876")
        assertEquals(9050L, t.amountMinor); assertEquals("9876", t.account)
    }
    @Test fun merchantContainingTheWordFor() {
        assertEquals("GIFTS FOR ALL", read("Dear Cardholder, Purchase at GIFTS FOR ALL for LKR 10.00 on 01/12/26 08:00 AM has been authorised on your debit card ending #1234").rawMerchant)
    }
    @Test fun foreignPurchaseHasNoRupeeValue() {
        val t = read("Dear Cardholder, Purchase at NETFLIX.COM for USD 9.99 on 01/12/26 08:00 AM has been authorised on your debit card ending #1234")
        assertEquals("USD", t.currency); assertEquals(999L, t.amountMinor); assertNull(t.lkrMinor)
    }
    @Test fun foreignPurchaseWithRupeeValue() {
        val t = read("Purchase of USD 14.99 (LKR 4,497.00) at SOME APP on Card **8812.")
        assertEquals(1499L, t.amountMinor); assertEquals(449700L, t.lkrMinor); assertEquals("SOME APP", t.rawMerchant)
    }
    @Test fun declinedIsNotSpending() {
        assertEquals(TxnType.DECLINED, read("Dear Cardholder, Purchase at DARAZ for LKR 9,000.00 on 01/12/26 08:00 AM has been declined on your debit card ending #1234. Please check your balance and try again.").type)
    }
    @Test fun atmWithdrawal() {
        val t = read("Dear Cardholder, Withdrawal at KOLLUPITIYA BRANCH for LKR 10,000.00 on 01/12/26 08:00 AM has been authorised on your debit card ending #1234")
        assertEquals(TxnType.WITHDRAWAL, t.type); assertEquals(1000000L, t.amountMinor)
    }
    @Test fun atmWithdrawalFromCard() {
        val t = read("Withdrawal at Moratuwa-------------- Moratuwa----- LK for LKR 1,500.00 on 02/12/26 12:02 PM from card ending #1234.")
        assertEquals(TxnType.WITHDRAWAL, t.type); assertEquals(150000L, t.amountMinor); assertEquals("1234", t.account)
        assertEquals(colombo(2026, 12, 2, 12, 2), t.occurredAt)
    }
    @Test fun onlineTransfer() {
        val t = read("ComBank Digital-Transfer to Other Banks LKR 7,500.00 attempted. Please use code 000000 to approve. Do NOT share this number with anyone. AbCdEfGh")
        assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals(750000L, t.amountMinor)
        assertEquals("Online bank transfer", t.rawMerchant); assertTrue(t.beforeApproval); assertFalse(t.ownTransfer)
        assertTrue(read("ComBank Digital-Transfer to Own Account LKR 7,500.00 attempted. Please use code 000000 to approve.").ownTransfer)
    }
    @Test fun otherApprovalCodesAreNotAdded() {
        assertFalse(ComBankParser.parse("ComBank Digital-Login LKR 1.00 attempted. Please use code 000000 to approve.") is ParseResult.Transaction)
    }
    @Test fun crmDepositIsMoneyIn() {
        val t = read("We wish to confirm a CRM Deposit at 08:37 for Rs. 5,000.00 through SOME BRANCH to your account")
        assertEquals(TxnType.CREDIT, t.type); assertEquals(500000L, t.amountMinor)
    }
    @Test fun accountDebits() {
        val pos = read("Your A/C **4521 has been debited by LKR 3,450.00 on 12/12/2026 for POS PURCHASE KEELLS SUPER. Avl Bal LKR 45,000.00")
        assertEquals(TxnType.PURCHASE, pos.type); assertEquals("KEELLS SUPER", pos.rawMerchant)
        assertEquals(345000L, pos.amountMinor); assertEquals("4521", pos.account); assertNull(pos.occurredAt)
        val ceft = read("Your A/C **4521 has been debited by Rs. 12,500.00 on 12/12/2026 for CEFT TRANSFER TO NIMAL. Avl Bal LKR 45,000.00")
        assertEquals(TxnType.TRANSFER_OUT, ceft.type); assertEquals("NIMAL", ceft.rawMerchant)
        assertEquals(TxnType.WITHDRAWAL, read("Your A/C **4521 has been debited by LKR 4,500.00 on 12/12/2026 for ATM WITHDRAWAL. Avl Bal LKR 1.00").type)
        assertEquals("CEB", read("Your A/C **4521 has been debited by Rs. 8,750.00 on 12/12/2026 for STANDING ORDER CEB. Avl Bal LKR 1.00").rawMerchant)
    }
    @Test fun moneyIn() {
        assertEquals(TxnType.CREDIT, read("Your A/C **4521 has been credited with LKR 185,000.00 from CEFT TRANSFER. Avl Bal LKR 190,000.00").type)
        val c = read("Credit for Rs. 25,000.00 to 8001234567 at 10:05 at DIGITAL BANKING DIVISION")
        assertEquals(TxnType.CREDIT, c.type); assertEquals(2500000L, c.amountMinor); assertEquals("4567", c.account)
        assertEquals(TxnType.CREDIT, read("Credit for Rs. 25,000.00 to A/C #1234").type)
        assertEquals(TxnType.CREDIT, read("Card **8812 credited with LKR 45,000.00. Avl Bal LKR 45,000.00").type)
        assertEquals(TxnType.CREDIT, read("Dear Customer, We wish to confirm a CRM Deposit of Rs. 5,000.00 to your account").type)
    }
    @Test fun refunds() {
        assertEquals(TxnType.REFUND, read("Reversal of LKR 2,450.00 credited to Card **8812. Avl Bal LKR 144,450.00").type)
        val t = read("Dear Cardholder, YOUR TRANSACTION AT DARAZ for LKR 500.00 on 01/12/26 has been cancelled")
        assertEquals(TxnType.REFUND, t.type); assertEquals("DARAZ", t.rawMerchant)
    }
    @Test fun neverCountsCodesAdvertsOrFailures() {
        listOf(
            "123456 is your OTP for purchase of LKR 5,000.00 at DARAZ on Card **8812. Do not share.",
            "Dear Cardholder, OTP for Purchase at DARAZ for LKR 5,000.00 is 482913",
            "Enjoy 25% off at KEELLS for bills over Rs. 5,000 with ComBank cards. T&C apply",
            "Your transfer of Rs. 500.00 was unsuccessful due to insufficient funds",
            "Your ComBank Digital password was changed",
        ).forEach { assertEquals(it, ParseResult.Ignored, ComBankParser.parse(it)) }
    }
    @Test fun unknownWordingGoesToReview() {
        assertEquals(ParseResult.Unrecognised, ComBankParser.parse("Bill settlement LKR 2,300.00 processed ref 88213"))
    }
    @Test fun senders() {
        listOf("COMBANK", "ComBank", "ComBank_Q+", "COMB").forEach { assertTrue(it, ComBankParser.handles(it)) }
        listOf("COMBO", "HNB", "+94771234567", "Dialog").forEach { assertFalse(it, ComBankParser.handles(it)) }
    }
}
