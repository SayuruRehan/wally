package io.github.sayururehan.wally.core

/**
 * Commercial Bank of Ceylon.
 *
 * Every format is anchored to the start of the message, so a one-time code that merely
 * mentions a purchase can't be mistaken for one. Online transfers are the exception: not every
 * transfer brings a later message, so [digitalTransfer] reads the approval code on purpose, and
 * [Matching] joins it with the confirmation if one arrives.
 */
object ComBankParser : TextBank("Commercial Bank", "ComBank", Support.TESTED, listOf("COMB%"), emptySet()) {
    override fun handles(sender: String): Boolean = plain(sender).let { it == "COMB" || it.startsWith("COMBANK") }

    private const val GREETING = """^(?:Dear [A-Za-z/ ]{2,30}[,.]?\s*)?"""
    private const val WHEN =
        """(?:\s+(?:on|at)\s+(?<date>\d{1,2}/\d{1,2}/\d{2,4})(?:,?\s+(?:at\s+)?(?<time>\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AP]M)?))?)?"""
    private const val ACCOUNT = """[*#xX\d-]*?(?<acc>\d{3,4})"""

    // Purchase at KEELLS COLOMBO LK for LKR 672.00 on 27/09/26 09:32 PM has been authorised on your debit card ending #1234
    private val cardAtPlace = rx(
        """$GREETING(?<kind>Purchase|(?:ATM |Cash )?Withdrawal) at (?<who>.+?) for $AMOUNT$WHEN\s+(?:has been|was|is)\s+(?<outcome>authori[sz]ed|approved|declined|rejected|cancelled|reversed)(?:.*?card ending\s*$ACCOUNT\b)?""",
    )

    // Withdrawal at Moratuwa------ Moratuwa--- LK for LKR 1,800.00 on 26/12/26 12:02 PM from card ending #1234.
    private val fromCard = rx(
        """$GREETING(?<kind>Purchase|(?:ATM |Cash )?Withdrawal) at (?<who>.+?) for $AMOUNT$WHEN\s+from (?:your )?(?:debit |credit )?card ending\s*$ACCOUNT\b""",
    )

    // ComBank Digital-Transfer to Other Banks LKR 10,100.00 attempted. Please use code 000000 to approve.
    private val digitalTransfer = rx("""^ComBank Digital\s*-\s*(?<what>(?:Fund )?Transfer\b.*?)\s+$AMOUNT attempted\b""")

    // Fund transfer request WT30197520 P 2026-04-16 at 11:47:41 via Combank Online to SOMEONE for LKR 15000.00 Inquiries...
    private val transferDone = rx(
        """^Fund transfer request \S+(?: P)? (?<date>\d{4}-\d{1,2}-\d{1,2}) at (?<time>\d{1,2}:\d{2}(?::\d{2})?) via .+? to (?<who>.+?) for $AMOUNT""",
    )

    // Dear Customer,Your Fund Transfer of Rs. 1,900.00 to Account Number XXXXXXXXXXX8871 is successful.
    private val transferToAccount = rx("""${GREETING}Your Fund Transfer of $AMOUNT to Account Number [X*]*\d*?(?<to>\d{4}) is successful""")

    // Your Q+ transaction at SOME SHOP for LKR 80.00 has been successful.
    private val qPlus = rx("""${GREETING}Your Q\+ transaction at (?<who>.+?) for $AMOUNT has been successful""")

    // Dear Customer, your transaction made via "Justpay" for Rs.1250.00 has been approved sucessfully.
    private val justPay = rx("""${GREETING}Your transaction made via "?(?:Just ?pay|JP/QR)"? for $AMOUNT has been approved""")

    // Bill Payment in the amount of LKR 547.00 was received on 31/03/2026 from the ComBank Digital.
    private val billPaid = rx("""^Bill Payment in the amount of $AMOUNT was received on""")

    // Dear Cardholder, your card was declined due to insufficient funds. The attempted transaction amount was USD 15.99 at SOME SHOP on 08/03/26 04:43 PM.
    private val declined = rx("""${GREETING}Your card was declined\b.*?transaction amount was $AMOUNT at (?<who>.+?) on (?<date>\d{1,2}/\d{1,2}/\d{2,4}) (?<time>\d{1,2}:\d{2} ?(?:[AP]M)?)""")

    // Purchase of USD 14.99 (LKR 4,497.00) at CURSOR AI on Card **8812
    private val purchaseOf = rx(
        """${GREETING}Purchase of $AMOUNT(?:\s*\((?:LKR|Rs\.?)\s*(?<lkr>\d[\d,]*(?:\.\d{1,2})?)\))? at (?<who>.+?) on (?:your )?(?:debit |credit )?card(?: ending)?\s*$ACCOUNT\b(?<rest>.*)""",
    )

    // Your A/C **4521 has been debited by LKR 3,450.00 on 12/12/2026 for POS PURCHASE KEELLS SUPER. Avl Bal ...
    private val accountMoved = rx(
        """${GREETING}Your (?:A/C|account|card)(?: no\.?| ending)?\s*$ACCOUNT (?:has been|was) (?<dir>debited|credited) (?:by|with|for) $AMOUNT$WHEN(?:\s+(?:for|from|at|to|by)\s+(?<who>.+?))?(?:\.(?:\s|$)|\s+Av(?:ai)?l|$)""",
    )

    // Credit for Rs. 25,000.00 to 1234 at 10:05 at DIGITAL BANKING DIVISION
    private val movedFor = rx(
        """$GREETING(?<dir>Credit|Debit) for $AMOUNT (?:to|from) (?:your )?(?:A/C|account)?(?: no\.?)?\s*$ACCOUNT\b$WHEN(?:\s+at\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AP]M)?)?(?:\s+(?:at|by|to)\s+(?<who>[^.]+))?""",
    )

