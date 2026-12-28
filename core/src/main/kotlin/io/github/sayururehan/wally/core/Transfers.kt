package io.github.sayururehan.wally.core

/** Who a transfer may have been for, with the category used for them last time. */
data class Payee(val name: String, val category: Category)

/** Online transfers whose message doesn't say who was paid, and names the user has given to earlier ones. */
object Transfers {
    private val account = Regex("""Account ending \d{4}""")

    /** True for a name that came from the bank's message but doesn't tell the user anything. */
    fun nameless(t: Spend) = t.type == TxnType.TRANSFER_OUT && (account.matches(t.merchant) || Merchant.keyOf(t.merchant).let { it == t.merchantKey && Merchants.isCatchAll(it) })

    /** Transfers the user could name. What is left out of the spending needs no name. */
    fun <T : Recorded> unnamed(txns: List<T>): List<T> = txns.filter { it.bank != null && !it.excluded && nameless(it) }

    /**
     * The best guesses for [t]: first those who got the same amount before, then a similar one, then whoever
     * is paid most often. [typed] narrows them down.
     */
    fun suggest(t: Spend, txns: List<Spend>, typed: String = "", max: Int = 4): List<Payee> =
        txns.filter { it.type == TxnType.TRANSFER_OUT && it.id != t.id && !it.excluded && !nameless(it) }
            .groupBy { it.merchant.trim().lowercase() }.values
            .filter { it[0].merchant.contains(typed.trim(), ignoreCase = true) }
            .sortedWith(
                compareByDescending<List<Spend>> { l -> l.maxOf { closeness(it, t) } }.thenByDescending { it.size }.thenByDescending { l -> l.maxOf { it.occurredAt } },
            )
            .take(max).map { l -> l.maxBy { it.occurredAt }.let { Payee(it.merchant, it.category) } }

    private fun closeness(a: Spend, b: Spend) = when {
        a.currency != b.currency -> 0
        a.amountMinor == b.amountMinor -> 2
        kotlin.math.abs(a.amountMinor - b.amountMinor) * 10 <= b.amountMinor -> 1
        else -> 0
    }

    /**
     * What stands for the payee: the vendor's key, or the name the user typed where the bank gave none.
     * Null if nobody has said who it is.
     */
    fun payeeKey(t: Spend): String? = when {
        !Merchants.isCatchAll(t.merchantKey) -> t.merchantKey
        Merchant.keyOf(t.merchant) != t.merchantKey -> Merchant.keyOf(t.merchant)
        else -> null
    }
}
