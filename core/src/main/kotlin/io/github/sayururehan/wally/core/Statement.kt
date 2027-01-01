package io.github.sayururehan.wally.core

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * A group as its members see it: in a picture, in a message, or on the web page in docs/split.
 * People are numbers that point into [people], so nothing here depends on the database.
 */
data class Statement(
    val group: String,
    val on: LocalDate,
    val people: List<String>,
    /** The person who sends it. */
    val me: Int,
    /** Newest first. */
    val lines: List<Line>,
    val debts: List<Debt>,
    /** How to pay the sender, in their own words. */
    val payNote: String = "",
    /** Older lines that were left out to keep a link short. The debts and totals include them. */
    val omitted: Int = 0,
    val totals: List<Total> = people.indices.map { p ->
        val shared = lines.filter { !it.settlement }.flatMap { it.parts }.filter { it.person == p.toLong() }
        Total(shared.sumOf { it.paidMinor }, shared.sumOf { it.owedMinor })
    },
) {
    data class Line(val title: String, val day: LocalDate, val minor: Long, val parts: List<Part>, val settlement: Boolean)
    data class Share(override val person: Long, override val paidMinor: Long, override val owedMinor: Long) : Part
    data class Total(val paidMinor: Long, val owedMinor: Long)

    fun name(p: Long) = people[p.toInt()]
    val totalMinor get() = totals.sumOf { it.owedMinor }

    /** The part of a link after the #. Browsers keep that part to themselves, so no server ever sees it. */
    fun encode(): String {
        val json = buildString {
            append("""{"v":1,"g":${quote(group)},"d":${on.toEpochDay()},"p":[${people.joinToString(",", transform = ::quote)}],"m":$me,"x":[""")
            lines.joinTo(this, ",") { l ->
                fun pairs(of: (Part) -> Long) = l.parts.filter { of(it) != 0L }.joinToString(",", "[", "]") { "${it.person},${of(it)}" }
                "[${quote(l.title)},${l.day.toEpochDay()},${l.minor},${pairs { it.paidMinor }},${pairs { it.owedMinor }},${if (l.settlement) 1 else 0}]"
            }
            append("""],"o":$omitted,"t":[${totals.joinToString(",") { "[${it.paidMinor},${it.owedMinor}]" }}]""")
            append(""","s":[${debts.joinToString(",") { "[${it.from},${it.to},${it.minor}]" }}],"n":${quote(payNote)}}""")
        }
        val out = ByteArrayOutputStream()
        val deflater = Deflater(9, true)
        DeflaterOutputStream(out, deflater).use { it.write(json.toByteArray()) }
        deflater.end()
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    /** A link of at most [max] characters. Leaves out the oldest expenses if it has to. */
    fun link(page: String, max: Int = 4000): String {
        var s = this
        while (true) {
            val link = "$page#${s.encode()}"
            if (link.length <= max || s.lines.isEmpty()) return link
            val keep = s.lines.size * 3 / 4
            s = s.copy(lines = s.lines.take(keep), omitted = s.omitted + s.lines.size - keep)
        }
    }

    fun text(): String = buildString {
        appendLine("*$group*")
        appendLine("Shared expenses on ${on.format(DAY)}")
        appendLine()
        if (debts.isEmpty()) appendLine("Everyone is settled up.")
        debts.forEach { appendLine("${name(it.from)} pays ${name(it.to)} ${money(it.minor)}") }
        if (payNote.isNotBlank()) { appendLine(); appendLine("How to pay ${people[me]}: ${payNote.trim()}") }
        val spent = lines.filter { !it.settlement }
        if (spent.isNotEmpty()) {
            appendLine(); appendLine("*Expenses*")
            spent.take(MOST).forEach { appendLine("${it.title}, ${money(it.minor)} (${payers(it)} paid). ${shares(it)}") }
            if (spent.size + omitted > MOST) appendLine("and ${spent.size + omitted - MOST} more")
        }
        val back = lines.filter { it.settlement }
        if (back.isNotEmpty()) { appendLine(); appendLine("*Already paid*"); back.take(MOST).forEach { appendLine("${settled(it)} ${money(it.minor)}") } }
    }.trim()

    fun settled(l: Line) = "${payers(l)} paid ${l.parts.filter { it.owedMinor > 0 }.joinToString(" and ") { name(it.person) }}"

    /** Who has which part, as short as it can be said. */
    fun shares(l: Line): String {
        val parts = l.parts.filter { it.owedMinor > 0 }
        if (parts.isEmpty()) return ""
        val equal = parts.maxOf { it.owedMinor } - parts.minOf { it.owedMinor } <= 1 // A cent that doesn't divide.
        return when {
            !equal -> parts.joinToString { "${name(it.person)} ${money(it.owedMinor)}" }
            parts.size == 1 -> "All for ${name(parts[0].person)}"
            parts.size == people.size -> "${money(parts.minOf { it.owedMinor })} each"
            else -> "${money(parts.minOf { it.owedMinor })} each for ${parts.dropLast(1).joinToString { name(it.person) }} and ${name(parts.last().person)}"
        }
    }

    fun payers(l: Line) = l.parts.filter { it.paidMinor > 0 }.joinToString(" and ") { name(it.person) }

    companion object {
        private const val MOST = 15
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

        /** Friends pay exact amounts, so cents show whenever there are any. */
        fun money(minor: Long) = Money.format(minor, cents = minor % 100 != 0L)

        private fun quote(s: String) = buildString {
            append('"')
            s.forEach { c -> when { c == '"' || c == '\\' -> append('\\').append(c); c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c) } }
            append('"')
        }
    }
}
