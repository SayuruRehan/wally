@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Merchant
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.Transfers
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import io.github.sayururehan.wally.zone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Edits [old], turns [review] into an entry, or with neither adds a new one. */
@Composable
fun Editor(old: Txn?, review: Review?, ui: UiState, onClose: () -> Unit, onSave: (Txn, Boolean, Boolean?) -> Unit, onDelete: (Txn) -> Unit) {
    val names = ui.categories
    val fromBank = old?.bank != null
    val isMonthly = old != null && ui.monthly.any { it.merchantKey == Transfers.payeeKey(old) }
    val firstCategory = old?.category ?: Category.FOOD
    val oldRupees = old?.lkrMinor?.let(Money::plain).orEmpty()
    val oldAmount = old?.let { Money.plain(it.amountMinor) }.orEmpty()
    val openedAt by rememberSaveable { mutableLongStateOf(old?.occurredAt ?: review?.sentAt ?: System.currentTimeMillis()) }
    var name by rememberSaveable { mutableStateOf(old?.merchant.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(oldAmount) }
    var rupees by rememberSaveable { mutableStateOf(oldRupees) }
    var monthly by rememberSaveable { mutableStateOf(isMonthly) }
    var category by rememberSaveable { mutableStateOf(firstCategory) }
    var categoryPicked by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var excluded by rememberSaveable { mutableStateOf(old?.excluded ?: false) }
    var forVendor by rememberSaveable {
        // Names like "Online bank transfer" cover many payees, so a choice for one rarely fits the rest.
        mutableStateOf(old == null || !Merchants.isCatchAll(old.merchantKey))
    }
    var at by rememberSaveable { mutableLongStateOf(openedAt) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }

    val foreign = old != null && old.currency != "LKR"
    val minor = Money.parse(amount)?.takeIf { it > 0 }
    val rupeeMinor = Money.parse(rupees)?.takeIf { it > 0 }
    val valid = name.isNotBlank() && minor != null && (!foreign || rupees.isBlank() || rupeeMinor != null)
    val vendorChanged = fromBank && (name.trim() != old?.merchant || category != old?.category || excluded != old?.excluded)
    val changed = name != old?.merchant.orEmpty() || amount != oldAmount || rupees != oldRupees || category != firstCategory ||
        note != old?.note.orEmpty() || excluded != (old?.excluded ?: false) || monthly != isMonthly || at != openedAt

    fun close() { if (changed) leaving = true else onClose() }
    BackHandler { close() }

    fun save() {
        val vendor = name.trim()
        val stillEstimated = old?.lkrEstimated == true && rupees == oldRupees
        val lkr = when {
            !foreign -> minor
            stillEstimated && minor != old!!.amountMinor -> null // Worked out again for the new amount.
            else -> rupeeMinor
        }
        val t = (old ?: Txn(
            type = TxnType.PURCHASE, amountMinor = 0, currency = "LKR", lkrMinor = null, merchant = "", merchantKey = "",
            category = category, occurredAt = at, account = null, bank = review?.let { Banks.forSender(it.sender)?.bankName },
        )).copy(
            amountMinor = minor!!, lkrMinor = lkr, lkrEstimated = stillEstimated && lkr != null, merchant = vendor,
            merchantKey = if (fromBank) old!!.merchantKey else Merchant.keyOf(vendor),
            category = category, occurredAt = at, note = note.trim(), excluded = excluded,
        )
        onSave(t, vendorChanged && forVendor, monthly.takeIf { it != isMonthly })
    }

    Scaffold(
        topBar = {
            TopAppBar(
                { Text(if (old == null) "Add expense" else old.type.label) },
                navigationIcon = { IconButton(::close) { Ic(R.drawable.ic_close, "Close") } },
                actions = { if (old != null) IconButton({ onDelete(old) }) { Ic(R.drawable.ic_delete, "Delete") } },
            )
        },
        bottomBar = {
            MainButton(
                "Save", Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 20.dp, vertical = 12.dp),
                enabled = valid, onClick = ::save,
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            review?.let { Panel { Text(it.body) } }
            OutlinedTextField(
                amount, { amount = it }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                label = { Text(if (foreign) "Amount in ${old!!.currency}" else "Amount in rupees") }, singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall, isError = amount.isNotEmpty() && minor == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            )
            if (foreign) OutlinedTextField(
                rupees, { rupees = it }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                label = { Text("Amount in rupees") }, supportingText = { Text(
                    if (old!!.lkrEstimated && rupees == oldRupees) "Estimated from that day's exchange rate. Type the amount on your statement to correct it."
                    else "The amount on your bank statement. Leave it empty for an estimate.",
                ) },
                singleLine = true, isError = rupees.isNotEmpty() && rupeeMinor == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), label = { Text(if (old?.type == TxnType.TRANSFER_OUT) "Paid to" else "Vendor") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                )
                // Places the user has paid before, most often first, so most entries need only an amount and a tap.
                if (old == null) {
                    val known = remember(ui.txns) {
                        ui.txns.filter { it.type == TxnType.PURCHASE && !Merchants.isCatchAll(it.merchantKey) }.groupBy { it.merchant }.entries.sortedByDescending { it.value.size }.map { it.key to it.value.first().category }
                    }
                    val typed = name.trim()
                    val offers = known.filter { it.first.contains(typed, true) && !it.first.equals(typed, true) }.take(if (typed.isEmpty()) 4 else 3)
                    if (offers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        offers.forEach { (vendor, usual) -> Chip(vendor, false) { name = vendor; if (!categoryPicked) category = usual } }
                    }
                }
            }
            if (old != null && Transfers.nameless(old)) {
                // Until the user types, the field holds the bank's stand-in, which says nothing about the payee.
                val offers = remember(ui.txns, name) { Transfers.suggest(old, ui.txns, if (name == old.merchant) "" else name) }.filter { !it.name.equals(name.trim(), true) }
                if (offers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    offers.forEach { p -> Chip(p.name, false) { name = p.name; if (!categoryPicked) category = p.category } }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Category", style = MaterialTheme.typography.titleSmall)
                val offered = names.all.filter { it.category == category || (!it.hidden && (it.category != Category.INCOME || old?.type == TxnType.CREDIT)) }
                CategoryChips(offered, setOf(category)) { category = it; categoryPicked = true }
            }
            if (vendorChanged) Panel(padding = RowsPadding) { Toggle("Do this for every ${old!!.merchant} payment", "Past and future ones", forVendor) { forVendor = it } }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Date", style = MaterialTheme.typography.titleSmall)
                val today = LocalDate.now()
                val day = dayOf(at)
                fun set(d: LocalDate) { at = Instant.ofEpochMilli(at).atZone(zone).with(d).toInstant().toEpochMilli() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (old == null) {
                        Chip("Today", day == today) { set(today) }
                        Chip("Yesterday", day == today.minusDays(1)) { set(today.minusDays(1)) }
                    }
                    val other = old != null || day < today.minusDays(1)
                    Chip(if (other) dayLabel(day) else "Another day", other && old == null, R.drawable.ic_calendar) { pickingDate = true }
                }
            }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, shape = MaterialTheme.shapes.medium)
            if (old != null) Panel(padding = RowsPadding, gap = 0.dp) {
                if (old.type == TxnType.PURCHASE || (old.type == TxnType.TRANSFER_OUT && Transfers.payeeKey(old.copy(merchant = name)) != null)) Toggle("Monthly payment", "A subscription, rent or another regular bill", monthly) { monthly = it }
                Toggle("Leave out of my spending", "Such as a card bill, or money moved to your own account", excluded) { excluded = it }
            }
            if (fromBank) Note(old!!.bank + old.account?.let { ", ending $it" }.orEmpty())
        }
    }

    if (pickingDate) {
        // The picker works in UTC days, so convert there and back without shifting the date.
        val picker = rememberDatePickerState(dayOf(at).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { pickingDate = false },
            confirmButton = {
                LinkButton("OK") {
                    picker.selectedDateMillis?.let { ms ->
                        val day: LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        at = Instant.ofEpochMilli(at).atZone(zone).with(day).toInstant().toEpochMilli()
                    }
                    pickingDate = false
                }
            },
            dismissButton = { LinkButton("Cancel") { pickingDate = false } },
        ) { DatePicker(picker) }
    }
    if (leaving) AlertDialog(
        { leaving = false },
        title = { Text("Leave without saving?") },
        text = { Text("Your changes to this entry will be lost.") },
        confirmButton = { LinkButton("Leave") { onClose() } },
        dismissButton = { LinkButton("Keep editing") { leaving = false } },
    )
}
