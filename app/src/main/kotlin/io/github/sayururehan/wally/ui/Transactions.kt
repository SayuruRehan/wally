package io.github.sayururehan.wally.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayName = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private fun dayLabel(d: LocalDate) = when (d) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> d.format(dayName)
}
private fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(io.github.sayururehan.wally.zone).format(time)

private fun Txn.needsRupees() = lkrMinor == null && !excluded && type != TxnType.CREDIT && type != TxnType.DECLINED

private fun Filter.matches(t: Txn): Boolean {
    if (category != null && t.category != category) return false
    if (period != null && dayOf(t.occurredAt) !in period) return false
    if (needsRupees && !t.needsRupees()) return false
    val q = query.trim()
    return q.isEmpty() || t.merchant.contains(q, true) || t.note.contains(q, true) || t.category.label.contains(q, true) || t.bank?.let { it.contains(q, true) || Banks.shortName(it).contains(q, true) } == true ||
        Money.format(t.amountMinor, t.currency).contains(q)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TransactionsScreen(vm: MainViewModel, ui: UiState, onEdit: (Txn) -> Unit) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val days = remember(ui.txns, filter) { ui.txns.filter(filter::matches).groupBy { dayOf(it.occurredAt) }.toList() }
    val severalBanks = remember(ui.txns) { ui.txns.mapNotNull { it.bank }.distinct().size > 1 }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            filter.query, { vm.filter.value = filter.copy(query = it) },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            placeholder = { Text("Search vendor, bank, note or amount") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) IconButton({ vm.filter.value = filter.copy(query = "") }) { Icon(Icons.Filled.Close, "Clear search") }
            },
        )
        if (filter.category != null || filter.period != null || filter.needsRupees) Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            filter.period?.let { p ->
                InputChip(true, { vm.filter.value = filter.copy(period = null) }, { Text(p.label) },
                    trailingIcon = { Icon(Icons.Filled.Close, "Remove") })
            }
            if (filter.needsRupees) InputChip(
                true, { vm.filter.value = filter.copy(needsRupees = false) }, { Text("No rupee amount") }, trailingIcon = { Icon(Icons.Filled.Close, "Remove") },
            )
            filter.category?.let { c ->
                InputChip(true, { vm.filter.value = filter.copy(category = null) }, { Text(c.label) }, trailingIcon = { Icon(Icons.Filled.Close, "Remove") })
            }
        }
        if (days.isEmpty()) Text(
            if (ui.txns.isEmpty()) "No transactions yet." else "Nothing matches.",
            Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            days.forEach { (day, list) ->
                stickyHeader(key = day.toEpochDay()) {
                    Surface(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), Arrangement.SpaceBetween) {
                            Text(dayLabel(day), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            val total = list.sumOf { Spending.countedMinor(it, ui.prefs.countCash) }
                            if (total != 0L) Text(Money.format(total), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(list, key = { "t${it.id}" }) { t -> TxnRow(t, severalBanks) { onEdit(t) } }
            }
        }
    }
}

@Composable
private fun TxnRow(t: Txn, showBank: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val dead = t.type == TxnType.DECLINED || t.excluded
    Column(Modifier.weight(1f)) {
        Text(t.merchant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (dead) muted else MaterialTheme.colorScheme.onSurface)
        val status = when {
            t.type == TxnType.DECLINED -> "Declined"
            t.type == TxnType.REFUND -> "Refund, ${t.category.label}"
            t.excluded -> "Not counted"
            else -> t.category.label
        }
        val bank = if (showBank && t.bank != null) ", ${Banks.shortName(t.bank)}" else ""
        Text("$status$bank, ${clock(t.occurredAt)}", style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
    }
    Column(horizontalAlignment = Alignment.End) {
        val sign = if (t.type == TxnType.CREDIT || t.type == TxnType.REFUND) "+" else ""
        Text(
            sign + Money.format(t.amountMinor, t.currency), style = MaterialTheme.typography.bodyLarge,
            color = if (dead) muted else if (sign == "+") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (dead) TextDecoration.LineThrough else null,
        )
        if (t.currency != "LKR") Text(
            t.lkrMinor?.let { if (t.lkrEstimated) "About ${Money.format(it, cents = false)}" else Money.format(it) } ?: "Add rupee amount",
            style = MaterialTheme.typography.bodyMedium, color = muted,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(reviews: List<Review>, onBack: () -> Unit, onAdd: (Review) -> Unit, onDismiss: (Review) -> Unit) = Scaffold(
    topBar = {
        TopAppBar({ Text("Messages to check") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    },
) { padding ->
    LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                if (reviews.isEmpty()) "All done. There's nothing left to check."
                else "These mention money, but Wally doesn't know their wording. Add the ones that are spending and remove the rest.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(reviews, key = { it.id }) { r ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    Text("${r.sender}, ${dayLabel(dayOf(r.sentAt))}", style = MaterialTheme.typography.titleSmall)
                    Text(r.body)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ onAdd(r) }) { Text("Add as expense") }
                        TextButton({ onDismiss(r) }) { Text("Remove") }
                    }
                }
            }
        }
    }
}
