package io.github.sayururehan.wally.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.CardBill
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.MonthSummary
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private const val TOP = 5

@Composable
fun HomeScreen(vm: MainViewModel, ui: UiState, onPage: (Page) -> Unit, onSummary: (Period) -> Unit, onOpen: (Filter) -> Unit, onEdit: (Txn) -> Unit) {
    val s = ui.summary
    val importing by vm.importing.collectAsStateWithLifecycle()
    Column(
        // The space at the end keeps the last row clear of the add button.
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        MonthBar(s.period, ui.first, ui.current, vm::show)
        val running = ui.budget?.takeIf { !it.finished }
        if (running != null) LeftToSpend(running, comparison(s, "Spent ")) { onPage(Page.BUDGET) }
        else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Spent", style = MaterialTheme.typography.bodyLarge, color = muted)
            Text(rs(s.spentMinor), style = MaterialTheme.typography.displayMedium, maxLines = 1)
            comparison(s)?.let { Note(it) }
            if (ui.budget != null) Note(savedText(ui.budget))
            else if (s.moneyInMinor > 0) Note("${rs(s.moneyInMinor)} came in")
            if (s.period != ui.current && s.spentMinor > 0) QuietButton("See the summary", Modifier.padding(top = 8.dp)) { onSummary(s.period) }
        }
        if (importing) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Reading your past bank messages…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        ToCheck(vm, ui, onPage, onSummary, onOpen, onEdit)
        if (ui.budget == null && ui.txns.isNotEmpty()) BudgetInvite { onPage(Page.BUDGET) }
        if (ui.txns.isEmpty()) Empty(
            R.drawable.ic_list, "No payments yet",
            "Your next card payment shows up as soon as the bank's SMS arrives. Tap + to add cash spending.",
        )
        if (ui.limits.isNotEmpty()) Section("Limits", action = { LinkButton("Edit") { onPage(Page.BUDGET) } }) {
            Panel(padding = RowsPadding, gap = 0.dp) { ui.limits.forEach { l -> LimitRow(l) { onOpen(Filter(categories = setOf(l.category), period = s.period)) } } }
        }
        if (s.byCategory.isEmpty()) {
            if (ui.txns.isNotEmpty()) Text("No spending in ${s.period.label}.", style = MaterialTheme.typography.bodyLarge, color = muted)
        } else {
            var allCategories by rememberSaveable { mutableStateOf(false) }
            val categories = s.byCategory.filter { it.minor > 0 }
            if (categories.isNotEmpty()) Section("Categories", action = {
                if (categories.size > TOP + 1) LinkButton(if (allCategories) "Show fewer" else "Show all ${categories.size}") { allCategories = !allCategories }
            }) {
                Panel(padding = RowsPadding, gap = 0.dp) {
                    val names = LocalCategories.current
                    categories.take(if (allCategories || categories.size <= TOP + 1) categories.size else TOP).forEachIndexed { i, c ->
                        BarRow(names.label(c.key), c.minor, categories.first().minor, i == 0, categoryIcon(names.info(c.key).icon)) { onOpen(Filter(categories = setOf(c.key), period = s.period)) }
                    }
                }
            }
            Section("Day by day") { DayChart(s) }
            val top = s.byMerchant.filter { it.minor > 0 }.take(6)
            if (top.isNotEmpty()) Section("Top vendors") {
                Panel(padding = RowsPadding, gap = 0.dp) {
                    top.forEachIndexed { i, v -> BarRow(v.key, v.minor, top.first().minor, i == 0) { onOpen(Filter(query = v.key, period = s.period)) } }
                }
            }
        }
        if (ui.txns.isNotEmpty()) MonthlySummary(ui.monthly) { onPage(Page.MONTHLY) }
    }
}

