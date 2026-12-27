package io.github.sayururehan.wally.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Budget
import io.github.sayururehan.wally.core.Budgets
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.LimitUse
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.dayOf
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private fun percentText(p: Double) = p.toString().removeSuffix(".0") + "%"

/** The top of Home while a month with an income is running. */
@Composable
fun LeftToSpend(b: Budget, comparison: String?, onClick: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val over = b.leftMinor < 0
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(if (over) "Over budget by" else "Left to spend", style = MaterialTheme.typography.bodyLarge, color = muted)
        Text(rs(kotlin.math.abs(b.leftMinor)), style = MaterialTheme.typography.displayMedium, maxLines = 1)
        val days = if (b.daysLeft == 1) "today, the last day" else "the next ${b.daysLeft} days"
        Text(
            when {
                !over -> "About ${rs(b.perDayMinor)} a day for $days"
                b.savedMinor - b.billsDueMinor >= 0 -> "You're using money you planned to save"
                else -> "You're spending more than you earn"
            },
            color = muted,
        )
    }
    Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Line("Income", rs(b.incomeMinor))
            b.goalMinor?.let { Line("Saving goal", rs(-it)) }
            Line("Spent so far", rs(-b.spentMinor))
            if (b.billsDue > 0) Line(if (b.billsDue == 1) "1 bill still due" else "${b.billsDue} bills still due", rs(-b.billsDueMinor))
            comparison?.let { Text(it, color = muted) }
        }
    }
}

@Composable
private fun Line(label: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Text(value, style = MaterialTheme.typography.bodyLarge)
}

fun savedText(b: Budget): String {
    val saved = if (b.savedMinor >= 0) "You saved ${rs(b.savedMinor)}, ${b.savedPercent}% of your income" else "You spent ${rs(-b.savedMinor)} more than you earned"
    return when (b.goalReached) {
        true -> "$saved. Goal reached."
        false -> "$saved. ${rs(b.goalMinor!! - b.savedMinor)} short of your goal."
        null -> "$saved."
    }
}

@Composable
fun BudgetInvite(onClick: () -> Unit) = Card(
    onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
) {
    Column(Modifier.padding(16.dp)) {
        Text("How much can you still spend?", style = MaterialTheme.typography.titleMedium)
        Text("Add your income to see what's left this month, and set a saving goal.")
    }
}