    // Reversal of LKR 2,450.00 credited to Card **8812
    private val reversalOf = rx(
        """$GREETING(?:Reversal|Refund) of $AMOUNT(?:\s+(?:from|at|by) (?<who>.+?))?\s+(?:has been |was )?(?:credited|made)(?:.*?(?:card|A/C|account)(?: ending)?\s*$ACCOUNT\b)?""",
    )

    // YOUR TRANSACTION AT DARAZ for LKR 500.00 ... has been cancelled
    private val cancelled = rx(
        """${GREETING}Your transaction at (?<who>.+?) for $AMOUNT.*?\b(?:cancelled|reversed|refunded)\b(?:.*?card ending\s*$ACCOUNT\b)?""",
    )

    // Card **8812 credited with LKR 45,000.00
    private val cardPaid = rx("""${GREETING}(?:Your )?(?:credit )?card(?: ending)?\s*$ACCOUNT (?:has been |was )?credited with $AMOUNT""")

    // We wish to confirm a CRM Deposit at 08:37 for Rs. 6,000.00 through ...
    private val crmDeposit = rx("""${GREETING}We wish to confirm a (?:CRM|cash|cheque) deposit\b.{0,60}?\b(?:of|for) $AMOUNT""")

    override fun read(text: String): ParsedTxn? {
        cardAtPlace.find(text)?.let { m ->
            val type = when (m.opt("outcome")!!.lowercase()) {
                "declined", "rejected" -> TxnType.DECLINED
                "cancelled", "reversed" -> TxnType.REFUND
                else -> if (m.opt("kind")!!.endsWith("withdrawal", true)) TxnType.WITHDRAWAL else TxnType.PURCHASE
            }
            return m.txn(type, m.opt("who")!!)
        }
        fromCard.find(text)?.let { m ->
            return m.txn(if (m.opt("kind")!!.endsWith("withdrawal", true)) TxnType.WITHDRAWAL else TxnType.PURCHASE, m.opt("who")!!)
        }
        digitalTransfer.find(text)?.let { m ->
            return m.txn(TxnType.TRANSFER_OUT, Merchants.ONLINE_TRANSFER)
                ?.copy(beforeApproval = true, ownTransfer = Regex("""\bown\b""", RegexOption.IGNORE_CASE).containsMatchIn(m.opt("what")!!))
        }
        transferDone.find(text)?.let { return it.txn(TxnType.TRANSFER_OUT, it.opt("who")!!) }
        transferToAccount.find(text)?.let { return it.txn(TxnType.TRANSFER_OUT, "Account ending ${it.opt("to")}") }
        qPlus.find(text)?.let { return it.txn(TxnType.PURCHASE, it.opt("who")!!) }
        justPay.find(text)?.let { return it.txn(TxnType.PURCHASE, "JustPay") }
        billPaid.find(text)?.let { return it.txn(TxnType.PURCHASE, Merchants.BILL_PAYMENT) }
        declined.find(text)?.let { return it.txn(TxnType.DECLINED, it.opt("who")!!) }
        purchaseOf.find(text)?.let { m ->
            val bad = m.opt("rest").orEmpty().contains("declined", true)
            return m.txn(if (bad) TxnType.DECLINED else TxnType.PURCHASE, m.opt("who")!!, m.opt("lkr"))
        }
        accountMoved.find(text)?.let { m ->
            val who = m.opt("who").orEmpty()
            return if (m.opt("dir").equals("credited", true)) m.txn(TxnType.CREDIT, who.ifBlank { "Money in" })
            else m.debit(who)
        }
        movedFor.find(text)?.let { m ->
            // "DIGITAL BANKING DIVISION" is the channel, not a payee.
            val who = m.opt("who").orEmpty().let { if (it.contains("BANKING DIVISION", true)) "" else it }
            return if (m.opt("dir").equals("credit", true)) m.txn(TxnType.CREDIT, who.ifBlank { "Money in" })
            else m.debit(who)
        }
        reversalOf.find(text)?.let { return it.txn(TxnType.REFUND, it.opt("who") ?: "Refund") }
        cancelled.find(text)?.let { return it.txn(TxnType.REFUND, it.opt("who")!!) }
        cardPaid.find(text)?.let { return it.txn(TxnType.CREDIT, Merchants.CARD_PAYMENT) }
        crmDeposit.find(text)?.let { return it.txn(TxnType.CREDIT, "Cash deposit") }
        return null
    }

    private val posPrefix = rx("""^(?:POS|ONLINE|CARD)?\s*PURCHASE\s*(?:AT\s+)?""")
    private val transferPrefix = rx("""^(?:CEFTS?|SLIPS?|FUND|ONLINE|OWN)?\s*TRANSFER\s*(?:TO\s+)?""")
    private val withdrawalText = rx("""\bWITHDRAWAL\b""")

    private fun MatchResult.debit(who: String): ParsedTxn? = when {
        withdrawalText.containsMatchIn(who) -> txn(TxnType.WITHDRAWAL, "ATM")
        transferPrefix.containsMatchIn(who) -> txn(TxnType.TRANSFER_OUT, who.replace(transferPrefix, "").ifBlank { Merchants.ONLINE_TRANSFER })
        posPrefix.containsMatchIn(who) -> txn(TxnType.PURCHASE, who.replace(posPrefix, "").ifBlank { Merchants.CARD_PURCHASE })
        who.isBlank() -> txn(TxnType.TRANSFER_OUT, Merchants.ONLINE_TRANSFER)
        else -> txn(TxnType.PURCHASE, who.replace(Regex("""^STANDING ORDER\s+""", RegexOption.IGNORE_CASE), ""))
    }
}
