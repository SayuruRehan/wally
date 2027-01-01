@file:OptIn(ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Budget
import io.github.sayururehan.wally.core.Budgets
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.LimitUse
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.dayOf
import java.time.LocalDate

private fun percentText(p: Double) = p.toString().removeSuffix(".0") + "%"

/** The top of Home while a month with an income is running. */
@Composable
fun LeftToSpend(b: Budget, comparison: String?, onClick: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val over = b.leftMinor < 0
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (over) "Over budget by" else "Left to spend", style = MaterialTheme.typography.bodyLarge, color = muted)
        Text(rs(kotlin.math.abs(b.leftMinor)), style = MaterialTheme.typography.displayMedium, maxLines = 1)
        val days = if (b.daysLeft == 1) "today, the last day" else "the next ${b.daysLeft} days"
        Text(
            when {
                !over -> "About ${rs(b.perDayMinor)} a day for $days"
                b.savedMinor - b.billsDueMinor >= 0 -> "You're using money you planned to save"
                else -> "You're spending more than you earn"
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        comparison?.let { Note(it) }
    }
    Panel(onClick = onClick) {
        Line("Income", rs(b.incomeMinor))
        b.goalMinor?.let { Line("Saving goal", rs(-it)) }
        Line("Spent so far", rs(-b.spentMinor))
        if (b.billsDue > 0) Line(if (b.billsDue == 1) "1 bill still due" else "${b.billsDue} bills still due", rs(-b.billsDueMinor))
    }
}

@Composable
private fun Line(label: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = muted)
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
fun BudgetInvite(onClick: () -> Unit) =
    ActionCard(R.drawable.ic_budget, "How much can you still spend?", "Add your income to see what's left this month, and set a saving goal.", onClick = onClick)

@Composable
fun LimitRow(l: LimitUse, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp),
) {
    val info = LocalCategories.current.info(l.category)
    val color = when (l.level) { 100 -> MaterialTheme.colorScheme.error; 80 -> warnColor; else -> MaterialTheme.colorScheme.primary }
    val left = l.limitMinor - l.spentMinor
    Ic(categoryIcon(info.icon), tint = muted)
    Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Text(info.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text("${rs(l.spentMinor)} of ${rs(l.limitMinor)}", style = MaterialTheme.typography.bodyLarge)
        }
        Bar(l.percent / 100f, color)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (l.level > 0) Ic(R.drawable.ic_warning, tint = color, size = 16.dp)
            Note(
                when {
                    left < 0 -> "${rs(-left)} over your limit"
                    left == 0L -> "Limit reached"
                    l.level == 80 -> "Close to your limit, ${rs(left)} left"
                    else -> "${rs(left)} left"
                },
            )
        }
    }
}

