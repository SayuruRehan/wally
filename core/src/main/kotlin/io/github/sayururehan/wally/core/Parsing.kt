package io.github.sayururehan.wally.core

enum class TxnType(val label: String) {
    PURCHASE("Purchase"),
    WITHDRAWAL("Cash withdrawal"),
    TRANSFER_OUT("Transfer out"),
    REFUND("Refund"),
    CREDIT("Money in"),
    DECLINED("Declined"),
}

data class ParsedTxn(
    val type: TxnType,
    val amountMinor: Long,
    val currency: String,
    /** The value in rupees, when the message gives it or the currency is LKR. */
    val lkrMinor: Long?,
    val rawMerchant: String,
    val account: String?,
    /** Time stated in the message, in epoch milliseconds. Null means use the SMS time. */
    val occurredAt: Long?,
    /** Read from an approval-code message, which the bank sends before the transfer goes through. */
    val beforeApproval: Boolean = false,
    /** Moved between the user's own accounts, so not spending. */
    val ownTransfer: Boolean = false,
)

sealed interface ParseResult {
    data class Transaction(val txn: ParsedTxn) : ParseResult
    /** Not a transaction: a one-time code, an advert, a notice. */
    data object Ignored : ParseResult
    /** Mentions an amount but no known format matched. The user should look at it. */
    data object Unrecognised : ParseResult
}

interface BankParser {
    val bankName: String
    /** SQL LIKE pattern that narrows the inbox query. [handles] has the final say. */
    val senderLike: String
    fun handles(sender: String): Boolean
    fun parse(body: String): ParseResult
}

/** To support another bank, implement [BankParser] and add it here. */
object Banks {
    val all: List<BankParser> = listOf(ComBankParser)
    fun forSender(sender: String): BankParser? = all.firstOrNull { it.handles(sender) }
}
