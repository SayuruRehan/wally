@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.BuildConfig
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.Share
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Debt
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.Statement
import io.github.sayururehan.wally.core.Statement.Companion.money
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Group
import io.github.sayururehan.wally.data.Shared
import io.github.sayururehan.wally.data.SplitExpense
import io.github.sayururehan.wally.data.SplitPart
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.launch

/** What to call a balance: above zero the user gets it back. */
private fun standing(minor: Long) = if (minor > 0) "You get back" else if (minor < 0) "You owe" else "Settled up"

@Composable
private fun Owed(minor: Long) = Column(horizontalAlignment = Alignment.End) {
    Note(standing(minor))
    if (minor != 0L) Text(money(abs(minor)), style = MaterialTheme.typography.bodyLarge, color = if (minor > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
}

/** All groups, and where the user stands with everyone. */
@Composable
fun SplitScreen(ui: UiState, onOpen: (Group) -> Unit, onNew: () -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 96.dp),
    verticalArrangement = Arrangement.spacedBy(24.dp),
) {
    Text("Split", style = MaterialTheme.typography.headlineMedium)
    if (ui.groups.isEmpty()) {
        Empty(
            R.drawable.ic_split, "Share costs with friends",
            "Make a group for a trip, a flat or a dinner. Wally works out who pays whom, and you send it to them as a picture or a link. They don't need the app.",
        ) { MainButton("New group", Modifier.padding(top = 8.dp), onClick = onNew) }
        return@Column
    }
    // The same friend can be in several groups.
    val friends = remember(ui.groups) {
        ui.groups.flatMap { g ->
            g.debts.filter { it.from == g.me?.id || it.to == g.me?.id }.map { d -> if (d.to == g.me?.id) Triple(g.name(d.from), d.minor, g.name) else Triple(g.name(d.to), -d.minor, g.name) }
        }.groupBy { it.first.lowercase() }.values.map { l -> Triple(l.first().first, l.sumOf { it.second }, l.map { it.third }.distinct()) }.sortedByDescending { abs(it.second) }
    }
    val (back, owe) = friends.map { it.second }.let { l -> l.filter { it > 0 }.sum() to -l.filter { it < 0 }.sum() }
    Panel(gap = 2.dp) {
        Note(if (back == owe) "With all your friends" else standing(back - owe))
        Text(if (back == owe) "Settled up" else money(abs(back - owe)), style = MaterialTheme.typography.headlineLarge)
        if (back > 0 && owe > 0) Note("Friends owe you ${money(back)}, and you owe ${money(owe)}")
    }
    Section("Groups", action = { LinkButton("New group", onClick = onNew) }) {
        Panel(padding = RowsPadding, gap = 0.dp) {
            ui.groups.forEach { g ->
                Item(
                    g.name, if (g.shared.isEmpty()) "${g.people.size} people, no expenses yet" else "${g.people.size} people, ${rs(g.totalMinor)} in total", R.drawable.ic_split,
                    onClick = { onOpen(g) }, trailing = { Owed(g.mine) },
                )
            }
        }
    }
    if (ui.groups.size > 1 && friends.isNotEmpty()) Section("Friends") {
        Panel(padding = RowsPadding, gap = 0.dp) { friends.forEach { (name, minor, groups) -> Item(name, groups.joinToString(), trailing = { Owed(minor) }) } }
    }
}

@Composable
fun GroupScreen(vm: MainViewModel, ui: UiState, g: Group, onBack: () -> Unit, onEdit: () -> Unit, onAdd: () -> Unit, onOpen: (Shared) -> Unit) {
    var settling by rememberSaveable { mutableStateOf<Int?>(null) }
    var payment by rememberSaveable { mutableStateOf<Long?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var totals by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { IconButton(onBack) { Ic(R.drawable.ic_back, "Back") } },
                actions = { IconButton(onEdit) { Ic(R.drawable.ic_edit, "Edit group") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onAdd, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = MaterialTheme.shapes.large) { Ic(R.drawable.ic_add, "Add shared expense") }
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (g.shared.isEmpty()) item {
                Empty(R.drawable.ic_split, "No expenses yet", "Add what was paid, who paid it and who shares it. ${g.people.filter { !it.isMe }.joinToString(" and ") { it.name }.take(80)} can then get it as a picture or a link.")
            } else item {
                Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp)) {
                    if (g.debts.isEmpty()) Panel { Text("Everyone is settled up", style = MaterialTheme.typography.titleMedium) }
                    else Section("Who pays whom") {
                        Panel(padding = RowsPadding, gap = 0.dp) {
                            g.debts.forEachIndexed { i, d -> Item(pays(g, d), value = money(d.minor), opens = true, onClick = { settling = i }) }
                        }
                        Note("Tap one when it has been paid.")
                    }
                    MainButton("Share with friends", Modifier.fillMaxWidth()) { sharing = true }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Expenses", style = MaterialTheme.typography.titleMedium)
                        LinkButton("Totals") { totals = true }
                    }
                }
            }
            items(g.shared, key = { it.expense.id }) { s -> SharedRow(ui, g, s) { if (s.expense.settlement) payment = s.expense.id else onOpen(s) } }
        }
    }
    settling?.let { i -> g.debts.getOrNull(i)?.let { d -> SettleSheet(vm, ui, g, d) { settling = null } } }
    if (sharing) ShareSheet(vm, g) { sharing = false }
    if (totals) Sheet("Totals", { totals = false }) { Totals(g) }
    payment?.let { id -> g.shared.firstOrNull { it.expense.id == id }?.let { s ->
        Sheet(settled(g, s), { payment = null }) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(16.dp)) {
                Text("${money(s.expense.amountMinor)}, ${dayLabel(dayOf(s.expense.occurredAt))}")
                QuietButton("Delete this payment", Modifier.fillMaxWidth()) { payment = null; vm.deleteShared(s) }
            }
        }
    } }
}

