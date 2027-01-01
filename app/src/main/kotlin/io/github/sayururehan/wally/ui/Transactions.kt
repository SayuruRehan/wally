@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Categories
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.ComBankParser
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.Statement.Companion.money
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.core.covers
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import io.github.sayururehan.wally.zone
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayName = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
fun dayLabel(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> d.format(dayName)
}
private fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).format(time)

private fun Txn.needsRupees() = lkrMinor == null && shareMinor == null && !excluded && type != TxnType.CREDIT && type != TxnType.DECLINED

private fun Filter.matches(t: Txn, names: Categories): Boolean {
    if (!categories.covers(t.category)) return false
    if (banks.isNotEmpty() && t.bank.orEmpty() !in banks) return false
    if (period != null && dayOf(t.occurredAt) !in period) return false
    if (needsRupees && !t.needsRupees()) return false
    val q = query.trim()
    return q.isEmpty() || t.merchant.contains(q, true) || t.note.contains(q, true) || names.label(t.category).contains(q, true) ||
        t.bank?.let { it.contains(q, true) || Banks.shortName(it).contains(q, true) } == true || Money.format(t.amountMinor, t.currency).contains(q)
}

private enum class Picking { MONTH, CATEGORIES, BANKS, MOVE }

@Composable
fun TransactionsScreen(vm: MainViewModel, ui: UiState, onEdit: (Txn) -> Unit, onSelecting: (Boolean) -> Unit, onNames: () -> Unit) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val names = ui.categories
    val shown = remember(ui.txns, filter, names) { ui.txns.filter { filter.matches(it, names) } }
    val days = remember(shown) { shown.groupBy { dayOf(it.occurredAt) }.toList() }
    val banks = remember(ui.txns) { ui.txns.map { it.bank.orEmpty() }.distinct().sorted() }
    val used = remember(ui.txns, names) { ui.txns.map { it.category }.toSet().let { u -> names.all.filter { it.category in u } } }
    val spent = remember(shown, ui.prefs.countCash) { shown.sumOf { Spending.countedMinor(it, ui.prefs.countCash) } }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var chosenIds by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    val chosen = remember(shown, chosenIds) { shown.filter { it.id in chosenIds } }
    fun stop() { choosing = false; chosenIds = emptySet() }
    BackHandler(enabled = choosing) { stop() }
    LaunchedEffect(choosing) { onSelecting(choosing) }

    Column(Modifier.fillMaxSize()) {
        if (choosing) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(::stop) { Ic(R.drawable.ic_close, "Stop selecting") }
            Text(if (chosen.isEmpty()) "Select payments" else "${chosen.size} selected", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
            if (chosen.isNotEmpty()) {
                IconButton({ picking = Picking.MOVE }) { Ic(R.drawable.ic_tag, "Change category") }
                val count = chosen.all { it.excluded }
                IconButton({ vm.setExcluded(chosen, !count); stop() }) { if (count) Ic(R.drawable.ic_done, "Count in my spending") else Ic(R.drawable.ic_leave_out, "Leave out of my spending") }
                IconButton({ vm.delete(chosen); stop() }) { Ic(R.drawable.ic_delete, "Delete") }
            }
        } else OutlinedTextField(
            filter.query, { vm.filter.value = filter.copy(query = it) },
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp),
            placeholder = { Note("Search vendor, note or amount") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            leadingIcon = { Ic(R.drawable.ic_search, tint = muted) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) IconButton({ vm.filter.value = filter.copy(query = "") }) { Ic(R.drawable.ic_close, "Clear search") }
            },
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedBorderColor = Color.Transparent,
            ),
        )
        FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
            Chip(filter.period?.label ?: "All time", filter.period != null, opens = true) { picking = Picking.MONTH }
            Chip(names.describe(filter.categories, used.map { it.category }), filter.categories.isNotEmpty(), opens = true) { picking = Picking.CATEGORIES }
            if (banks.size > 1) Chip(
                when (filter.banks.size) { 0 -> "All banks"; 1 -> bankName(filter.banks.first()); else -> "${filter.banks.size} banks" }, filter.banks.isNotEmpty(), opens = true,
            ) { picking = Picking.BANKS }
            if (filter.needsRupees) Chip("No rupee amount", true, R.drawable.ic_close) { vm.filter.value = filter.copy(needsRupees = false) }
        }
        val narrowed = filter != Filter()
        if (days.isEmpty()) {
            if (ui.txns.isEmpty()) Empty(R.drawable.ic_list, "No payments yet", "They appear here as your bank's messages arrive. Tap + to add one yourself.")
            else Empty(R.drawable.ic_search, "Nothing matches", "Try another word, or show everything again.") { QuietButton("Clear filters") { vm.filter.value = Filter() } }
        } else Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Note((if (shown.size == 1) "1 payment" else "${shown.size} payments") + ", ${rs(spent)} spent", Modifier.weight(1f))
            if (choosing) LinkButton(if (chosen.size == shown.size) "Select none" else "Select all") { chosenIds = if (chosen.size == shown.size) emptySet() else shown.map { it.id }.toSet() }
            else {
                if (narrowed) LinkButton("Show all") { vm.filter.value = Filter() }
                LinkButton("Select") { choosing = true }
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            // Only for users of the one bank whose transfer message carries a code.
            val held = !ui.seen.delayNote && ui.txns.any { it.type == TxnType.TRANSFER_OUT && it.bank == ComBankParser.bankName }
            if (!choosing && !narrowed && days.isNotEmpty() && (held || ui.unnamed.isNotEmpty())) item(key = "notes") {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp)) {
                    if (held) ActionCard(R.drawable.ic_info, "ComBank transfers show up later", "Android can hide messages with an approval code from other apps for 3 hours. Wally adds the transfer once it can read the message, so there's no need to add it by hand.") {
                        LinkButton("Got it", onClick = vm::sawDelayNote)
                    }
                    if (ui.unnamed.isNotEmpty()) Panel(padding = RowsPadding) {
                        Item(if (ui.unnamed.size == 1) "1 transfer without a name" else "${ui.unnamed.size} transfers without a name", "Say who they were for", R.drawable.ic_transfers, opens = true, onClick = onNames)
                    }
                }
            }
            days.forEach { (day, list) ->
                stickyHeader(key = day.toEpochDay()) {
                    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp), Arrangement.SpaceBetween) {
                            Text(dayLabel(day), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            val total = list.sumOf { Spending.countedMinor(it, ui.prefs.countCash) }
                            if (total != 0L) Note(Money.format(total))
                        }
                    }
                }
                items(list, key = { "t${it.id}" }) { t ->
                    fun toggle() { chosenIds = if (t.id in chosenIds) chosenIds - t.id else chosenIds + t.id }
                    TxnRow(
                        t, showBank = banks.count { it.isNotEmpty() } > 1, ticked = if (choosing) t.id in chosenIds else null,
                        onClick = { if (choosing) toggle() else onEdit(t) }, onHold = { choosing = true; toggle() },
                    )
                }
            }
        }
    }

    fun close() { picking = null }
    when (picking) {
        Picking.MONTH -> MonthSheet(ui.first, ui.current, filter.period, anyTime = true, ::close) { vm.filter.value = filter.copy(period = it) }
        Picking.CATEGORIES -> {
            // What each category adds up to with the other filters as they are.
            val sums = remember(ui.txns, filter) {
                val others = filter.copy(categories = emptySet())
                ui.txns.filter { others.matches(it, names) }.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { Spending.countedMinor(it, ui.prefs.countCash) } }
            }
            TickSheet("Categories", categoryTicks(used) { sums[it] ?: 0 }, filter.categories, { vm.filter.value = filter.copy(categories = it) }, ::close)
        }
        Picking.BANKS -> TickSheet("Banks", banks.map { Tick(it, bankName(it)) }, filter.banks, { vm.filter.value = filter.copy(banks = it) }, ::close)
        Picking.MOVE -> PickCategorySheet(if (chosen.size == 1) "Move 1 payment to" else "Move ${chosen.size} payments to", names, ::close) { vm.setCategory(chosen, it); stop() }
        null -> Unit
    }
}

