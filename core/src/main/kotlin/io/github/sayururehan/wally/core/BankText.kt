package io.github.sayururehan.wally.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Pieces that the bank readers share. Patterns see the message with each run of spaces and line breaks as one space. */
internal const val AMOUNT = """(?<cur>[A-Z]{3}|Rs\.?)\s*(?<amt>\d[\d,]*(?:\.\d{1,2})?|\.\d{2})"""
/** For banks that write the number first: "53.42 USD". */
internal const val AMOUNT_FIRST = """(?<amt>\d[\d,]*(?:\.\d{1,2})?|\.\d{2})\s*(?<cur>[A-Z]{3})"""

internal fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

internal fun MatchResult.opt(name: String): String? =
    try { groups[name]?.value?.trim()?.ifEmpty { null } } catch (_: IllegalArgumentException) { null }

internal fun MatchResult.txn(type: TxnType, who: String, lkrText: String? = null, fee: String? = null): ParsedTxn? {
    val extra = fee?.let(Money::parse) ?: 0
    val amount = Money.parse(opt("amt") ?: return null)?.takeIf { it > 0 }?.plus(extra) ?: return null
    val currency = opt("cur")!!.uppercase().let { if (it.startsWith("RS")) "LKR" else it }
    val lkr = if (currency == "LKR") amount else lkrText?.let(Money::parse)
    return ParsedTxn(type, amount, currency, lkr, who.trim(' ', '.', ',', '-', ':'), opt("acc"), BankTime.parse(opt("date"), opt("time")))
}

internal object BankTime {
    private val zone = ZoneId.of("Asia/Colombo")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /**
     * Reads 26/12/26, 26.12.26, 26-Dec-2026, 26 Dec 2026 and 2026-12-26, with a 12 or 24 hour time.
     * Needs both parts. With only a date, the time the SMS was sent is more precise.
     */
    fun parse(date: String?, time: String?): Long? {
        if (date == null || time == null) return null
        return try {
            val p = date.trim().split('/', '.', '-', ' ')
            if (p.size != 3) return null
            val (d, m, y) = if (p[0].length == 4) Triple(p[2], p[1], p[0]) else Triple(p[0], p[1], p[2])
            val month = m.toIntOrNull() ?: (months.indexOf(m.lowercase().take(3)) + 1)
            val year = y.toInt().let { if (it < 100) 2000 + it else it }
            val clock = time.uppercase().removeSuffix("AM").removeSuffix("PM").trim().split(":").map(String::toInt)
            val hour = when {
                time.endsWith("PM", true) && clock[0] < 12 -> clock[0] + 12
                time.endsWith("AM", true) && clock[0] == 12 -> 0
                else -> clock[0]
            }
            LocalDate.of(year, month, d.toInt()).atTime(LocalTime.of(hour, clock[1], clock.getOrElse(2) { 0 }))
                .atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }
}

/**
 * A bank that sends alerts from known sender names.
 *
 * @param senders letters and digits only, in capitals: "NDB CARD" is NDBCARD.
 */
abstract class TextBank(
    final override val bankName: String,
    final override val shortName: String,
    final override val support: Support,
    final override val senderLike: List<String>,
    private val senders: Set<String>,
) : BankParser {

    // Phones sometimes add invisible characters to sender names, so compare letters and digits only.
    override fun handles(sender: String) = plain(sender) in senders

    protected fun plain(sender: String) = sender.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    /** Null if no format fits. */
    protected abstract fun read(text: String): ParsedTxn?

    /** Messages that mention money but aren't about the user's own payment. */
    protected open fun skip(text: String): Boolean = false

    final override fun parse(body: String): ParseResult {
        val text = body.replace(Regex("""[\s\u00A0]+"""), " ").trim()
        if (skip(text)) return ParseResult.Ignored
        read(text)?.let { return ParseResult.Transaction(it) }
        val worthAsking = anyAmount.containsMatchIn(text) && movement.containsMatchIn(text) &&
            !notTransaction.containsMatchIn(text) && !failed.containsMatchIn(text)
        return if (worthAsking) ParseResult.Unrecognised else ParseResult.Ignored
    }

    private companion object {
        val anyAmount = rx("""\b(?:LKR|USD|EUR|GBP|AUD|SGD|INR|AED|Rs\.?)\s*\.?\d[\d,]*|\d\.\d{2}\s*(?:LKR|USD|EUR|GBP)\b""")
        val movement = rx("""debit|credit|purchase|withdr|pa(?:id|yment)|transfer|trf\b|txn|trxn|transaction|spent|deposit|settle|processed|charged""")
        val notTransaction = rx(
            """\bOTP\b|one[- ]time (?:pass|pin|code)|verification code|use code \d+|temporary (?:pin|password)|""" +
                """\d+\s?% (?:off|discount|savings|cash ?back)|\bT&C|\bterms apply|\bpromo|\bapply now|\bwin\b|\benjoy\b|""" +
                """min(?:imum)? payment|\bstatement\b|\boutstanding\b|\bis due\b""",
        )
        val failed = rx("""\b(?:declined|unsuccessful|insufficient|rejected|exceeded|failed)\b|funds are not available""")
    }
}
