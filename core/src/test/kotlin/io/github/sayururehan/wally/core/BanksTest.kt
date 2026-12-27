package io.github.sayururehan.wally.core

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented vendors, amounts and account numbers. Never commit a real message. */
class BanksTest {
    private fun result(sender: String, body: String) = Banks.forSender(sender)!!.parse(body)

    /** "TYPE cents currency vendor account" */
    private fun read(sender: String, body: String): String {
        val r = result(sender, body)
        assertTrue("expected a transaction, got $r for: $body", r is ParseResult.Transaction)
        val t = (r as ParseResult.Transaction).txn
        return "${t.type} ${t.amountMinor} ${t.currency} ${Merchants.identify(t.rawMerchant, t.type).name} ${t.account}"
    }
    private fun time(sender: String, body: String) = (result(sender, body) as ParseResult.Transaction).txn.occurredAt
    private fun colombo(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(ZoneId.of("Asia/Colombo")).toInstant().toEpochMilli()

    @Test fun boc() {
        fun m(what: String, dir: String) = read("BOC", "$what Rs 1,250.50 $dir A/C No XXXXXXXXXX321. Balance available Rs .00 - Thank you for banking with BOC")
        assertEquals("WITHDRAWAL 125050 LKR ATM 321", m("ATM Withdrawal", "From"))
        assertEquals("PURCHASE 125050 LKR Card purchase 321", m("POS/ATM Transaction", "From"))
        assertEquals("TRANSFER_OUT 125050 LKR Online bank transfer 321", m("CEFT Transfer Debit", "From"))
        assertEquals("TRANSFER_OUT 125050 LKR Cheque 321", m("Cash Cheque Debit  CHQ/NO 100200", "From"))
        assertEquals("CREDIT 125050 LKR Money in 321", m("Online Transfer Credit", "To"))
        assertEquals("CREDIT 125050 LKR Cash deposit 321", m("ATM Cash Deposit", "To"))
        assertEquals(ParseResult.Unrecognised, result("BOC", "Transfer Credit Rs 5.00 From A/C No XXXXXXXXXX321. Balance available Rs 1.00 - Thank you for banking with BOC"))
    }
    @Test fun bocCodesComeFromAnotherSender() = assertNull(Banks.forSender("BOCONLINE"))

    @Test fun peoplesBank() {
        fun m(rest: String) = read("PeoplesBank", "Dear Sir/Madam, Your A/C 111-2222****33 has been $rest.[Av_Bal: Rs. 5,852.68 as of SMS]")
        assertEquals("PURCHASE 19000 LKR Lakmal Stores 33", m("debited by Rs. 190.00 (POS @20:30 13/04/2026 at Lakmal Stores)"))
        assertEquals("WITHDRAWAL 600500 LKR ATM Kandana 33", m("debited by Rs. 6,005.00 (ATM @13:34 07/04/2026 at Kandana)"))
        assertEquals("TRANSFER_OUT 50025 LKR Online bank transfer 33", m("debited by Rs. 500.25 (LPAY Tfr @08:58 22/04/2026)"))
        assertEquals("CREDIT 1208703 LKR Cash deposit 33", m("Credited by Rs. 12,087.03(Cash payment @21:23 05/04/2026)"))
        assertEquals("CREDIT 70050 LKR Money in 33", m("credited by Rs. 700.50 (LPAY Tfr @13:18 05/04/2026)"))
        assertEquals("REFUND 99 LKR Refund 33", m("Credited (Reversal) by Rs. 0.99 (Just Pay Transaction @23:00 11/08/2026)"))
        assertEquals("PURCHASE 38500 LKR Dialog null", read("PeoplesBank", "Mobile Payment Successful, LKR 385.00 to Dialog  Ref No 9912 on 2026-04-06 20:47:21. Call 1961"))
        assertEquals("TRANSFER_OUT 500000 LKR Nimal Perera null", read("PeoplesBank", "Fund transfer  Successful. LKR 5,000.00 to Nimal Perera Account ****7870 on 2026-03-30 18:12:09. Call 1961"))
        assertEquals("PURCHASE 345000 LKR Keells 1234", read("PeoplesCard", "Peoples Card X-X-X-1234 trxn LKR 3,450.00 @ KEELLS SUPER. [Av.Bal: LKR 120,550.00]"))
        assertEquals(colombo(2026, 4, 6, 20, 47, 21), time("PeoplesBank", "Mobile Payment Successful, LKR 385.00 to Dialog  Ref No 9912 on 2026-04-06 20:47:21. Call 1961"))
    }
    @Test fun hnb() {
        assertEquals("TRANSFER_OUT 1002500 LKR Nimal 33", read("HNB", "LKR 10,025.00 debited to Ac No:01111XXXXX33 on 04/09/25 17:20:15 Reason:MB:Nimal Bal:LKR 6,597.54 Protect from scams *DO NOT SHARE ACCOUNT DETAILS /OTP* Hotline 0110000000"))
        assertEquals("CREDIT 41 LKR Interest 33", read("HNB", "LKR .41 credited to Ac No:01111XXXXX33 on 29/07/26 22:20:19 Reason:01111XXXXX33:Int.Pd:01-06 to 01-07 Bal:LKR 276.43 Protect"))
        assertEquals("PURCHASE 2500 LKR Bank charges 33", read("HNB", "A Transaction for LKR 25.00 has been debit ed to Ac No:01111XXXXX33 on 05/09/25 05:31:18 .\nRemarks :HNB Alert Charges.Bal: LKR 6,572.54"))
        assertEquals("PURCHASE 5342 USD Some App 4833", read("HNB", "HNB SMS ALERT:INTERNET, Account:0111***4833,Location:Some App, US,Amount(Approx.):53.42 USD,Av.Bal:1791.36 LKR,Date:05.09.25,Time:11:51, Hot Line:0110000000"))
        assertEquals("PURCHASE 52000 LKR Lanka Filling Station 4833", read("HNB", "HNB SMS ALERT: PURCHASE, Debit account:0111***4833,Location:LANKA FILLING STATION, LK,Amount(Approx.):520.00 LKR,Av.Bal:945.00 LKR,Date:28.04.26,Time:00:37, Hot Line:1"))
        assertEquals("DECLINED 56000 LKR PickMe 4833", read("HNB", "HNB SMS ALERT:Transaction for Amt(Approx.):  560.00 LKR declined due to insufficient funds.Please attempt when sufficient funds are available. Account: 0111***4833,Location: PickMe Ride, LK,Avl Bal: 276.02 LKR,Date: 24.07.26, Time:06:54,Hotline:1"))
        assertEquals("REFUND 11000 LKR PickMe 4833", read("HNB", "TRANSACTION REVERSAL, Credit account:0111***4833,Location:PickMe Ride, LK,Amount:110.00 LKR,Av.Bal:276.02 LKR,Date:09.07.26,Time:14:31, Hot Line:1"))
        val atm = "HNB ATM Withdrawal e-Receipt\nAmt(Approx.):  15000.00 LKR\nA/C: 0111***4833\nTxn Fee: 30.00LKR\nLocation: SOME BANK         , LKA\nTerm ID: 1\nDate: 02.06.25 Time:17:05\nTxn No: 2\nAvl Bal: 4592.86 LKR"
        assertEquals("WITHDRAWAL 1503000 LKR ATM Some Bank 4833", read("HNB", atm)); assertEquals(colombo(2025, 6, 2, 17, 5), time("HNB", atm))
        assertEquals("PURCHASE 345000 LKR Keells 1234", read("HNB", "HNB Credit Card **1234 :KEELLS SUPER (Apprx) LKR 3,450.00 (14-Sep-2026 06:42:10 PM) Av.Bal : LKR 120,550.00"))
        assertEquals(colombo(2026, 9, 14, 18, 42, 10), time("HNB", "HNB Credit Card **1234 :KEELLS SUPER (Apprx) LKR 3,450.00 (14-Sep-2026 06:42:10 PM) Av.Bal : LKR 1.00"))
    }
    @Test fun hnbNoticeToThePayeeIsNotCounted() =
        assertEquals(ParseResult.Ignored, result("HNB", "You received LKR 10,000 from NIMAL\nDo not share OTP & sensitive information with anyone."))
    @Test fun seylan() {
        fun m(who: String) = read("SEYLAN", "Seylan Card ...3687 debit Txn 9566324039 of LKR 5,000.00 done on 19/12/2025 04:18:36 PM at $who. Avl bal 2,505.03")
        assertEquals("PURCHASE 500000 LKR Cargills 3687", m("CARGILLS EXPRESS KURUNEGALA   LK"))
        assertEquals("WITHDRAWAL 500000 LKR ATM Peoples Bank Galle Road 3687", m("Peoples Bank           Galle Road  LK"))
        assertEquals("PURCHASE 500000 LKR Bank charges 3687", m("DEBIT CARD ANNUAL FEES"))
    }
    @Test fun amana() {
        assertEquals("PURCHASE 242800 LKR Daraz 0001", read("AMANABANK", "POS trx of LKR 2,428.00 at DARAZ.LK COLOMBO 03 LK authorised from your A/C ***0001. Avail. Bal. LKR 9,079.35. Enq 1"))
        assertEquals("TRANSFER_OUT 482500 LKR Nimal 0001", read("AMANABANK", "IB CEFTS trf of LKR 4,800.00 & charge of LKR 25.00 (RENT) to: NIMAL debited from your A/C ***0001. Avail. Bal. LKR  4,254.35. Enq 1"))
        assertEquals("CREDIT 200000 LKR Money in 0001", read("AMANABANK", "Inward CEFTS trf of LKR 2,000.00 (GIFT)  from: IBFT 1155 credited to your A/C ***0001. Avail Bal LKR 4,597.60. Enq 1"))
    }
    @Test fun banksKnownFromDescriptions() {
        assertEquals("PURCHASE 1299 USD Apple 4821", read("SAMPCCTXN", "Cr Crd no..**4821 Auth Pmt USD 12.99 at APPLE.COM/BILL Avl Bal LKR 91,779.00"))
        assertEquals("PURCHASE 250000 LKR Keells 1234", read("SAMPATHTXN", "LKR 2,500.00 debited from AC **1234 at KEELLS SUPER 123456 on 14/09/2026 18:42:10 Avl Bal LKR 45,300.00"))
        assertEquals("TRANSFER_OUT 500000 LKR Nimal 1234", read("SAMPATHTXN", "LKR 5,000.00 debited from AC **1234 for NIMAL -123456 on 14/09/2026 10:15:00"))
        assertEquals("CREDIT 2500000 LKR Treatment Refund 1234", read("SAMPATHTXN", "LKR 25,000.00 credited to AC **1234 for TREATMENT REFUND -778899 on 25/08/2026 09:00:00"))
        assertEquals("PURCHASE 345000 LKR Keells 4521", read("PanAsiaBank", "Cr Crd no..**4521 Auth Pmt LKR 3,450.00 at KEELLS SUPER on SEP-14 Avl Bal LKR 120,550.00"))
        assertEquals("PURCHASE 345000 LKR Keells 4521", read("DFCC Info", "DEBITED LKR 3,450.00 ON (14/Sep/2026 18:42) CARD: KEELLS SUPER CARD**4521 AVBAL LKR 120,550.00"))
        assertEquals("PURCHASE 120000 LKR Greatmart 1234", read("DFCC Alerts", "Your A/C No: ****1234 has been debited with LKR1,200.00 on 15 Sep 2026 ref: POS GREATMART. Available bal is LKR11,145.00"))
        assertEquals("PURCHASE 345000 LKR Keells 7788", read("NDB CARD", "Card 4512****7788 Debited LKR 3,450.00 KEELLS SUPER  123456 2026-09-14 18:42:10 Avl Bal 120,550.00"))
        assertEquals("PURCHASE 345000 LKR Keells 7788", read("NationsSMS", "Transaction approved on your Card 4512****7788 for LKR 3,450.00 at KEELLS SUPER Available Bal: LKR 120,550.00"))
        assertEquals("DECLINED 345000 LKR Keells 7788", read("NationsSMS", "Transaction on your Card 4512****7788 for LKR 3,450.00 at KEELLS SUPER was declined. Please contact us."))
    }
    @Test fun comBankConfirmations() {
        assertEquals("TRANSFER_OUT 1500000 LKR Nimal Perera null", read("COMBANK", "Fund transfer request WT1 P 2026-04-16 at 11:47:41 via Combank Online to NIMAL PERERA for LKR 15000.00 Inquiries+94110000000."))
        assertEquals("TRANSFER_OUT 190000 LKR Account ending 8871 null", read("ComBank_Q+", "Dear Customer,Your Fund Transfer of Rs. 1,900.00 to Account Number XXXXXXXXXXX8871 is successful. Reference Number is 1."))
        assertEquals("PURCHASE 8000 LKR SLT-Mobitel null", read("ComBank_Q+", "Your Q+ transaction at MOBITEL DATA PLANS for LKR 80.00 has been successful. Reference Number 1"))
        assertEquals("PURCHASE 125000 LKR JustPay null", read("COMBANK", "Dear Customer, your transaction made via \"JP/QR\" for Rs.1250.00 has been approved sucessfully. Thank you"))
        assertEquals("PURCHASE 54700 LKR Bill payment null", read("COMBANK", "Bill Payment in the amount of LKR 547.00 was received on 31/03/2026 from the ComBank Digital."))
        assertEquals("DECLINED 1599 USD Apple null", read("COMBANK", "Dear Cardholder, your card was declined due to insufficient funds. The attempted transaction amount was USD 15.99 at APPLE.COM/BILL on 08/03/26 04:43 PM. Please check your balance and try again."))
        assertEquals("TRANSFER_OUT 470000 LKR Online bank transfer 5326", read("ComBank_Q+", "Debit for Rs. 4,700.00 from 8025675326 at 13:52 at DIGITAL BANKING DIVISION"))
    }
    @Test fun sendersWithHiddenCharacters() {
        assertEquals("Commercial Bank", Banks.forSender("COMBANK\n")?.bankName); assertEquals("NDB Bank", Banks.forSender(" NDB\u00A0CARD\u200B")?.bankName)
        listOf("Dialog", "HNBASSURANCE", "Cargills", "SAMPLE", "+94771234567").forEach { assertNull(it, Banks.forSender(it)) }
    }
    @Test fun noTwoBanksShareASender() {
        listOf("COMBANK", "BOC", "PeoplesBank", "PeoplesCard", "HNB", "SEYLAN", "AMANABANK", "SAMPATH", "DFCC", "NDB", "NTB", "PANASIA", "NSB", "HSBC", "SCB", "CDB", "UBSMS")
            .forEach { s -> assertEquals(s, 1, Banks.all.count { it.handles(s) }) }
    }
    @Test fun advertsAndStatementsDontFillReview() {
        listOf(
            "Enjoy up to 25% off with purchases over Rs. 5,000 on your card", "Your card statement: outstanding Rs. 45,000.00, minimum payment Rs. 2,250.00 is due by 25-Sep-26",
            "Win Rs 1,000,000 with every transaction", "482913 is your OTP for payment of LKR 5,000.00",
        ).forEach { assertEquals(it, ParseResult.Ignored, result("HSBC", it)) }
        assertEquals(ParseResult.Unrecognised, result("HSBC", "Card 1234 was used for a payment of LKR 5,000.00 at SOME SHOP"))
    }
}
