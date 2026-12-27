package io.github.sayururehan.wally.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Money is always whole cents in a Long, never a floating-point number. */
object Money {
    fun parse(text: String): Long? = text.replace(",", "").trim().toBigDecimalOrNull()
        ?.takeIf { it.signum() >= 0 && it < BigDecimal("1000000000000") }
        ?.setScale(2, RoundingMode.HALF_UP)?.movePointRight(2)?.toLong()

    fun format(minor: Long, currency: String = "LKR", cents: Boolean = true): String {
        val f = DecimalFormat(if (cents) "#,##0.00" else "#,##0", DecimalFormatSymbols(Locale.ENGLISH))
        f.roundingMode = RoundingMode.HALF_UP
        val sign = if (minor < 0) "−" else ""
        val unit = if (currency == "LKR") "Rs" else currency
        return "$sign$unit ${f.format(BigDecimal.valueOf(minor).abs().movePointLeft(2))}"
    }

    /** For an editable text field: no unit, no thousands separators. */
    fun plain(minor: Long): String = BigDecimal.valueOf(minor, 2).toPlainString()
}