private fun bankName(bank: String) = if (bank.isEmpty()) "Added by hand" else Banks.shortName(bank)

@Composable
fun PickCategorySheet(title: String, names: Categories, onClose: () -> Unit, onPick: (Category) -> Unit) = Sheet(title, onClose) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp)) {
        CategoryChips(names.visible.filter { it.category != Category.INCOME }, emptySet()) { onPick(it); onClose() }
    }
}

/** [ticked] is null unless the user is selecting payments. */
@Composable
private fun TxnRow(t: Txn, showBank: Boolean, ticked: Boolean?, onClick: () -> Unit, onHold: () -> Unit) = Row(
    Modifier.fillMaxWidth()
        .background(if (ticked == true) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .semantics { if (ticked != null) selected = ticked }
        .combinedClickable(onLongClickLabel = "Select", onLongClick = onHold, onClick = onClick)
        .heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    val names = LocalCategories.current
    val dead = t.type == TxnType.DECLINED || t.excluded
    if (ticked != null) Checkbox(ticked, null, Modifier.size(24.dp)) else Ic(categoryIcon(names.info(t.category).icon), tint = muted)
    Column(Modifier.weight(1f)) {
        Text(t.merchant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (dead) muted else MaterialTheme.colorScheme.onSurface)
        val status = when {
            t.type == TxnType.DECLINED -> "Declined"
            t.type == TxnType.REFUND -> "Refund, ${names.label(t.category)}"
            t.excluded -> "Not counted"
            else -> names.label(t.category)
        }
        val bank = if (showBank && t.bank != null) ", ${Banks.shortName(t.bank)}" else ""
        Note("$status$bank, ${clock(t.occurredAt)}", maxLines = 1)
    }
    Column(horizontalAlignment = Alignment.End) {
        val sign = if (t.type == TxnType.CREDIT || t.type == TxnType.REFUND) "+" else ""
        Text(
            sign + Money.format(t.amountMinor, t.currency), style = MaterialTheme.typography.bodyLarge, maxLines = 1,
            color = if (dead) muted else if (sign == "+") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (dead) TextDecoration.LineThrough else null,
        )
        t.shareMinor?.let { Note("Your part ${money(it)}") }
        if (t.currency != "LKR" && t.shareMinor == null) Note(t.lkrMinor?.let { if (t.lkrEstimated) "About ${rs(it)}" else Money.format(it) } ?: "Add rupee amount")
    }
}

@Composable
fun ReviewScreen(reviews: List<Review>, onBack: () -> Unit, onAdd: (Review) -> Unit, onDismiss: (List<Review>) -> Unit) = Scaffold(
    topBar = { BackBar("Messages to check", onBack) },
) { padding ->
    LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (reviews.isEmpty()) item { Empty(R.drawable.ic_done, "All done", "There's nothing left to check.") }
        else item {
            Note("These mention money, but Wally doesn't know their wording. Add the ones that are spending and remove the rest.")
            if (reviews.size > 1) LinkButton("Remove all ${reviews.size}") { onDismiss(reviews) }
        }
        items(reviews, key = { it.id }) { r ->
            Panel(gap = 12.dp) {
                Text("${r.sender}, ${dayLabel(dayOf(r.sentAt))}", style = MaterialTheme.typography.titleSmall)
                Text(r.body)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuietButton("Add as expense") { onAdd(r) }
                    LinkButton("Remove") { onDismiss(listOf(r)) }
                }
            }
        }
    }
}
