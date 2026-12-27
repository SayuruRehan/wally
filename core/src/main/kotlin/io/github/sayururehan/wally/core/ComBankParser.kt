package io.github.sayururehan.wally.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Commercial Bank of Ceylon.
 *
 * Every format is anchored to the start of the message, so a one-time code that merely
 * mentions a purchase can't be mistaken for one. Online transfers are the exception: the only
 * message for them seen so far is the approval code, so [digitalTransfer] reads that on purpose.
 */
object ComBankParser : BankParser {
    override val bankName = "Commercial Bank"
    override val senderLike = "COMB%"

    override fun handles(sender: String): Boolean {
        val s = sender.uppercase().filter { it.isLetterOrDigit() }
        return s == "COMB" || s.startsWith("COMBANK")
    }

    private const val GREETING = """^(?:Dear [A-Za-z/ ]{2,30}[,.]?\s*)?"""
    private const val AMOUNT = """(?<cur>[A-Z]{3}|Rs\.?)\s*(?<amt>\d[\d,]*(?:\.\d{1,2})?)"""
    private const val WHEN =
        """(?:\s+(?:on|at)\s+(?<date>\d{1,2}/\d{1,2}/\d{2,4})(?:,?\s+(?:at\s+)?(?<time>\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AP]M)?))?)?"""
    private const val ACCOUNT = """[*#xX\d-]*?(?<acc>\d{3,4})"""

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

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

    private val anyAmount = rx("""\b(?:LKR|USD|EUR|GBP|AUD|SGD|INR|AED|Rs\.?)\s*\d[\d,]*""")
    private val notTransaction = rx("""\bOTP\b|one[- ]time (?:pass|pin|code)|verification code|\d+\s?% (?:off|discount|savings)|\bT&C|\bterms apply|\bpromo""")
    private val failed = rx("""\b(?:declined|unsuccessful|insufficient|rejected|exceeded)\b""")

    override fun parse(body: String): ParseResult {
        val text = body.replace(Regex("""\s+"""), " ").trim()
        read(text)?.let { return ParseResult.Transaction(it) }
        return when {
            !anyAmount.containsMatchIn(text) || notTransaction.containsMatchIn(text) || failed.containsMatchIn(text) ->
                ParseResult.Ignored
            else -> ParseResult.Unrecognised
        }
    }

    private fun read(text: String): ParsedTxn? {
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
        purchaseOf.find(text)?.let { m ->
            val bad = failed.containsMatchIn(m.opt("rest").orEmpty())
            return m.txn(if (bad) TxnType.DECLINED else TxnType.PURCHASE, m.opt("who")!!, m.opt("lkr"))
        }
        accountMoved.find(text)?.let { m ->
            val who = m.opt("who").orEmpty()
            return if (m.opt("dir").equals("credited", true)) m.txn(TxnType.CREDIT, who.ifBlank { "Money in" })
            else m.debit(who)
        }
        movedFor.find(text)?.let { m ->
            val who = m.opt("who").orEmpty()
            return if (m.opt("dir").equals("credit", true)) m.txn(TxnType.CREDIT, who.ifBlank { "Money in" })
            else m.debit(who)
        }
        reversalOf.find(text)?.let { return it.txn(TxnType.REFUND, it.opt("who") ?: "Refund") }
        cancelled.find(text)?.let { return it.txn(TxnType.REFUND, it.opt("who")!!) }
        cardPaid.find(text)?.let { return it.txn(TxnType.CREDIT, "Card payment") }
        crmDeposit.find(text)?.let { return it.txn(TxnType.CREDIT, "Cash deposit") }
        return null
    }

    private val posPrefix = rx("""^(?:POS|ONLINE|CARD)?\s*PURCHASE\s*(?:AT\s+)?""")
    private val transferPrefix = rx("""^(?:CEFTS?|SLIPS?|FUND|ONLINE|OWN)?\s*TRANSFER\s*(?:TO\s+)?""")
    private val withdrawalText = rx("""\bWITHDRAWAL\b""")

    private fun MatchResult.debit(who: String): ParsedTxn? = when {
        withdrawalText.containsMatchIn(who) -> txn(TxnType.WITHDRAWAL, "ATM")
        transferPrefix.containsMatchIn(who) -> txn(TxnType.TRANSFER_OUT, who.replace(transferPrefix, "").ifBlank { "Transfer" })
        posPrefix.containsMatchIn(who) -> txn(TxnType.PURCHASE, who.replace(posPrefix, "").ifBlank { "Card purchase" })
        who.isBlank() -> txn(TxnType.TRANSFER_OUT, "Account debit")
        else -> txn(TxnType.PURCHASE, who.replace(Regex("""^STANDING ORDER\s+""", RegexOption.IGNORE_CASE), ""))
    }

    private fun MatchResult.opt(name: String): String? =
        try { groups[name]?.value?.trim()?.ifEmpty { null } } catch (_: IllegalArgumentException) { null }

    private fun MatchResult.txn(type: TxnType, who: String, lkrText: String? = null): ParsedTxn? {
        val amount = Money.parse(opt("amt") ?: return null)?.takeIf { it > 0 } ?: return null
        val currency = opt("cur")!!.uppercase().let { if (it.startsWith("RS")) "LKR" else it }
        val lkr = if (currency == "LKR") amount else lkrText?.let(Money::parse)
        return ParsedTxn(type, amount, currency, lkr, who.trim(' ', '.', ','), opt("acc"), time(opt("date"), opt("time")))
    }

    private val zone = ZoneId.of("Asia/Colombo")

    /** Needs both date and time. With only a date, the SMS time is more precise. */
    private fun time(date: String?, time: String?): Long? {
        if (date == null || time == null) return null
        return try {
            val (d, m, y) = date.split("/").map(String::toInt)
            val clock = time.uppercase().removeSuffix("AM").removeSuffix("PM").trim().split(":").map(String::toInt)
            val hour = when {
                time.endsWith("PM", true) && clock[0] < 12 -> clock[0] + 12
                time.endsWith("AM", true) && clock[0] == 12 -> 0
                else -> clock[0]
            }
            LocalDate.of(if (y < 100) 2000 + y else y, m, d)
                .atTime(LocalTime.of(hour, clock[1], clock.getOrElse(2) { 0 }))
                .atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }
}
