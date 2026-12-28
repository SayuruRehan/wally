package io.github.sayururehan.wally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Recaps
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.Trends
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import io.github.sayururehan.wally.zone
import java.time.LocalDate

/** One month on one page. Reads top to bottom: how much, compared to what, why, and on what. */
@Composable
fun SummaryScreen(ui: UiState, period: Period, onBack: () -> Unit, onOpen: (Filter) -> Unit, onEdit: (Txn) -> Unit) {
    val cash = ui.prefs.countCash
    val s = remember(ui.txns, period, cash) { Spending.summarise(ui.txns, period, LocalDate.now(), zone, cash) }
    val recap = remember(ui.txns, s) { Recaps.of(ui.txns, s, zone, cash) }
    val month = ui.trends.firstOrNull { it.period == period }
    val comparison = remember(ui.txns, period) { month?.let { Trends.compare(ui.txns, ui.trends, it, zone, cash) } }
    val names = LocalCategories.current

    Scaffold(topBar = { BackBar(period.label, onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (period == ui.current) "Spent so far" else "You spent", style = MaterialTheme.typography.bodyLarge, color = muted)
                Text(rs(s.spentMinor), style = MaterialTheme.typography.displayMedium, maxLines = 1)
                val before = ui.trends.filter { it.complete && it.period.month < period.month }.takeLast(3)
                if (month?.complete == true && before.isNotEmpty()) {
                    val usual = before.sumOf { it.total } / before.size
                    val diff = s.spentMinor - usual
                    val than = if (before.size == 1) "the month before" else "your average over the ${before.size} months before"
                    Text(if (diff == 0L) "The same as $than" else "${rs(kotlin.math.abs(diff))} ${if (diff > 0) "more" else "less"} than $than", style = MaterialTheme.typography.bodyLarge)
                }
            }
            ui.history.firstOrNull { it.period == period }?.let { b ->
                Panel(padding = RowsPadding, gap = 0.dp) {
                    Item("Income", icon = R.drawable.ic_income, value = rs(b.incomeMinor))
                    Item(
                        if (b.savedMinor >= 0) "Saved" else "Overspent", if (b.savedMinor >= 0) "${b.savedPercent}% of your income" else null, R.drawable.ic_savings, rs(kotlin.math.abs(b.savedMinor)),
                        valueColor = if (b.savedMinor < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    b.goalMinor?.let { g ->
                        Item(if (b.goalReached == true) "Goal reached" else "Goal missed by ${rs(g - b.savedMinor)}", icon = if (b.goalReached == true) R.drawable.ic_done else R.drawable.ic_close, value = rs(g))
                    }
                }
            }
            val (up, down) = comparison?.changes.orEmpty().partition { it.diff > 0 }
            for ((title, list) in listOf("What went up" to up, "What went down" to down)) if (list.isNotEmpty()) Section(title) {
                Panel(padding = RowsPadding, gap = 0.dp) { list.take(3).forEach { c -> ChangeRow(c) { onOpen(Filter(categories = setOf(c.category), period = period)) } } }
            }
            val categories = s.byCategory.filter { it.minor > 0 }.take(5)
            if (categories.isNotEmpty()) Section("Where it went") {
                Panel(padding = RowsPadding, gap = 0.dp) {
                    categories.forEachIndexed { i, c ->
                        BarRow(names.label(c.key), c.minor, categories.first().minor, i == 0, categoryIcon(names.info(c.key).icon)) { onOpen(Filter(categories = setOf(c.key), period = period)) }
                    }
                }
            }
            if (recap.biggest.isNotEmpty()) Section("Biggest payments") {
                Panel(padding = RowsPadding, gap = 0.dp) {
                    recap.biggest.forEach { t ->
                        Item(t.merchant, "${dayLabel(dayOf(t.occurredAt))}, ${names.label(t.category)}", categoryIcon(names.info(t.category).icon), rs(Spending.countedMinor(t, cash)), onClick = { onEdit(t) })
                    }
                }
            }
            if (recap.payments == 0) Text("No spending in ${period.label}.", style = MaterialTheme.typography.bodyLarge, color = muted)
            else if (period != ui.current) Note(
                (if (recap.payments == 1) "1 payment" else "${recap.payments} payments") + " in all" +
                    when (recap.quietDays) { 0 -> ", with something on every day."; 1 -> ", and 1 day without spending."; else -> ", and ${recap.quietDays} days without spending." },
            )
        }
    }
}