@Composable
fun LimitRow(l: LimitUse, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), Arrangement.spacedBy(6.dp),
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val amber = if (isSystemInDarkTheme()) Color(0xFFE0A030) else Color(0xFFB26A00)
    val color = when (l.level) { 100 -> MaterialTheme.colorScheme.error; 80 -> amber; else -> chartColor }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Text(l.category.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text("${rs(l.spentMinor)} of ${rs(l.limitMinor)}", style = MaterialTheme.typography.bodyLarge)
    }
    Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))) {
        val share = (l.percent / 100f).coerceIn(0f, 1f)
        if (share > 0f) Box(Modifier.fillMaxWidth(share).height(8.dp).background(color, RoundedCornerShape(4.dp)))
    }
    val left = l.limitMinor - l.spentMinor
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (l.level > 0) Icon(Icons.Filled.Warning, null, Modifier.size(16.dp), tint = color)
        Text(
            when {
                left < 0 -> "${rs(-left)} over your limit"
                left == 0L -> "Limit reached"
                l.level == 80 -> "Close to your limit, ${rs(left)} left"
                else -> "${rs(left)} left"
            },
            color = muted,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetScreen(vm: MainViewModel, ui: UiState, onBack: () -> Unit) {
    val period = ui.summary.period
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val income = Budgets.income(ui.plan.incomes, period)
    val goal = Budgets.goalEntry(ui.plan.goals, period)
    var editIncome by rememberSaveable { mutableStateOf(false) }
    var editGoal by rememberSaveable { mutableStateOf(false) }
    var editLimit by remember { mutableStateOf<Category?>(null) }
    val askNotify = rememberLauncherForActivityResult(RequestPermission()) {}

    Scaffold(
        topBar = { TopAppBar({ Text("Budget") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Section(period.label) {
                Setting("Income", income?.let(::rs) ?: "Add") { editIncome = true }
                Setting(
                    "Saving goal",
                    goal?.let { g ->
                        val amount = income?.let { rs(Budgets.goalMinor(g, it)) }
                        if (g.percent != null) percentText(g.percent!!) + amount?.let { " ($it)" }.orEmpty() else rs(g.amountMinor!!)
                    } ?: "Add",
                ) { editGoal = true }
            }
            Section("Limits per month") {
                Text("Wally notifies you at 80% and again at 100%.", color = muted)
                val limits = ui.plan.limits.associate { it.category to it.amountMinor }
                Category.entries.filter { it != Category.INCOME }
                    .sortedWith(compareBy({ it !in limits }, { -(ui.usual[it] ?: 0) }))
                    .forEach { c -> Setting(c.label, limits[c]?.let(::rs) ?: "No limit", ui.usual[c]?.let { "Usually ${rs(it)}" }) { editLimit = c } }
            }
            if (ui.history.isNotEmpty()) Section("Past months") {
                val judged = ui.history.filter { it.goalReached != null }
                if (judged.isNotEmpty()) Text("You reached your goal in ${judged.count { it.goalReached == true }} of ${judged.size}.", color = muted)
                ui.history.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Text(b.period.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(if (b.savedMinor >= 0) "Saved ${rs(b.savedMinor)} (${b.savedPercent}%)" else "Overspent ${rs(-b.savedMinor)}")
                        when (b.goalReached) {
                            true -> Icon(Icons.Filled.CheckCircle, "Goal reached", tint = MaterialTheme.colorScheme.primary)
                            false -> Icon(Icons.Filled.Warning, "Goal missed", tint = muted)
                            null -> Unit
                        }
                    }
                }
            }
        }
    }

    if (editIncome) {
        val deposits = remember(ui.txns) {
            val since = LocalDate.now().minusDays(40)
            ui.txns.filter { it.type == TxnType.CREDIT && !it.excluded && it.lkrMinor != null && dayOf(it.occurredAt) >= since }
                .sortedByDescending { it.lkrMinor }.take(3)
        }
        IncomeDialog(
            period.label, income, first = ui.plan.incomes.isEmpty(),
            deposits = deposits.map { it.lkrMinor!! to "${rs(it.lkrMinor!!)} on ${dayOf(it.occurredAt).format(shortDay)}" },
            onClose = { editIncome = false },
        ) { amount, once, earlier ->
            editIncome = false
            vm.saveIncome(if (earlier && ui.first.month < period.month) ui.first else period, once, amount)
        }
    }
    if (editGoal) GoalDialog(goal?.percent, goal?.amountMinor, onClose = { editGoal = false }) { percent, amount ->
        editGoal = false
        // The first goal also judges earlier months. Later changes leave the past alone.
        vm.saveGoal(if (ui.plan.goals.isEmpty() && ui.first.month < period.month) ui.first else period, percent, amount)
    }
    editLimit?.let { c ->
        val old = ui.plan.limits.firstOrNull { it.category == c }?.amountMinor
        AmountDialog("${c.label} limit", "Rupees per month", old, ui.usual[c]?.let { "You usually spend ${rs(it)}." }, "No limit".takeIf { old != null }, { editLimit = null }) {
            editLimit = null
            vm.saveLimit(c, it)
            if (it != null && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun Setting(label: String, value: String, detail: String? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        detail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
}

private val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)

@Composable
private fun AmountDialog(
    title: String, label: String, old: Long?, hint: String?, remove: String?, onClose: () -> Unit, onSave: (Long?) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(old?.let { Money.plain(it).removeSuffix(".00") }.orEmpty()) }
    val amount = Money.parse(text)?.takeIf { it > 0 }
    AlertDialog(
        onClose, title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(label) }, singleLine = true, isError = text.isNotEmpty() && amount == null,
                supportingText = hint?.let { { Text(it) } }, keyboardOptions = decimal,
            )
        },
        confirmButton = { TextButton({ onSave(amount) }, enabled = amount != null) { Text("Save") } },
        dismissButton = { if (remove != null) TextButton({ onSave(null) }) { Text(remove) } else TextButton(onClose) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IncomeDialog(
    month: String, old: Long?, first: Boolean, deposits: List<Pair<Long, String>>, onClose: () -> Unit, onSave: (Long, Boolean, Boolean) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(old?.let { Money.plain(it).removeSuffix(".00") }.orEmpty()) }
    // The first time: does it cover earlier months too? Later: is it for this month only?
    var option by rememberSaveable { mutableStateOf(first) }
    val amount = Money.parse(text)?.takeIf { it > 0 }
    AlertDialog(
        onClose, title = { Text("Income") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text, { text = it }, label = { Text("Rupees per month") }, singleLine = true, isError = text.isNotEmpty() && amount == null,
                    keyboardOptions = decimal,
                )
                if (deposits.isNotEmpty()) {
                    Text("Recent deposits", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        deposits.forEach { (minor, label) -> SuggestionChip({ text = Money.plain(minor).removeSuffix(".00") }, { Text(label) }) }
                    }
                }
                if (first) Toggle("Same in earlier months", "Shows what you saved in them", option) { option = it }
                else Toggle("Only for $month", "Otherwise it applies from then on", option) { option = it }
            }
        },
        confirmButton = { TextButton({ onSave(amount!!, !first && option, first && option) }, enabled = amount != null) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun GoalDialog(percent: Double?, fixed: Long?, onClose: () -> Unit, onSave: (Double?, Long?) -> Unit) {
    var asPercent by rememberSaveable { mutableStateOf(fixed == null) }
    var text by rememberSaveable { mutableStateOf(percent?.let { percentText(it).removeSuffix("%") } ?: fixed?.let { Money.plain(it).removeSuffix(".00") }.orEmpty()) }
    val share = text.toDoubleOrNull()?.takeIf { it > 0 && it <= 100 }
    val amount = Money.parse(text)?.takeIf { it > 0 }
    val valid = if (asPercent) share != null else amount != null
    AlertDialog(
        onClose, title = { Text("Saving goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(asPercent, { asPercent = true; text = "" }, { Text("Percent") })
                    FilterChip(!asPercent, { asPercent = false; text = "" }, { Text("Fixed amount") })
                }
                OutlinedTextField(
                    text, { text = it }, label = { Text(if (asPercent) "Percent of income" else "Rupees per month") }, singleLine = true,
                    isError = text.isNotEmpty() && !valid, keyboardOptions = decimal,
                )
            }
        },
        confirmButton = { TextButton({ if (asPercent) onSave(share, null) else onSave(null, amount) }, enabled = valid) { Text("Save") } },
        dismissButton = {
            if (percent != null || fixed != null) TextButton({ onSave(null, null) }) { Text("No goal") } else TextButton(onClose) { Text("Cancel") }
        },
    )
}
