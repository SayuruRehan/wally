@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.SplitBy
import io.github.sayururehan.wally.core.Splits
import io.github.sayururehan.wally.core.Statement.Companion.money
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Group
import io.github.sayururehan.wally.data.Shared
import io.github.sayururehan.wally.data.SplitExpense
import io.github.sayururehan.wally.data.SplitGroup
import io.github.sayururehan.wally.data.SplitPart
import io.github.sayururehan.wally.data.SplitPerson
import io.github.sayururehan.wally.data.Txn
import kotlin.math.abs

/** Frame of a full-screen form: what it's for, a way out that doesn't lose typed text by accident, and Save. */
@Composable
private fun Form(title: String, changed: Boolean, valid: Boolean, onClose: () -> Unit, onDelete: (() -> Unit)?, onSave: () -> Unit, content: @Composable () -> Unit) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    fun close() { if (changed) leaving = true else onClose() }
    BackHandler { close() }
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(title) }, navigationIcon = { IconButton(::close) { Ic(R.drawable.ic_close, "Close") } },
                actions = { if (onDelete != null) IconButton(onDelete) { Ic(R.drawable.ic_delete, "Delete") } },
            )
        },
        bottomBar = {
            MainButton(
                "Save", Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 20.dp, vertical = 12.dp),
                enabled = valid, onClick = onSave,
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), Arrangement.spacedBy(20.dp),
        ) { content() }
    }
    if (leaving) AlertDialog(
        { leaving = false }, title = { Text("Leave without saving?") }, text = { Text("What you typed will be lost.") },
        confirmButton = { LinkButton("Leave") { onClose() } }, dismissButton = { LinkButton("Keep editing") { leaving = false } },
    )
}

@Composable
private fun Part(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, style = MaterialTheme.typography.titleSmall); content() }

/** Names a group and its people. [onSave] gets everyone who stays, new ones without an id. */
@Composable
fun GroupEditor(old: Group?, ui: UiState, onClose: () -> Unit, onDelete: (Group) -> Unit, onSave: (SplitGroup, List<SplitPerson>) -> Unit) {
    val oldMe = old?.me?.name ?: ui.groups.firstOrNull()?.me?.name.orEmpty()
    val oldFriends = old?.people.orEmpty().filter { !it.isMe }.map { it.id to it.name }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var me by rememberSaveable { mutableStateOf(oldMe) }
    var friends by rememberSaveable { mutableStateOf(ArrayList(oldFriends)) }
    var adding by rememberSaveable { mutableStateOf("") }
    var simplify by rememberSaveable { mutableStateOf(old?.info?.simplify ?: true) }

    fun add(n: String) { if (n.isNotBlank()) friends = ArrayList(friends + (0L to n.trim())) }
    // A name left in the box counts too, so nobody is forgotten.
    val all = friends.map { it.first to it.second.trim() } + listOfNotNull(adding.trim().takeIf { it.isNotEmpty() }?.let { 0L to it })
    val names = (all.map { it.second } + me.trim()).map { it.lowercase() }
    val twice = names.filter { it.isNotEmpty() }.let { it.size != it.distinct().size }
    val valid = name.isNotBlank() && me.isNotBlank() && all.isNotEmpty() && all.none { it.second.isEmpty() } && !twice
    val changed = name != old?.name.orEmpty() || me != oldMe || friends != oldFriends || adding.isNotBlank() || simplify != (old?.info?.simplify ?: true)
    val busy = old?.shared.orEmpty().flatMap { it.parts }.filter { it.paidMinor != 0L || it.owedMinor != 0L }.map { it.person }.toSet()
    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)

    Form(if (old == null) "New group" else "Edit group", changed, valid, onClose, old?.let { { onDelete(it) } }, onSave = {
        onSave(
            (old?.info ?: SplitGroup(name = "")).copy(name = name.trim(), simplify = simplify),
            listOf(SplitPerson(old?.me?.id ?: 0, old?.id ?: 0, me.trim(), true)) + all.map { (id, n) -> SplitPerson(id, old?.id ?: 0, n) },
        )
    }) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Group name") }, placeholder = { Note("Such as Ella trip or Flat") }, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = words)
        OutlinedTextField(
            me, { me = it }, Modifier.fillMaxWidth(), label = { Text("Your name") }, supportingText = { Text("What your friends see") }, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = words,
        )
        Part("Friends") {
            friends.forEachIndexed { i, (id, n) ->
                OutlinedTextField(
                    n, { t -> friends = ArrayList(friends).apply { set(i, id to t) } }, Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = words,
                    trailingIcon = if (id in busy) null else ({ IconButton({ friends = ArrayList(friends).apply { removeAt(i) } }) { Ic(R.drawable.ic_close, "Remove $n", tint = muted, size = 20.dp) } }),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    adding, { adding = it }, Modifier.weight(1f), label = { Text("Friend's name") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = words.copy(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add(adding); adding = "" }),
                )
                QuietButton("Add", enabled = adding.isNotBlank()) { add(adding); adding = "" }
            }
            val known = ui.groups.flatMap { it.people }.filter { !it.isMe }.map { it.name }.distinctBy { it.lowercase() }.filter { it.lowercase() !in names }.take(8)
            if (known.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { known.forEach { n -> Chip(n, false, R.drawable.ic_add) { add(n) } } }
            if (twice) Text("Two people have the same name.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            else if (busy.size > 1) Note("Someone who is part of an expense can't be removed.")
        }
        Panel(padding = RowsPadding) { Toggle("As few payments as possible", "Someone may then pay a friend they didn't share an expense with", simplify) { simplify = it } }
    }
}