/** Everything that waits for the user, most pressing first. Shows two at a time so the figures stay in view. */
@Composable
private fun ToCheck(vm: MainViewModel, ui: UiState, onPage: (Page) -> Unit, onSummary: (Period) -> Unit, onOpen: (Filter) -> Unit, onEdit: (Txn) -> Unit) {
    val update by vm.update.collectAsStateWithLifecycle()
    val backup by vm.backup.collectAsStateWithLifecycle()
    val canNotify by vm.canNotify.collectAsStateWithLifecycle()
    val skippedNotifications by vm.skippedNotifications.collectAsStateWithLifecycle()
    var all by rememberSaveable { mutableStateOf(false) }
    val warn = warnColor
    val s = ui.summary

    val cards = buildList<@Composable () -> Unit> {
        update?.let { add { UpdateCard(vm, it) } }
        ui.news?.let { p ->
            add { ActionCard(R.drawable.ic_trends, "Your summary for ${p.label}", "See what you spent, what changed and your biggest payments.") {
                LinkButton("Not now") { vm.sawSummary(p) }
                LinkButton("See it") { onSummary(p) }
            } }
        }
        if (backup.failed) add {
            ActionCard(R.drawable.ic_backup, "The weekly backup didn't work", "Wally couldn't save to the folder you chose. Tap to check it.", warn, onClick = { onPage(Page.BACKUP) })
        }
        ui.alerts.forEach { a ->
            add {
                ActionCard(R.drawable.ic_warning, a.title, a.detail, warn) {
                    LinkButton("It's fine") { vm.dismiss(a) }
                    LinkButton("Open payment") { onEdit(a.txn as Txn) }
                }
            }
        }
        ui.cardBills.forEach { b -> add { CardBillCard(b, onLeaveOut = { vm.answer(b, true) }, onKeep = { vm.answer(b, false) }) } }
        if (ui.reviews.isNotEmpty()) add {
            ActionCard(
                R.drawable.ic_message, if (ui.reviews.size == 1) "1 bank message needs a look" else "${ui.reviews.size} bank messages need a look",
                "Not in your total yet, because Wally couldn't read the wording.", warn, onClick = { onPage(Page.REVIEW) },
            )
        }
        val nameless = ui.unnamed.count { it.occurredAt > ui.seen.namesUpTo }
        if (nameless > 0) add {
            ActionCard(
                R.drawable.ic_transfers, if (nameless == 1) "Who was a transfer of ${rs(ui.unnamed.first().amountMinor)} for?" else "Who were $nameless transfers for?",
                "The bank's message doesn't say. With a name, you can see where the money went.",
            ) {
                LinkButton("Not now", onClick = vm::skipNames)
                LinkButton(if (nameless == 1) "Name it" else "Name them") { onPage(Page.NAMES) }
            }
        }
        if (s.missingLkr > 0) add {
            ActionCard(
                R.drawable.ic_foreign, if (s.missingLkr == 1) "1 foreign payment has no rupee amount" else "${s.missingLkr} foreign payments have no rupee amount",
                if (ui.prefs.convertForeign) "Not in your total yet. Wally tries the exchange rate again when you're online." else "Add the rupee amount to include it in your total.",
                warn, onClick = { onOpen(Filter(period = s.period, needsRupees = true)) },
            )
        }
        // Asked once, and only when there is something to notify about.
        if (!canNotify && !skippedNotifications && ui.txns.isNotEmpty() && (ui.prefs.paymentAlerts || ui.prefs.billReminders)) add {
            val ask = rememberLauncherForActivityResult(RequestPermission()) { vm.skipNotifications(); vm.refresh() }
            ActionCard(R.drawable.ic_bell, "Hear about bills and unusual payments", "Get a notification before a bill is due, and for a double charge, a price rise or a large payment.") {
                LinkButton("Not now", onClick = vm::skipNotifications)
                LinkButton("Allow") { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
    }
    if (cards.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val few = 2
        cards.take(if (all) cards.size else few).forEach { it() }
        if (cards.size > few) LinkButton(if (all) "Show fewer" else "Show ${cards.size - few} more to check") { all = !all }
    }
}

@Composable
private fun CardBillCard(b: CardBill<Txn>, onLeaveOut: () -> Unit, onKeep: () -> Unit) {
    val one = b.payments.singleOrNull()
    val title = when {
        one != null && Merchants.isCatchAll(b.merchantKey) -> "Was this transfer a card bill?"
        else -> "Is ${b.name} a credit card bill?"
    }
    val what = if (one != null) "${rs(b.totalMinor)} on ${dayOf(one.occurredAt).format(shortDay)}" else "${b.payments.size} payments, ${rs(b.totalMinor)} in total"
    ActionCard(R.drawable.ic_card, title, "$what. If Wally already lists what you buy with that card, leave the bill out so the money isn't counted twice.") {
        LinkButton("Keep counting it", onClick = onKeep)
        LinkButton("Leave it out", onClick = onLeaveOut)
    }
}

/** [start] is for where the figure above isn't the amount spent. */
private fun comparison(s: MonthSummary, start: String = ""): String? {
    val before = s.previousMinor ?: return null
    val calendar = s.period.startDay == 1
    val last = if (calendar) s.period.previous().month.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)) else "the month before"
    val period = if (LocalDate.now() in s.period) "at this point in $last" else "in $last"
    val diff = s.spentMinor - before
    return when {
        diff > 0 -> "$start${rs(diff)} more than $period"
        diff < 0 -> "$start${rs(-diff)} less than $period"
        else -> if (start.isEmpty()) "Same as $period" else "${start}the same as $period"
    }
}

/** The month on screen. Tap its name to jump to any other. */
@Composable
private fun MonthBar(shown: Period, first: Period, current: Period, onPick: (Period) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Choose a month") { picking = true }.heightIn(min = 48.dp).padding(end = 8.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Text(shown.label, style = MaterialTheme.typography.titleLarge)
            Ic(R.drawable.ic_down, tint = muted, size = 20.dp)
        }
        Row(Modifier.weight(1f), Arrangement.End) {
            IconButton({ onPick(shown.previous()) }, enabled = shown.month > first.month) { Ic(R.drawable.ic_left, "Previous month") }
            IconButton({ onPick(shown.next()) }, enabled = shown.month < current.month) { Ic(R.drawable.ic_right, "Next month") }
        }
    }
    if (picking) MonthSheet(first, current, shown, anyTime = false, { picking = false }) { it?.let(onPick) }
}

