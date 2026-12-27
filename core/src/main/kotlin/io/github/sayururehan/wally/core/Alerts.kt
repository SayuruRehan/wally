package io.github.sayururehan.wally.core

/** A payment that deserves a second look. */
data class Alert(val kind: Kind, val txn: Spend, val title: String, val detail: String) {
    enum class Kind { DOUBLE_CHARGE, PRICE_RISE, LARGE }

    /** Stays the same if the entry gets a new database id, such as after restoring a backup. */
    val id: String get() = "$kind:${txn.merchantKey}:${txn.occurredAt}:${txn.amountMinor}"
}

object Alerts {
    private const val DAY = 86_400_000L
    private const val RECENT = 14 * DAY
    private const val DOUBLE_WINDOW = 10 * 60_000L

    /** Alerts about the last two weeks, newest first, and at most one per payment. */
    fun find(txns: List<Spend>, monthly: List<MonthlyPayment>, now: Long): List<Alert> {
        val bought = txns.filter { it.type == TxnType.PURCHASE && !it.excluded }.sortedBy { it.occurredAt }
        // What the user typed in themselves is no news to them.
        val recent = bought.filter { it.occurredAt > now - RECENT && (it !is Recorded || it.bank != null) }
        val found = recent.mapNotNull { doubleCharge(it, bought, txns) } +
            monthly.mapNotNull { m -> recent.lastOrNull { it.merchantKey == m.merchantKey }?.let { priceRise(it, m) } } +
            recent.mapNotNull { large(it, bought) }
        return found.sortedWith(compareByDescending<Alert> { it.txn.occurredAt }.thenBy { it.kind }).distinctBy { it.txn.id }
    }

    private fun doubleCharge(t: Spend, bought: List<Spend>, all: List<Spend>): Alert? {
        fun same(o: Spend) = o.merchantKey == t.merchantKey && o.amountMinor == t.amountMinor && o.currency == t.currency
        val first = bought.lastOrNull { o ->
            o.id != t.id && same(o) && t.occurredAt - o.occurredAt in 0..DOUBLE_WINDOW && (o.occurredAt < t.occurredAt || o.id < t.id)
        } ?: return null
        if (all.any { it.type == TxnType.REFUND && same(it) && it.occurredAt >= first.occurredAt }) return null
        val minutes = (t.occurredAt - first.occurredAt) / 60_000
        val gap = when (minutes) { 0L -> "in the same minute"; 1L -> "1 minute apart"; else -> "$minutes minutes apart" }
        return Alert(Alert.Kind.DOUBLE_CHARGE, t, "Charged twice at ${t.merchant}?", "Two payments of ${Money.format(t.amountMinor, t.currency)}, $gap.")
    }

    private fun priceRise(t: Spend, m: MonthlyPayment): Alert? {
        val before = m.previousMinor ?: return null
        // Phone and power bills change every month, so a higher one isn't news.
        if (m.category == Category.BILLS || t.amountMinor != m.amountMinor || t.currency != m.currency) return null
        if (t.amountMinor * 100 < before * 102) return null
        return Alert(
            Alert.Kind.PRICE_RISE, t, "${t.merchant} costs more now",
            "${Money.format(t.amountMinor, t.currency)} this time, up from ${Money.format(before, t.currency)}.",
        )
    }

    private fun large(t: Spend, bought: List<Spend>): Alert? {
        val value = t.lkrMinor ?: return null
        val before = bought.filter { it.occurredAt < t.occurredAt && it.lkrMinor != null }
        val here = before.filter { it.merchantKey == t.merchantKey }.map { it.lkrMinor!! }.sorted()
        if (here.size >= 4 && value >= 300_000 && value >= 3 * here[here.size / 2]) {
            return Alert(Alert.Kind.LARGE, t, "Unusually large payment at ${t.merchant}", "${Money.format(value)}. You usually pay around ${Money.format(here[here.size / 2], cents = false)} there.")
        }
        val lately = before.filter { it.occurredAt > t.occurredAt - 90 * DAY }.map { it.lkrMinor!! }
        if (lately.size >= 20 && value >= 1_000_000 && value * 2 >= lately.max() * 3) {
            return Alert(Alert.Kind.LARGE, t, "Large payment at ${t.merchant}", "${Money.format(value)} is your biggest card payment in 3 months.")
        }
        return null
    }
}