@Composable
fun BudgetScreen(vm: MainViewModel, ui: UiState, onBack: () -> Unit) {
    val period = ui.summary.period
    val names = ui.categories
    val income = Budgets.income(ui.plan.incomes, period)
    val goal = Budgets.goalEntry(ui.plan.goals, period)
    var editIncome by rememberSaveable { mutableStateOf(false) }
    var editGoal by rememberSaveable { mutableStateOf(false) }
    var editLimit by rememberSaveable { mutableStateOf<Category?>(null) }
    var allLimits by rememberSaveable { mutableStateOf(false) }
    val askNotify = rememberLauncherForActivityResult(RequestPermission()) {}
    val accent = MaterialTheme.colorScheme.primary

    Scaffold(topBar = { BackBar("Budget", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Section(period.label) {
                Panel(padding = RowsPadding, gap = 0.dp) {
                    Item("Income", value = income?.let(::rs) ?: "Add", valueColor = accent, onClick = { editIncome = true })
                    Item(
                        "Saving goal", valueColor = accent, onClick = { editGoal = true },
                        value = goal?.let { g ->
                            val amount = income?.let { rs(Budgets.goalMinor(g, it)) }
                            if (g.percent != null) percentText(g.percent!!) + amount?.let { " ($it)" }.orEmpty() else rs(g.amountMinor!!)
                        } ?: "Add",
                    )
                }
            }
            Section("Limits per month") {
                Note("Wally notifies you at 80% and again at 100%.")
                val limits = ui.plan.limits.associate { it.category to it.amountMinor }
                // Those with a limit first, then where the money goes. The rest only on request.
                val now = ui.summary.byCategory.associate { it.key to it.minor }
                val offered = names.all.filter { it.category != Category.INCOME && (!it.hidden || it.category in limits) }
                    .sortedWith(compareBy({ it.category !in limits }, { -maxOf(ui.usual[it.category] ?: 0, now[it.category] ?: 0) }))
                val shown = if (allLimits) offered else offered.take(maxOf(6, limits.size))
                Panel(padding = RowsPadding, gap = 0.dp) {
                    shown.forEach { c ->
                        Item(
                            c.label, ui.usual[c.category]?.let { "Usually ${rs(it)}" } ?: now[c.category]?.let { "${rs(it)} this month" }, categoryIcon(c.icon), limits[c.category]?.let(::rs) ?: "Set",
                            valueColor = if (c.category in limits) accent else muted, onClick = { editLimit = c.category },
                        )
                    }
                }
                if (offered.size > shown.size) LinkButton("Show all categories") { allLimits = true }
            }
            if (ui.history.isNotEmpty()) Section("Past months") {
                val judged = ui.history.filter { it.goalReached != null }
                if (judged.isNotEmpty()) Note("You reached your goal in ${judged.count { it.goalReached == true }} of ${judged.size}.")
                Panel(padding = RowsPadding, gap = 0.dp) {
                    ui.history.forEach { b ->
                        Item(
                            b.period.label, if (b.savedMinor >= 0) "Saved ${b.savedPercent}% of income" else "Spent more than you earned", value = rs(b.savedMinor),
                            trailing = {
                                when (b.goalReached) {
                                    true -> Ic(R.drawable.ic_done, "Goal reached", tint = accent)
                                    false -> Ic(R.drawable.ic_close, "Goal missed", tint = muted)
                                    null -> Unit
                                }
                            },
                        )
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
        AmountDialog("${names.label(c)} limit", "Rupees per month", old, ui.usual[c]?.let { "You usually spend ${rs(it)}." }, "No limit".takeIf { old != null }, { editLimit = null }) {
            editLimit = null
            vm.saveLimit(c, it)
            if (it != null && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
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
        confirmButton = { LinkButton("Save", enabled = amount != null) { onSave(amount) } },
        dismissButton = { if (remove != null) LinkButton(remove) { onSave(null) } else LinkButton("Cancel", onClick = onClose) },
    )
}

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
                    Note("Recent deposits")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        deposits.forEach { (minor, label) -> Chip(label, false) { text = Money.plain(minor).removeSuffix(".00") } }
                    }
                }
                if (first) Toggle("Same in earlier months", "Shows what you saved in them", option) { option = it }
                else Toggle("Only for $month", "Otherwise it applies from then on", option) { option = it }
            }
        },
        confirmButton = { LinkButton("Save", enabled = amount != null) { onSave(amount!!, !first && option, first && option) } },
        dismissButton = { LinkButton("Cancel", onClick = onClose) },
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
                    Chip("Percent", asPercent) { asPercent = true; text = "" }
                    Chip("Fixed amount", !asPercent) { asPercent = false; text = "" }
                }
                OutlinedTextField(
                    text, { text = it }, label = { Text(if (asPercent) "Percent of income" else "Rupees per month") }, singleLine = true,
                    isError = text.isNotEmpty() && !valid, keyboardOptions = decimal,
                )
            }
        },
        confirmButton = { LinkButton("Save", enabled = valid) { if (asPercent) onSave(share, null) else onSave(null, amount) } },
        dismissButton = {
            if (percent != null || fixed != null) LinkButton("No goal") { onSave(null, null) } else LinkButton("Cancel", onClick = onClose)
        },
    )
}
