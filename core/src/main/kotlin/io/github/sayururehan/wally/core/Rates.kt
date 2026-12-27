package io.github.sayururehan.wally.core

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Turns foreign card payments into rupees.
 *
 * A bank bills a foreign payment at the card network's rate for the day plus its own percentage.
 * Neither is in the SMS, so this is an estimate: that day's market rate plus a percentage the user can set.
 */
object Rates {
    const val DEFAULT_CHARGE = 3.5

    fun toLkr(amountMinor: Long, lkrPerUnit: Double, chargePercent: Double): Long =
        BigDecimal.valueOf(amountMinor)
            .multiply(BigDecimal.valueOf(lkrPerUnit))
            .multiply(BigDecimal.ONE + BigDecimal.valueOf(chargePercent).movePointLeft(2))
            .setScale(0, RoundingMode.HALF_UP).toLong()

    /** From a table of "one US dollar is worth this much", works out rupees for one unit of [currency]. */
    fun lkrPerUnit(perDollar: (String) -> Double?, currency: String): Double? {
        val lkr = perDollar("LKR")?.takeIf { it > 0 } ?: return null
        if (currency == "USD") return lkr
        val other = perDollar(currency)?.takeIf { it > 0 } ?: return null
        return lkr / other
    }
}
