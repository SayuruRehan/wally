package io.github.sayururehan.wally.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.MonthSummary
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private fun rs(minor: Long) = Money.format(minor, cents = false)

@Composable
fun HomeScreen(vm: MainViewModel, ui: UiState, onReview: () -> Unit, onMonthly: () -> Unit, onOpen: (Filter) -> Unit) {
    val s = ui.summary
    val importing by vm.importing.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        MonthPicker(s.month, ui.firstMonth, vm::showMonth)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Spent", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rs(s.spentMinor), style = MaterialTheme.typography.displayMedium, maxLines = 1)
            comparison(s)?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (s.moneyInMinor > 0) Text("${rs(s.moneyInMinor)} came in", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (importing) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Reading your past bank messages…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        update?.let { UpdateCard(vm, it) }
        if (ui.reviews.isNotEmpty()) Notice(
            if (ui.reviews.size == 1) "1 bank message needs a look" else "${ui.reviews.size} bank messages need a look",
            "Not in your total yet, because Wally couldn't read the wording.", onReview,
        )
        if (s.missingLkr > 0) Notice(
            if (s.missingLkr == 1) "1 foreign payment has no rupee amount" else "${s.missingLkr} foreign payments have no rupee amount",
            if (ui.prefs.convertForeign) "Not in your total yet. Wally will try the exchange rate again when you're online." else "Add the rupee amount to include it in your total.",
        ) { onOpen(Filter(month = s.month, needsRupees = true)) }

        if (ui.txns.isNotEmpty()) MonthlySummary(ui.monthly, onMonthly)
        if (s.byCategory.isEmpty()) {
            Text(
                if (ui.txns.isEmpty()) "Nothing here yet. Your next card payment will show up as soon as the bank's SMS arrives."
                else "No spending in ${s.month.format(monthName)}.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Section("Day by day") { DayChart(s) }
            Section("Categories") {
                val max = s.byCategory.maxOf { it.minor }
                s.byCategory.forEach { c -> BarRow(c.key.label, c.minor, max) { onOpen(Filter(category = c.key, month = s.month)) } }
            }
            Section("Top vendors") {
                val top = s.byMerchant.filter { it.minor > 0 }.take(6)
                top.forEach { v -> BarRow(v.key, v.minor, top.first().minor) { onOpen(Filter(query = v.key, month = s.month)) } }
            }
        }
    }
}

private fun comparison(s: MonthSummary): String? {
    val before = s.previousMinor ?: return null
    val today = LocalDate.now()
    val last = s.month.minusMonths(1)
    val name = last.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH))
    val period = if (s.month == YearMonth.from(today)) "at this point in $name" else "in $name"
    val diff = s.spentMinor - before
    return when {
        diff > 0 -> "${rs(diff)} more than $period"
        diff < 0 -> "${rs(-diff)} less than $period"
        else -> "Same as $period"
    }
}

@Composable
private fun MonthPicker(month: YearMonth, first: YearMonth, onPick: (YearMonth) -> Unit) = Row(
    Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    IconButton(onClick = { onPick(month.minusMonths(1)) }, enabled = month > first) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month")
    }
    Text(month.format(monthName), style = MaterialTheme.typography.titleMedium)
    IconButton(onClick = { onPick(month.plusMonths(1)) }, enabled = month < YearMonth.now()) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month")
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
    content()
}

@Composable
private fun Notice(title: String, detail: String, onClick: () -> Unit) = Card(
    onClick = onClick, modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
) {
    Column(Modifier.padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BarRow(label: String, minor: Long, max: Long, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), Arrangement.spacedBy(6.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(rs(minor), style = MaterialTheme.typography.bodyLarge)
    }
    Box(Modifier.fillMaxWidth().height(8.dp)) {
        val share = if (max > 0) (minor.toFloat() / max).coerceIn(0f, 1f) else 0f
        if (share > 0f) Box(
            Modifier.fillMaxWidth(share.coerceAtLeast(0.01f)).height(8.dp)
                .background(chartColor, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)),
        )
    }
}

@Composable
private fun DayChart(s: MonthSummary) {
    val days = s.byDay
    val peak = days.indices.maxBy { days[it] }
    var picked by remember(s.month) { mutableStateOf<Int?>(null) }
    val shown = picked ?: peak
    val bar = chartColor
    val faded = bar.copy(alpha = 0.45f)
    val line = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Text(
            s.month.atDay(shown + 1).format(shortDay) + ": " + rs(days[shown]) + if (picked == null) ", your biggest day" else "",
            color = muted,
        )
        Canvas(
            Modifier.fillMaxWidth().height(128.dp).padding(top = 12.dp)
                .semantics { contentDescription = "Spending per day. Biggest day ${peak + 1}, ${rs(days[peak])}. Tap a day to see its total." }
                .pointerInput(days) {
                    detectTapGestures { p -> picked = (p.x / size.width * days.size).toInt().coerceIn(days.indices) }
                },
        ) {
            val max = days[peak].coerceAtLeast(1)
            val slot = size.width / days.size
            val w = (slot - 2.dp.toPx()).coerceAtMost(24.dp.toPx())
            val r = CornerRadius(minOf(4.dp.toPx(), w / 2))
            days.forEachIndexed { i, v ->
                if (v <= 0) return@forEachIndexed
                val h = (size.height * v / max).coerceAtLeast(2.dp.toPx())
                val at = Rect(Offset(i * slot + (slot - w) / 2, size.height - h), Size(w, h))
                drawPath(Path().apply { addRoundRect(RoundRect(at, topLeft = r, topRight = r)) }, if (i == shown) bar else faded)
            }
            drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
            listOf(1, days.size / 2, days.size).forEach { Text("$it", style = MaterialTheme.typography.labelMedium, color = muted) }
        }
    }
}