/** With [anyTime], the first choice is no month at all, passed on as null. */
@Composable
fun MonthSheet(first: Period, current: Period, shown: Period?, anyTime: Boolean, onClose: () -> Unit, onPick: (Period?) -> Unit) = Sheet("Month", onClose) {
    val months = remember(first, current) { generateSequence(current) { it.previous() }.takeWhile { it.month >= first.month }.toList() }
    LazyColumn(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
        items((if (anyTime) listOf(null) else emptyList<Period?>()) + months) { p ->
            Item(p?.label ?: "All time", onClick = { onPick(p); onClose() }, trailing = { RadioButton(p == shown, null) })
        }
    }
}

@Composable
private fun DayChart(s: MonthSummary) = Panel(gap = 4.dp) {
    val days = s.byDay
    val peak = days.indices.maxBy { days[it] }
    var picked by remember(s.period) { mutableStateOf<Int?>(null) }
    val shown = picked ?: peak
    val accent = MaterialTheme.colorScheme.primary
    val bar = barColor
    val line = MaterialTheme.colorScheme.outlineVariant
    Text(rs(days[shown]), style = MaterialTheme.typography.headlineSmall)
    Note((if (picked == null) "Your biggest day, " else "") + s.period.start.plusDays(shown.toLong()).format(shortDay))
    Canvas(
        Modifier.fillMaxWidth().height(128.dp).padding(top = 16.dp)
            .semantics { contentDescription = "Spending per day. Biggest day ${s.period.start.plusDays(peak.toLong()).format(shortDay)}, ${rs(days[peak])}. Tap a day to see its total." }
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
            drawPath(Path().apply { addRoundRect(RoundRect(at, topLeft = r, topRight = r)) }, if (i == shown) accent else bar)
        }
        drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
        listOf(0, days.size / 2, days.size - 1).map { s.period.start.plusDays(it.toLong()) }.forEach {
            Text(if (s.period.startDay == 1) "${it.dayOfMonth}" else it.format(shortDay), style = MaterialTheme.typography.labelMedium, color = muted)
        }
    }
}
