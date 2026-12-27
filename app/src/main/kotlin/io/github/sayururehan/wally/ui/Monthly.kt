package io.github.sayururehan.wally.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.MonthlyPayment
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private fun perMonth(list: List<MonthlyPayment>) = Money.format(list.sumOf { it.lkrMinor ?: 0 }, cents = false) + " a month"

/** The Home screen's way in to [MonthlyScreen]. */
@Composable
fun MonthlySummary(all: List<MonthlyPayment>, onClick: () -> Unit) = Section("Monthly payments") {
    val active = all.filter { !it.stopped }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (active.isEmpty()) "None found yet" else perMonth(active), style = MaterialTheme.typography.bodyLarge)
            Text(
                active.firstOrNull { it.nextDue >= LocalDate.now() }?.let { "Next: ${it.name}, around ${it.nextDue.format(shortDay)}" }
                    ?: "Subscriptions and regular bills",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Open")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyScreen(
    all: List<MonthlyPayment>, onBack: () -> Unit, onAdd: (String, Long, Int) -> Unit, onRemove: (MonthlyPayment) -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<MonthlyPayment?>(null) }
    val (stopped, active) = all.partition { it.stopped }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Scaffold(
        topBar = {
            TopAppBar({ Text("Monthly payments") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton({ Text("Add payment") }, { Icon(Icons.Filled.Add, "Add payment") }, { adding = true })
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 96.dp)) {
            item {
                Column(Modifier.padding(end = 12.dp, bottom = 16.dp), Arrangement.spacedBy(4.dp)) {
                    if (active.isNotEmpty()) Text(perMonth(active), style = MaterialTheme.typography.headlineMedium)
                    val unknown = active.count { it.lkrMinor == null }
                    if (unknown > 0) Text("Not counting $unknown with no rupee amount yet", color = muted)
                    Text(
                        if (all.isEmpty()) "Wally lists a vendor here after it charges you about the same amount a month apart. You can also add your own."
                        else "Found from your past payments. This list is for planning, so it doesn't change your spending total.",
                        color = muted,
                    )
                }
            }
            items(active, key = { it.merchantKey }) { PaymentRow(it) { removing = it } }
            if (stopped.isNotEmpty()) item {
                Text("May have stopped", Modifier.padding(top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
            }
            items(stopped, key = { it.merchantKey }) { PaymentRow(it) { removing = it } }
        }
    }
    if (adding) AddDialog({ adding = false }) { name, amount, day -> adding = false; onAdd(name, amount, day) }
    removing?.let { p ->
        AlertDialog(
            { removing = null },
            title = { Text("Remove ${p.name}?") },
            text = { Text("It leaves this list, but your payments stay. To bring it back, open one of its payments and turn on “Monthly payment”.") },
            confirmButton = { TextButton({ removing = null; onRemove(p) }) { Text("Remove") } },
            dismissButton = { TextButton({ removing = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun PaymentRow(p: MonthlyPayment, onRemove: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.weight(1f)) {
        Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                p.stopped -> "Last paid ${p.lastPaid?.format(shortDay)}"
                p.nextDue < LocalDate.now() -> "Expected ${p.nextDue.format(shortDay)}"
                else -> "Next around ${p.nextDue.format(shortDay)}"
            } + if (p.addedByUser) ", added by you" else "",
            color = muted,
        )
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(p.lkrMinor?.let { Money.format(it, cents = false) } ?: Money.format(p.amountMinor, p.currency), style = MaterialTheme.typography.bodyLarge)
        if (p.currency != "LKR" && p.lkrMinor != null) Text(Money.format(p.amountMinor, p.currency), color = muted)
    }
    IconButton(onRemove) { Icon(Icons.Filled.Close, "Remove ${p.name}", tint = muted) }
}

@Composable
private fun AddDialog(onClose: () -> Unit, onAdd: (String, Long, Int) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf("") }
    val minor = Money.parse(amount)?.takeIf { it > 0 }
    val dayNumber = day.toIntOrNull()?.takeIf { it in 1..31 }
    AlertDialog(
        onClose,
        title = { Text("Add a monthly payment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Name") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                OutlinedTextField(
                    amount, { amount = it }, label = { Text("Amount in rupees") }, singleLine = true,
                    isError = amount.isNotEmpty() && minor == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    day, { day = it }, label = { Text("Day of the month (1 to 31)") }, singleLine = true,
                    isError = day.isNotEmpty() && dayNumber == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            TextButton({ onAdd(name, minor!!, dayNumber!!) }, enabled = name.isNotBlank() && minor != null && dayNumber != null) { Text("Add") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
