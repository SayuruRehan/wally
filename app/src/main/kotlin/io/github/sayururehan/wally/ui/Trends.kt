@file:OptIn(ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Change
import io.github.sayururehan.wally.core.Spending
import io.github.sayururehan.wally.core.TrendMonth
import io.github.sayururehan.wally.core.Trends
import io.github.sayururehan.wally.core.covers
import io.github.sayururehan.wally.zone
import java.time.LocalDate

private const val QUICK = 4

@Composable
fun TrendsScreen(vm: MainViewModel, ui: UiState, onOpen: (Filter) -> Unit) {
    val months = ui.trends
    val names = ui.categories
    val saved by vm.trendCategories.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    // Start on the last finished month, because it can be compared.
    var picked by rememberSaveable(months.size, ui.prefs.startDay) {
        mutableStateOf(months.indexOfLast { it.complete }.let { if (it < 0) months.lastIndex else it })
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text("Trends", style = MaterialTheme.typography.headlineMedium)
        if (months.all { it.total == 0L }) {
            Empty(R.drawable.ic_trends, "Nothing to compare yet", "Once you have some spending, you'll see how it changes from month to month.")
            return@Column
        }
        // The largest first. Categories without spending would only be in the way.
        val used = remember(months, names) { names.all.map { c -> c to months.sumOf { it.spent(setOf(c.category)) } }.filter { it.second > 0 }.sortedByDescending { it.second } }
        val chosen = remember(saved, used) { saved intersect used.map { it.first.category }.toSet() }
        val month = months[picked.coerceIn(months.indices)]

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(names.describe(chosen, used.map { it.first.category }), chosen.isNotEmpty(), opens = true) { picking = true }
            // Quick picks for one or two. A longer selection reads better as the one name above.
            if (chosen.size <= QUICK) used.take(QUICK).forEach { (c, _) ->
                Chip(c.label, c.category in chosen, categoryIcon(c.icon)) { vm.trendCategories.value = if (c.category in chosen) chosen - c.category else chosen + c.category }
            }
        }
        if (picking) TickSheet(
            "Categories", categoryTicks(used.map { it.first }) { c -> month.spent(setOf(c)) }, chosen,
            { vm.trendCategories.value = it }, { picking = false },
        )

        val average = Trends.average(months, chosen)
        Panel(gap = 2.dp) {
            val note = when {
                month.period == ui.current -> " so far"
                !month.complete -> ", from the first message Wally has"
                else -> ""
            }
            Note(month.period.label + note)
            Text(rs(month.spent(chosen)), style = MaterialTheme.typography.headlineLarge)
            average?.let { a ->
                val diff = month.spent(chosen) - a
                Note("Average ${rs(a)} a month" + if (month.complete && a > 0 && kotlin.math.abs(diff) * 100 >= a) ", this is ${kotlin.math.abs(diff) * 100 / a}% ${if (diff > 0) "more" else "less"}" else "")
            }
            MonthChart(months, months.map { it.spent(chosen).coerceAtLeast(0) }, average, months.indexOf(month)) { picked = it }
        }

        if (chosen.size > 1) Section("Categories in ${month.period.label}") {
            val list = chosen.map { it to month.spent(setOf(it)) }.sortedByDescending { it.second }
            Panel(padding = RowsPadding, gap = 0.dp) {
                list.forEachIndexed { i, (c, minor) ->
                    BarRow(names.label(c), minor, list.first().second, i == 0, categoryIcon(names.info(c).icon)) { onOpen(Filter(categories = setOf(c), period = month.period)) }
                }
            }
        }

        val comparison = remember(ui.txns, months, month) { Trends.compare(ui.txns, months, month, zone, ui.prefs.countCash) }
        Section("What changed") {
            if (comparison == null) Note(if (month.period == ui.current) "You'll see this when the month is over." else "There's no full month before this one to compare with.")
            else {
                val changes = comparison.changes.filter { chosen.covers(it.category) }.take(6)
                val against = if (comparison.months == 1) "Compared with the month before" else "Compared with your average over the ${comparison.months} months before"
                Note(if (changes.isEmpty()) "$against, nothing changed much." else against)
                if (changes.isNotEmpty()) Panel(padding = RowsPadding, gap = 0.dp) {
                    changes.forEach { c -> ChangeRow(c) { onOpen(Filter(categories = setOf(c.category), period = month.period)) } }
                }
            }
        }

        val summary = remember(ui.txns, month, chosen) {
            Spending.summarise(ui.txns.filter { chosen.covers(it.category) }, month.period, LocalDate.now(), zone, ui.prefs.countCash)
        }
        val vendors = summary.byMerchant.filter { it.minor > 0 }.take(8)
        if (vendors.isNotEmpty()) Section(if (ui.prefs.startDay == 1) "Vendors in ${month.period.label}" else "Vendors, ${month.period.label}") {
            Panel(padding = RowsPadding, gap = 0.dp) {
                vendors.forEachIndexed { i, v -> BarRow(v.key, v.minor, vendors.first().minor, i == 0) { onOpen(Filter(query = v.key, categories = chosen, period = month.period)) } }
            }
        }
    }
}

/** The category and how much it moved on one line, the reason below it. */
@Composable
private fun ChangeRow(c: Change, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp),
) {
    val info = LocalCategories.current.info(c.category)
    val up = c.diff > 0
    Ic(categoryIcon(info.icon), tint = muted)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Text(info.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Ic(if (up) R.drawable.ic_up_arrow else R.drawable.ic_down_arrow, if (up) "Up" else "Down", tint = muted, size = 18.dp)
            Text(rs(kotlin.math.abs(c.diff)), style = MaterialTheme.typography.bodyLarge)
        }
        Note("${rs(c.before)} to ${rs(c.minor)}")
        c.vendor?.let { Note("Mostly $it") }
    }
}

@Composable
private fun MonthChart(months: List<TrendMonth>, values: List<Long>, average: Long?, picked: Int, onPick: (Int) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val bar = barColor
    val line = MaterialTheme.colorScheme.outlineVariant
    val quiet = muted
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(
        Modifier.fillMaxWidth().height(184.dp).padding(top = 20.dp)
            .semantics { contentDescription = "Spending per month. " + months.indices.joinToString { "${months[it].period.label}: ${rs(values[it])}" } }
            .pointerInput(months.size) { detectTapGestures { p -> onPick((p.x / size.width * months.size).toInt().coerceIn(months.indices)) } },
    ) {
        val max = maxOf(values.max(), average ?: 0, 1)
        val slot = size.width / months.size
        val w = (slot - 4.dp.toPx()).coerceAtMost(28.dp.toPx())
        val r = CornerRadius(4.dp.toPx())
        values.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val h = (size.height * v / max).coerceAtLeast(2.dp.toPx())
            val at = Rect(Offset(i * slot + (slot - w) / 2, size.height - h), Size(w, h))
            drawPath(Path().apply { addRoundRect(RoundRect(at, topLeft = r, topRight = r)) }, if (i == picked) accent else bar)
        }
        average?.let {
            val y = size.height - size.height * it / max
            drawLine(ink, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        }
        drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        // With many months, name every second one, counting back from the newest. The picked one always has its name.
        val step = if (months.size > 8) 2 else 1
        months.forEachIndexed { i, m ->
            val named = i == picked || ((months.lastIndex - i) % step == 0 && (step == 1 || kotlin.math.abs(i - picked) != 1))
            Text(
                if (named) m.period.shortName else "", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                color = if (i == picked) ink else quiet, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
            )
        }
    }
    Text(if (average != null) "The dashed line is your average. Tap a month to see it." else "Tap a month to see it.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = quiet)
}
