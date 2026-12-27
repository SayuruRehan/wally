package io.github.sayururehan.wally.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Change
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.TrendMonth
import io.github.sayururehan.wally.core.Trends
import io.github.sayururehan.wally.zone
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

@Composable
fun TrendsScreen(ui: UiState, onOpen: (Filter) -> Unit) {
    val months = ui.trends
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    // Start on the last finished month, because it can be compared.
    var picked by remember(months.size, ui.prefs.startDay) {
        mutableStateOf(months.indexOfLast { it.complete }.let { if (it < 0) months.lastIndex else it })
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        val side = Modifier.padding(horizontal = 20.dp)
        Text("Trends", side, style = MaterialTheme.typography.headlineMedium)
        if (months.all { it.total == 0L }) {
            Text("Once you have some spending, you'll see how it changes from month to month.", side, color = muted)
            return@Column
        }
        val sums = remember(months) { Category.entries.associateWith { c -> months.sumOf { it.spent(c) } }.filterValues { it > 0 } }
        Row(Modifier.horizontalScroll(rememberScrollState()).then(side), Arrangement.spacedBy(8.dp)) {
            FilterChip(category == null, { category = null }, { Text("All") })
            sums.entries.sortedByDescending { it.value }.forEach { (c, _) -> FilterChip(category == c, { category = c }, { Text(c.label) }) }
        }
        val month = months[picked.coerceIn(months.indices)]
        val average = Trends.average(months, category)
        Column(side) {
            val note = when {
                month.period == ui.current -> " so far"
                !month.complete -> ", from the first message Wally has"
                else -> ""
            }
            Text(month.period.label + note, color = muted)
            Text(rs(month.spent(category)), style = MaterialTheme.typography.headlineLarge)
            average?.let { Text("Average ${rs(it)} a month", color = muted) }
            MonthChart(months, category, average, months.indexOf(month)) { picked = it }
        }

        val comparison = remember(ui.txns, months, month) { Trends.compare(ui.txns, months, month, zone, ui.prefs.countCash) }
        if (category == null) Column(side) {
            Section("What changed") {
                if (comparison == null) Text(
                    if (month.period == ui.current) "You'll see this when the month is over." else "There's no full month before this one to compare with.",
                    color = muted,
                ) else {
                    val against = if (comparison.months == 1) "Compared with the month before" else "Compared with your average over the ${comparison.months} months before"
                    Text(if (comparison.changes.isEmpty()) "$against, nothing changed much." else "$against:", color = muted)
                    comparison.changes.take(6).forEach { c -> ChangeRow(c) { onOpen(Filter(category = c.category, period = month.period)) } }
                }
            }
        }
        val summary = remember(ui.txns, month, category) {
            Spending.summarise(ui.txns.filter { category == null || it.category == category }, month.period, LocalDate.now(), zone, ui.prefs.countCash)
        }
        val vendors = summary.byMerchant.filter { it.minor > 0 }.take(8)
        if (vendors.isNotEmpty()) Column(side) {
            Section("Vendors in ${month.period.label}") {
                vendors.forEach { v -> BarRow(v.key, v.minor, vendors.first().minor) { onOpen(Filter(query = v.key, category = category, period = month.period)) } }
            }
        }
    }
}

@Composable
private fun ChangeRow(c: Change, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val up = c.diff > 0
    Icon(if (up) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, if (up) "Up" else "Down", tint = muted)
    Column(Modifier.weight(1f)) {
        Text("${c.category.label} ${if (up) "up" else "down"} ${rs(kotlin.math.abs(c.diff))}", style = MaterialTheme.typography.bodyLarge)
        c.vendor?.let { Text("Mostly $it", color = muted) }
    }
    Text("${rs(c.before)} to ${rs(c.minor)}", color = muted)
}

@Composable
private fun MonthChart(months: List<TrendMonth>, category: Category?, average: Long?, picked: Int, onPick: (Int) -> Unit) {
    val values = months.map { it.spent(category).coerceAtLeast(0) }
    val bar = chartColor
    val faded = bar.copy(alpha = 0.45f)
    val line = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        Modifier.fillMaxWidth().height(168.dp).padding(top = 16.dp)
            .semantics { contentDescription = "Spending per month. " + months.indices.joinToString { "${months[it].period.label}: ${rs(values[it])}" } }
            .pointerInput(months.size) { detectTapGestures { p -> onPick((p.x / size.width * months.size).toInt().coerceIn(months.indices)) } },
    ) {
        val max = maxOf(values.max(), average ?: 0, 1)
        val slot = size.width / months.size
        val w = (slot - 4.dp.toPx()).coerceAtMost(24.dp.toPx())
        val r = CornerRadius(4.dp.toPx())
        values.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val h = (size.height * v / max).coerceAtLeast(2.dp.toPx())
            val at = Rect(Offset(i * slot + (slot - w) / 2, size.height - h), Size(w, h))
            drawPath(Path().apply { addRoundRect(RoundRect(at, topLeft = r, topRight = r)) }, if (i == picked) bar else faded)
        }
        average?.let {
            val y = size.height - size.height * it / max
            drawLine(muted, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        }
        drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        // With many months, name every second one, counting back from the newest.
        val step = if (months.size > 8) 2 else 1
        months.forEachIndexed { i, m ->
            Text(
                if ((months.lastIndex - i) % step == 0) m.period.month.format(shortMonth) else "", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = muted, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
            )
        }
    }
    if (average != null) Text("Dashed line: average. Tap a month to see it.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = muted)
}
