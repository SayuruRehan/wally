package io.github.sayururehan.wally.core

/**
 * Payments to one payee that look like credit card bills. If Wally also reads the card's own messages,
 * a bill repeats money that was already counted purchase by purchase, so the user is asked about it.
 */
data class CardBill<T : Recorded>(val merchantKey: String, val name: String, val payments: List<T>) {
    val totalMinor: Long get() = payments.sumOf { it.lkrMinor ?: 0 }
    /** What to store the answer under: the payee, or each payment if the bank doesn't name the payee. */
    val answerKeys: List<String> get() = if (Merchants.isCatchAll(merchantKey)) payments.map(CardBills::paymentKey) else listOf(merchantKey)
}

object CardBills {
    val RECEIVED_KEY = Merchant.keyOf(Merchants.CARD_PAYMENT)
    private const val SETTLES_WITHIN = 4 * 86_400_000L
    private val named = Regex(
        """\bcredit\s*cards?\b|\bcards?\s*(?:bills?|payments?|settle\w*|dues?)\b|\bcc\s*(?:bill|payment|settle\w*)\b|\b(?:visa|master\s?card|amex|american express)\s+(?:card|bill|payment|settle\w*)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun paymentKey(t: Recorded) = "${t.merchantKey}:${t.occurredAt}:${t.amountMinor}"

    /** @param answered keys the user has already decided on, see [CardBill.answerKeys]. */
    fun <T : Recorded> find(txns: List<T>, answered: Set<String>): List<CardBill<T>> {
        val received = txns.filter { it.type == TxnType.CREDIT && it.merchantKey == RECEIVED_KEY }
        fun settles(t: T) = received.any { it.amountMinor == t.amountMinor && it.currency == t.currency && it.occurredAt - t.occurredAt in -SETTLES_WITHIN..SETTLES_WITHIN }
        return txns.filter {
            (it.type == TxnType.TRANSFER_OUT || it.type == TxnType.PURCHASE) && !it.excluded && it.bank != null &&
                it.merchantKey !in answered && paymentKey(it) !in answered && (named.containsMatchIn(it.merchant) || settles(it))
        }.groupBy { it.merchantKey }.map { (key, l) -> CardBill(key, l.maxBy { it.occurredAt }.merchant, l) }
            .sortedByDescending { it.totalMinor }
    }
}
