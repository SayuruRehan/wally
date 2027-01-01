package io.github.sayururehan.wally.data

import io.github.sayururehan.wally.core.Debt
import io.github.sayururehan.wally.core.Splits
import io.github.sayururehan.wally.core.Statement
import io.github.sayururehan.wally.dayOf
import java.time.LocalDate

class Shared(val expense: SplitExpense, val parts: List<SplitPart>) {
    val payers get() = parts.filter { it.paidMinor > 0 }
    fun part(p: SplitPerson?) = parts.firstOrNull { it.person == p?.id }
}

/** A group with everything in it. */
class Group(val info: SplitGroup, people: List<SplitPerson>, /** Newest first. */ val shared: List<Shared>) {
    /** The user first. */
    val people = people.sortedWith(compareBy({ !it.isMe }, { it.id }))
    val id get() = info.id
    val name get() = info.name
    val me = people.firstOrNull { it.isMe }
    val balances = Splits.balances(shared.map { it.parts })
    val debts: List<Debt> = if (info.simplify) Splits.simplest(balances) else Splits.direct(shared.map { it.parts })
    /** What the user gets back, or has to pay if it is below zero. */
    val mine = balances[me?.id] ?: 0
    val totalMinor get() = shared.filter { !it.expense.settlement }.sumOf { it.expense.amountMinor }
    val latest get() = shared.firstOrNull()?.expense?.occurredAt ?: info.createdAt

    fun name(id: Long) = people.firstOrNull { it.id == id }?.let { if (it.isMe) "You" else it.name } ?: "Someone"

    /** For people without Wally, so with the user's own name instead of "You". */
    fun statement(today: LocalDate, payNote: String): Statement {
        val place = people.withIndex().associate { it.value.id to it.index.toLong() }
        return Statement(
            name, today, people.map { it.name }, people.indexOf(me).coerceAtLeast(0),
            shared.map { s ->
                Statement.Line(
                    s.expense.title, dayOf(s.expense.occurredAt), s.expense.amountMinor,
                    s.parts.mapNotNull { p -> place[p.person]?.let { Statement.Share(it, p.paidMinor, p.owedMinor) } }, s.expense.settlement,
                )
            },
            debts.mapNotNull { d -> Debt(place[d.from] ?: return@mapNotNull null, place[d.to] ?: return@mapNotNull null, d.minor) }, payNote,
        )
    }

    companion object {
        fun all(groups: List<SplitGroup>, people: List<SplitPerson>, shared: List<SplitExpense>, parts: List<SplitPart>): List<Group> {
            val partsOf = parts.groupBy { it.expenseId }
            // An expense without parts is one that is being saved at this moment.
            val of = shared.mapNotNull { e -> partsOf[e.id]?.let { Shared(e, it) } }.groupBy { it.expense.groupId }
            val peopleOf = people.groupBy { it.groupId }
            return groups.map { Group(it, peopleOf[it.id].orEmpty(), of[it.id].orEmpty()) }.sortedByDescending { it.latest }
        }
    }
}
