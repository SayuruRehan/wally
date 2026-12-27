package io.github.sayururehan.wally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.MonthlyPayment
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private fun perMonth(list: List<MonthlyPayment>) = rs(list.sumOf { it.lkrMinor ?: 0 }) + " a month"

/** The Home screen's way in to [MonthlyScreen]. */
@Composable
fun MonthlySummary(all: List<MonthlyPayment>, onClick: () -> Unit) = Section("Monthly payments") {
    val active = all.filter { !it.stopped }
    Panel(padding = RowsPadding) {
        Item(
            if (active.isEmpty()) "None found yet" else perMonth(active),
            active.firstOrNull { it.nextDue >= LocalDate.now() }?.let { "Next: ${it.name}, around ${it.nextDue.format(shortDay)}" } ?: "Subscriptions and regular bills",
            R.drawable.ic_repeat, opens = true, onClick = onClick,
        )
    }
}

@Composable
fun MonthlyScreen(all: List<MonthlyPayment>, onBack: () -> Unit, onAdd: (String, Long, Int) -> Unit, onRemove: (MonthlyPayment) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val (stopped, active) = all.partition { it.stopped }
    Scaffold(topBar = { BackBar("Monthly payments", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (active.isNotEmpty()) Text(perMonth(active), style = MaterialTheme.typography.headlineMedium)
                val unknown = active.count { it.lkrMinor == null }
                if (unknown > 0) Note("Not counting $unknown with no rupee amount yet")
                Note(
                    if (all.isEmpty()) "Wally lists a vendor here after it charges you about the same amount a month apart. You can also add your own."
                    else "Found from your past payments. This list is for planning, so it doesn't change your spending total.",
                )
                MainButton("Add payment", Modifier.padding(top = 12.dp)) { adding = true }
            }
            if (active.isNotEmpty()) Panel(padding = RowsPadding, gap = 0.dp) { active.forEach { p -> PaymentRow(p) { onRemove(p) } } }
            if (stopped.isNotEmpty()) Section("May have stopped") {
                Panel(padding = RowsPadding, gap = 0.dp) { stopped.forEach { p -> PaymentRow(p) { onRemove(p) } } }
            }
        }
    }
    if (adding) AddDialog({ adding = false }) { name, amount, day -> adding = false; onAdd(name, amount, day) }
}

@Composable
private fun PaymentRow(p: MonthlyPayment, onRemove: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Ic(categoryIcon(LocalCategories.current.info(p.category).icon), tint = muted)
    Column(Modifier.weight(1f)) {
        Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Note(
            when {
                p.stopped -> "Last paid ${p.lastPaid?.format(shortDay)}"
                p.nextDue < LocalDate.now() -> "Expected ${p.nextDue.format(shortDay)}"
                else -> "Next around ${p.nextDue.format(shortDay)}"
            } + if (p.addedByUser) ", added by you" else "",
        )
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(p.lkrMinor?.let(::rs) ?: Money.format(p.amountMinor, p.currency), style = MaterialTheme.typography.bodyLarge)
        if (p.currency != "LKR" && p.lkrMinor != null) Note(Money.format(p.amountMinor, p.currency))
    }
    IconButton(onRemove) { Ic(R.drawable.ic_close, "Remove ${p.name}", tint = muted, size = 20.dp) }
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
            LinkButton("Add", enabled = name.isNotBlank() && minor != null && dayNumber != null) { onAdd(name, minor!!, dayNumber!!) }
        },
        dismissButton = { LinkButton("Cancel", onClick = onClose) },
    )
}