/**
 * Adds or changes a shared expense. [paidWith] is a payment the user wants to split.
 * [onSave] gets the payment behind it, if there is one.
 */
@Composable
fun SplitEditor(
    ui: UiState, inGroup: Group?, old: Shared?, paidWith: Txn?, onClose: () -> Unit, onNewGroup: () -> Unit, onDelete: (Shared) -> Unit, onSave: (SplitExpense, List<SplitPart>, Long?) -> Unit,
) {
    val was = old?.expense
    val startAmount = (was?.amountMinor ?: paidWith?.lkrMinor)?.let(Money::plain).orEmpty()
    val startTitle = was?.title ?: paidWith?.merchant.orEmpty()
    val startCategory = was?.category ?: paidWith?.category ?: Category.FOOD
    val openedAt by rememberSaveable { mutableLongStateOf(was?.occurredAt ?: paidWith?.occurredAt ?: System.currentTimeMillis()) }
    var groupId by rememberSaveable { mutableStateOf(inGroup?.id) }
    val g = inGroup ?: ui.groups.firstOrNull { it.id == groupId } ?: ui.groups.firstOrNull()
    var amount by rememberSaveable(startAmount) { mutableStateOf(startAmount) }
    var title by rememberSaveable(startTitle) { mutableStateOf(startTitle) }
    var typedCategory by rememberSaveable(startCategory) { mutableStateOf(startCategory) }
    var categoryPicked by rememberSaveable { mutableStateOf(was != null || paidWith != null) }
    var at by rememberSaveable { mutableLongStateOf(openedAt) }
    var touched by rememberSaveable { mutableStateOf(false) }

    // Everything about people starts again if another group is chosen.
    val payers = old?.payers.orEmpty()
    var several by rememberSaveable(g?.id) { mutableStateOf(payers.size > 1) }
    var payer by rememberSaveable(g?.id) { mutableStateOf(payers.firstOrNull()?.person ?: g?.me?.id) }
    var paid by rememberSaveable(g?.id) { mutableStateOf(HashMap(if (payers.size > 1) payers.associate { it.person to Money.plain(it.paidMinor) } else emptyMap<Long, String>())) }
    var by by rememberSaveable { mutableStateOf(was?.method ?: SplitBy.EQUAL) }
    var sharing by rememberSaveable(g?.id) { mutableStateOf(HashSet(if (was?.method == SplitBy.EQUAL) old?.parts.orEmpty().filter { it.weight > 0 }.map { it.person } else g?.people.orEmpty().map { it.id })) }
    var typed by rememberSaveable(g?.id) { mutableStateOf(HashMap(if (was != null && was.method != SplitBy.EQUAL) old?.parts.orEmpty().filter { it.weight > 0 }.associate { it.person to Money.plain(it.weight).removeSuffix(".00") } else emptyMap<Long, String>())) }
    // The payment behind it. Until the user says otherwise, the bank payment that fits best.
    var link by rememberSaveable { mutableStateOf(was?.txnId?.takeIf { !was.ownTxn } ?: paidWith?.id) }
    var linkPicked by rememberSaveable { mutableStateOf(was != null || paidWith != null) }

    val minor = Money.parse(amount)?.takeIf { it > 0 }
    val people = g?.people.orEmpty()
    val paidBy = if (several) Splits.divide(SplitBy.AMOUNTS, minor ?: 0, people.associate { it.id to (Money.parse(paid[it.id].orEmpty()) ?: 0) })
    else Splits.divide(SplitBy.EQUAL, minor ?: 0, mapOf((payer ?: 0) to 1L))
    val weights = people.associate { it.id to if (by == SplitBy.EQUAL) (if (it.id in sharing) 1L else 0L) else Money.parse(typed[it.id].orEmpty()) ?: 0 }
    val division = Splits.divide(by, minor ?: 0, weights)
    val myPaid = paidBy.owed?.get(g?.me?.id)
    val offers = when {
        paidWith != null -> listOf(paidWith)
        else -> {
            val found = ui.candidates(myPaid, at, 7, was?.id, setOf(TxnType.PURCHASE, TxnType.TRANSFER_OUT, TxnType.WITHDRAWAL)).filter { it.id != was?.txnId || was?.ownTxn != true }
            val kept = link?.let { l -> ui.txns.firstOrNull { it.id == l } }
            if (myPaid != null && kept != null && found.none { it.id == kept.id }) listOf(kept) + found else found
        }
    }
    val payment = if (linkPicked) offers.firstOrNull { it.id == link }?.id else offers.firstOrNull { it.bank != null }?.id
    // The payment already has a category, which is a better guess than any.
    val category = offers.firstOrNull { it.id == payment && !categoryPicked }?.category ?: typedCategory
    val valid = g != null && minor != null && title.isNotBlank() && paidBy.owed != null && division.owed != null
    val changed = touched || amount != startAmount || title != startTitle || typedCategory != startCategory || at != openedAt

    Form(if (old == null) "Split an expense" else "Shared expense", changed, valid, onClose, old?.let { { onDelete(it) } }, onSave = {
        val e = (was ?: SplitExpense(groupId = g!!.id, title = "", amountMinor = 0, occurredAt = at, category = category))
            .copy(title = title.trim(), amountMinor = minor!!, occurredAt = at, category = category, method = by)
        val parts = people.map { p -> SplitPart(e.id, p.id, paidBy.owed!![p.id] ?: 0, division.owed!![p.id] ?: 0, weights[p.id] ?: 0) }
        onSave(e, parts.filter { it.paidMinor != 0L || it.owedMinor != 0L || it.weight != 0L }, payment.takeIf { myPaid != null })
    }) {
        if (inGroup == null) Part("Group") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.groups.take(8).forEach { o -> Chip(o.name, o.id == g?.id) { groupId = o.id } }
                Chip("New group", false, R.drawable.ic_add, onClick = onNewGroup)
            }
        }
        OutlinedTextField(
            amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount in rupees") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            textStyle = MaterialTheme.typography.headlineSmall, isError = amount.isNotEmpty() && minor == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            title, { t -> title = t; if (!categoryPicked) Merchants.identify(t, TxnType.PURCHASE).category.let { typedCategory = if (it == Category.OTHER) startCategory else it } },
            Modifier.fillMaxWidth(), label = { Text("What was it for?") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        if (g == null) { Note("Make a group first, with the friends who share this."); return@Form }
        Part("Paid by") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { p -> Chip(g.name(p.id), !several && payer == p.id) { payer = p.id; several = false; touched = true } }
                if (people.size > 1) Chip("Several", several) { several = true; touched = true }
            }
            if (several) {
                people.forEach { p -> AmountField("${g.name(p.id)} paid", paid[p.id].orEmpty(), null, null) { t -> paid = HashMap(paid).apply { put(p.id, t) }; touched = true } }
                Left(paidBy.left, minor != null, SplitBy.AMOUNTS)
            }
        }
        if (myPaid != null && paidWith == null && offers.isNotEmpty()) Part("Which payment was it?") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                offers.forEach { t -> Chip(t.short(), payment == t.id) { link = t.id; linkPicked = true; touched = true } }
                Chip("None of these", payment == null) { link = null; linkPicked = true; touched = true }
            }
            Note("So it isn't counted twice, and only your part counts as your spending.")
        }
        Part("Split") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplitBy.entries.forEach { m -> Chip(m.label, by == m) { if (by != m) { by = m; touched = true; typed = HashMap(if (m == SplitBy.SHARES) people.associate { it.id to "1" } else emptyMap<Long, String>()) } } }
            }
            if (by == SplitBy.EQUAL) Panel(padding = RowsPadding, gap = 0.dp) {
                people.forEach { p ->
                    val on = p.id in sharing
                    Row(
                        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { sharing = HashSet(sharing).apply { if (on) remove(p.id) else add(p.id) }; touched = true }.defaultMinSize(minHeight = 52.dp).padding(horizontal = 16.dp),
                        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                    ) {
                        Checkbox(on, null)
                        Text(g.name(p.id), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        division.owed?.get(p.id)?.let { Text(money(it), style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            } else {
                people.forEach { p ->
                    AmountField(
                        when (by) { SplitBy.PERCENT -> "${g.name(p.id)}, percent"; SplitBy.SHARES -> "${g.name(p.id)}, shares"; else -> "${g.name(p.id)}, rupees" },
                        typed[p.id].orEmpty(), if (by == SplitBy.PERCENT) "%" else null, if (by == SplitBy.AMOUNTS) null else division.owed?.get(p.id),
                    ) { t -> typed = HashMap(typed).apply { put(p.id, t) }; touched = true }
                }
                if (by != SplitBy.SHARES) Left(division.left, minor != null && division.owed == null, by)
            }
        }
        Part("Category") {
            CategoryChips(ui.categories.all.filter { it.category == category || (!it.hidden && it.category != Category.INCOME) }, setOf(category)) { typedCategory = it; categoryPicked = true }
        }
        Part("Date") { DateChips(at, quick = old == null && paidWith == null) { at = it } }
    }
}

/** One person's amount, percentage or shares, with what it comes to. */
@Composable
private fun AmountField(label: String, text: String, unit: String?, minor: Long?, onChange: (String) -> Unit) = Row(
    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    OutlinedTextField(
        text, onChange, Modifier.weight(1f), label = { Text(label) }, suffix = unit?.let { { Text(it) } }, singleLine = true, shape = MaterialTheme.shapes.medium,
        isError = text.isNotEmpty() && Money.parse(text) == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
    )
    if (minor != null) Text(money(minor), style = MaterialTheme.typography.bodyLarge)
}

/** What is still to be divided before the numbers add up. */
@Composable
private fun Left(left: Long, show: Boolean, by: SplitBy) {
    if (!show || left == 0L) return
    val much = if (by == SplitBy.PERCENT) Money.plain(abs(left)).removeSuffix(".00") + "%" else money(abs(left))
    Text(if (left > 0) "$much left to divide" else "$much too much", color = warnColor, style = MaterialTheme.typography.bodyMedium)
}
