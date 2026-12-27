package io.github.sayururehan.wally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Merchant
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf
import io.github.sayururehan.wally.zone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun Editor(editing: Editing, isMonthly: Boolean, onClose: () -> Unit, onSave: (Txn, Boolean, Boolean?) -> Unit, onDelete: (Txn) -> Unit) {
    val old = editing.txn
    val fromBank = old?.bank != null
    var name by rememberSaveable { mutableStateOf(old?.merchant.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(old?.let { Money.plain(it.amountMinor) }.orEmpty()) }
    val oldRupees = old?.lkrMinor?.let(Money::plain).orEmpty()
    var rupees by rememberSaveable { mutableStateOf(oldRupees) }
    var monthly by rememberSaveable { mutableStateOf(isMonthly) }
    var category by rememberSaveable { mutableStateOf(old?.category ?: Category.FOOD) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var excluded by rememberSaveable { mutableStateOf(old?.excluded ?: false) }
    var forVendor by rememberSaveable {
        // Names like "Online bank transfer" cover many payees, so a choice for one rarely fits the rest.
        mutableStateOf(old == null || !Merchants.isCatchAll(old.merchantKey))
    }
    var at by rememberSaveable { mutableLongStateOf(old?.occurredAt ?: editing.review?.sentAt ?: System.currentTimeMillis()) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    val foreign = old != null && old.currency != "LKR"
    val minor = Money.parse(amount)?.takeIf { it > 0 }
    val rupeeMinor = Money.parse(rupees)?.takeIf { it > 0 }
    val valid = name.isNotBlank() && minor != null && (!foreign || rupees.isBlank() || rupeeMinor != null)
    val vendorChanged = fromBank && (name.trim() != old?.merchant || category != old?.category)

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
            category = category, occurredAt = at, account = null, bank = editing.review?.let { Banks.forSender(it.sender)?.bankName },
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
                navigationIcon = { IconButton(onClose) { Icon(Icons.Filled.Close, "Close") } },
                actions = { if (old != null) IconButton({ deleting = true }) { Icon(Icons.Filled.Delete, "Delete") } },
            )
        },
        bottomBar = {
            Button(::save, Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 20.dp, vertical = 12.dp), enabled = valid) { Text("Save") }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            editing.review?.let { Card(Modifier.fillMaxWidth()) { Text(it.body, Modifier.padding(16.dp)) } }
            OutlinedTextField(
                amount, { amount = it }, Modifier.fillMaxWidth(),
                label = { Text(if (foreign) "Amount in ${old!!.currency}" else "Amount in rupees") }, singleLine = true,
                isError = amount.isNotEmpty() && minor == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            if (foreign) OutlinedTextField(
                rupees, { rupees = it }, Modifier.fillMaxWidth(),
                label = { Text("Amount in rupees") }, supportingText = { Text(
                    if (old!!.lkrEstimated && rupees == oldRupees) "Estimated from that day's exchange rate. Type the amount on your statement to correct it."
                    else "The amount on your bank statement. Leave it empty for an estimate.",
                ) },
                singleLine = true, isError = rupees.isNotEmpty() && rupeeMinor == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Vendor") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            Text("Category", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Category.entries.forEach { c -> FilterChip(category == c, { category = c }, { Text(c.label) }) }
            }
            if (vendorChanged) Toggle("Do this for every ${old!!.merchant} payment", "Past and future ones", forVendor) { forVendor = it }
            OutlinedButton({ pickingDate = true }) {
                Text(dayOf(at).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)))
            }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") })
            if (old?.type == TxnType.PURCHASE) Toggle("Monthly payment", "A subscription or a regular bill", monthly) { monthly = it }
            if (old != null) Toggle("Leave out of my spending", "For example, a transfer to your own account", excluded) { excluded = it }
            if (fromBank) Text(
                old!!.bank + old.account?.let { ", ending $it" }.orEmpty(),
                Modifier.padding(bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (pickingDate) {
        // The picker works in UTC days, so convert there and back without shifting the date.
        val picker = rememberDatePickerState(dayOf(at).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { pickingDate = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { ms ->
                        val day: LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        at = Instant.ofEpochMilli(at).atZone(zone).with(day).toInstant().toEpochMilli()
                    }
                    pickingDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
    if (deleting) AlertDialog(
        { deleting = false },
        title = { Text("Delete this entry?") },
        text = { Text("It can't be undone. The bank's SMS stays in your messages.") },
        confirmButton = { TextButton({ deleting = false; onDelete(old!!) }) { Text("Delete") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Keep") } },
    )
}

@Composable
fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(on, onChange)
}