private fun pays(g: Group, d: Debt) = "${g.name(d.from)} ${if (d.from == g.me?.id) "pay" else "pays"} ${if (d.to == g.me?.id) "you" else g.name(d.to)}"
private fun settled(g: Group, s: Shared): String {
    val to = s.parts.firstOrNull { it.owedMinor > 0 }?.person
    return "${g.name(s.payers.firstOrNull()?.person ?: 0)} paid ${if (to == g.me?.id) "you" else g.name(to ?: 0)}"
}

@Composable
private fun SharedRow(ui: UiState, g: Group, s: Shared, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    val e = s.expense
    Ic(if (e.settlement) R.drawable.ic_cash else categoryIcon(LocalCategories.current.info(e.category).icon), tint = muted)
    Column(Modifier.weight(1f)) {
        Text(if (e.settlement) settled(g, s) else e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val day = dayOf(e.occurredAt).format(shortDay)
        Note(if (e.settlement) "Settling up, $day" else "${s.payers.joinToString(" and ") { g.name(it.person) }} paid, $day", maxLines = 1)
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(money(e.amountMinor), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        if (!e.settlement) Note(s.part(g.me)?.owedMinor?.takeIf { it > 0 }?.let { "Your part ${money(it)}" } ?: "Not yours")
    }
}

@Composable
private fun Totals(g: Group) = Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp)) {
    val s = remember(g) { g.statement(LocalDate.now(), "") }
    @Composable fun line(name: String, paid: String, part: String, head: Boolean) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        val style = if (head) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
        val color = if (head) muted else MaterialTheme.colorScheme.onSurface
        Text(name, Modifier.weight(1f), color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(paid, Modifier.width(112.dp), color, style = style, textAlign = TextAlign.End, maxLines = 1)
        Text(part, Modifier.width(112.dp), color, style = style, textAlign = TextAlign.End, maxLines = 1)
    }
    Note("${money(s.totalMinor)} spent together, without payments between you")
    line("", "Paid", "Their part", true)
    g.people.forEachIndexed { i, p -> line(g.name(p.id), money(s.totals[i].paidMinor), money(s.totals[i].owedMinor), false) }
}

