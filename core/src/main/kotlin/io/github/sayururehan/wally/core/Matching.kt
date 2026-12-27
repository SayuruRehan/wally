package io.github.sayururehan.wally.core

/** A transaction with what [Matching] needs to tell whether two messages are about the same money. */
interface Recorded : Spend {
    val bank: String?
    val account: String?
}

/** Decides what a newly read message means next to what is already recorded. */
object Matching {
    sealed interface Result<out T> {
        data object New : Result<Nothing>
        /** Already recorded. */
        data object Known : Result<Nothing>
        /** [old] is the same payment, and this message adds the payee, the account or the fee. */
        data class Same<T>(val old: T) : Result<T>
        /** Money moved between the user's own accounts. [other] is the opposite side. */
        data class OwnTransfer<T>(val other: T) : Result<T>
    }

    const val WINDOW_MS = 30 * 60_000L
    private const val RESENT_CODE_MS = 10 * 60_000L
    private const val OWN_TRANSFER_MS = 15 * 60_000L
    private const val MAX_FEE = 10_000L // Rs 100

    private val namelessKey = Merchant.keyOf(Merchants.ONLINE_TRANSFER)
    private fun nameless(t: Recorded) = t.merchantKey == namelessKey

    /** @param near everything recorded within [WINDOW_MS] of [new]. */
    fun <T : Recorded> check(new: Recorded, beforeApproval: Boolean, near: List<T>): Result<T> {
        fun apart(t: Recorded) = kotlin.math.abs(t.occurredAt - new.occurredAt)
        val closest = near.filter { it.currency == new.currency }.sortedBy(::apart)
        val sameBank = closest.filter { it.bank == new.bank && (it.type == TxnType.TRANSFER_OUT || it.type == TxnType.PURCHASE) }

        if (new.type == TxnType.TRANSFER_OUT && beforeApproval) {
            // The same code sent again, or a code read after its transfer.
            if (sameBank.any { it.type == TxnType.TRANSFER_OUT && it.account == null && it.amountMinor == new.amountMinor && apart(it) <= RESENT_CODE_MS }) return Result.Known
        } else if (new.type == TxnType.TRANSFER_OUT || new.type == TxnType.PURCHASE) {
            // One message has no payee ("debited by 5,025"), the other names it ("5,000 to Nimal").
            sameBank.firstOrNull { old ->
                val fee = if (nameless(new)) new.amountMinor - old.amountMinor else old.amountMinor - new.amountMinor
                fee in 0..MAX_FEE && when {
                    nameless(old) && !nameless(new) -> new.account == null
                    nameless(new) && !nameless(old) -> old.account == null
                    nameless(new) && nameless(old) -> old.account == null && new.account != null && fee == 0L
                    else -> false
                }
            }?.let { return Result.Same(it) }
        }

        val opposite = when (new.type) { TxnType.TRANSFER_OUT -> TxnType.CREDIT; TxnType.CREDIT -> TxnType.TRANSFER_OUT; else -> return Result.New }
        closest.firstOrNull { other ->
            val fee = if (new.type == TxnType.TRANSFER_OUT) new.amountMinor - other.amountMinor else other.amountMinor - new.amountMinor
            other.type == opposite && (!other.excluded || other.merchantKey == CardBills.RECEIVED_KEY) && apart(other) <= OWN_TRANSFER_MS && fee in 0..MAX_FEE && differentAccounts(new, other)
        }?.let { return Result.OwnTransfer(it) }
        return Result.New
    }

    private fun differentAccounts(a: Recorded, b: Recorded) = a.bank != null && b.bank != null &&
        (a.bank != b.bank || (a.account != null && b.account != null && a.account != b.account))
}