/** Payments that could be the one meant: the same amount, near that day, and not taken by another expense. */
internal fun UiState.candidates(amountMinor: Long?, at: Long, days: Int, settledFor: Long? = null, types: Set<TxnType>): List<Txn> =
    if (amountMinor == null) emptyList() else txns.filter {
        it.type in types && !it.excluded && it.lkrMinor == amountMinor && abs(it.occurredAt - at) <= days * 86_400_000L && sharedBy[it.id].let { s -> s == null || s.expense.id == settledFor }
    }.sortedBy { abs(it.occurredAt - at) }.take(3)

internal fun Txn.short() = "$merchant, ${dayOf(occurredAt).format(shortDay)}"

@Composable
private fun SettleSheet(vm: MainViewModel, ui: UiState, g: Group, d: Debt, onClose: () -> Unit) = Sheet(pays(g, d), onClose) {
    val context = LocalContext.current
    var amount by rememberSaveable { mutableStateOf(Money.plain(d.minor)) }
    var at by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var link by rememberSaveable { mutableStateOf<Long?>(null) }
    val minor = Money.parse(amount)?.takeIf { it > 0 }
    val mine = d.from == g.me?.id
    val theirs = d.to == g.me?.id
    val offers = if (mine) ui.candidates(minor, at, 30, types = setOf(TxnType.TRANSFER_OUT)) else if (theirs) ui.candidates(minor, at, 30, types = setOf(TxnType.CREDIT)) else emptyList()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount in rupees") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            isError = minor == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        DateChips(at, quick = true) { at = it }
        if (offers.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Is it one of your payments?", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { offers.forEach { t -> Chip(t.short(), link == t.id) { link = if (link == t.id) null else t.id } } }
            Note(if (mine) "Wally then leaves it out of your spending, because your part of the expenses is already in it." else "Wally then doesn't count it as income.")
        }
        MainButton("Record payment", Modifier.fillMaxWidth(), enabled = minor != null) {
            vm.saveShared(
                SplitExpense(groupId = g.id, title = "Payment", amountMinor = minor!!, occurredAt = at, category = Category.OTHER, settlement = true),
                listOf(SplitPart(0, d.from, minor, 0, 0), SplitPart(0, d.to, 0, minor, 0)), link?.takeIf { l -> offers.any { it.id == l } },
            )
            onClose()
        }
        if (theirs) {
            val friend = g.name(d.from)
            QuietButton("Remind $friend", Modifier.fillMaxWidth()) {
                Share.text(context, "Hi $friend, your part of the expenses for ${g.name} is ${money(d.minor)}." + vm.payNote.trim().let { if (it.isEmpty()) "" else "\n\nYou can pay me here:\n$it" })
            }
        }
    }
}

@Composable
private fun ShareSheet(vm: MainViewModel, g: Group, onClose: () -> Unit) = Sheet("Share ${g.name}", onClose) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by rememberSaveable { mutableStateOf(vm.payNote) }
    fun statement(): Statement { vm.payNote = note.trim(); return g.statement(LocalDate.now(), note.trim()) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            note, { note = it.take(200) }, Modifier.fillMaxWidth().padding(horizontal = 24.dp), label = { Text("How to pay you (optional)") }, shape = MaterialTheme.shapes.medium,
            supportingText = { Text("Such as your bank and account number. Your friends will see it.") },
        )
        Column(Modifier.padding(horizontal = 8.dp)) {
            Item("Picture", "Who pays whom, and every expense", R.drawable.ic_picture, opens = true, onClick = { scope.launch { Share.picture(context, statement()); onClose() } })
            Item("Link", "Opens in any browser. Each friend taps their name to see their part.", R.drawable.ic_link, opens = true, onClick = {
                val s = statement()
                vm.withPage { Share.text(context, "${g.name}: see who pays whom\n${s.link(BuildConfig.SPLIT_PAGE)}") }
                onClose()
            })
            Item("Message", "The same as plain text", R.drawable.ic_message, opens = true, onClick = { Share.text(context, statement().text()); onClose() })
        }
        Note("The link holds the expenses itself, so nothing is stored online. Anyone who gets it can read them.", Modifier.padding(horizontal = 24.dp))
    }
}
