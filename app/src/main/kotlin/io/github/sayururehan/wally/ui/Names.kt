@file:OptIn(ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.Transfers
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.dayOf

/** Transfers whose message doesn't say who was paid. One tap on a suggestion names one. */
@Composable
fun NamesScreen(vm: MainViewModel, ui: UiState, onBack: () -> Unit) {
    var naming by rememberSaveable { mutableStateOf<Long?>(null) }
    Scaffold(topBar = { BackBar("Who were these for?", onBack) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (ui.unnamed.isEmpty()) item { Empty(R.drawable.ic_done, "All done", "Every transfer has a name.") }
            else item { Note("The bank's message doesn't say who got these transfers. Name them once, and Wally suggests the same names next time.", Modifier.padding(bottom = 4.dp)) }
            items(ui.unnamed, key = { it.id }) { t ->
                Panel(gap = 8.dp) {
                    Text(Money.format(t.amountMinor, t.currency), style = MaterialTheme.typography.titleMedium)
                    val account = t.merchant.takeIf { !Merchants.isCatchAll(t.merchantKey) }
                    Note(listOfNotNull(dayLabel(dayOf(t.occurredAt)), t.bank?.let(Banks::shortName), account?.replaceFirstChar { it.lowercase() }).joinToString())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        remember(ui.txns) { Transfers.suggest(t, ui.txns, max = 3) }.forEach { p -> Chip(p.name, false) { vm.name(listOf(t), p.name, p.category) } }
                        Chip("Add a name", false, R.drawable.ic_edit) { naming = t.id }
                    }
                }
            }
        }
    }
    naming?.let { id -> ui.unnamed.firstOrNull { it.id == id } }?.let { t -> NameSheet(t, ui, { naming = null }) { list, name, c -> vm.name(list, name, c) } }
}

@Composable
private fun NameSheet(t: Txn, ui: UiState, onClose: () -> Unit, onSave: (List<Txn>, String, Category) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(t.category) }
    var picked by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    val twins = ui.unnamed.filter { it.id != t.id && it.amountMinor == t.amountMinor && it.currency == t.currency && Merchants.isCatchAll(it.merchantKey) }
    Sheet("${Money.format(t.amountMinor, t.currency)}, ${dayLabel(dayOf(t.occurredAt))}", onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(top = 16.dp, bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
            Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Paid to") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                val offers = remember(ui.txns, name) { Transfers.suggest(t, ui.txns, name) }.filter { !it.name.equals(name.trim(), true) }
                if (offers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    offers.forEach { p -> Chip(p.name, false) { name = p.name; if (!picked) category = p.category } }
                }
            }
            Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(4.dp)) {
                Text("Category", style = MaterialTheme.typography.titleSmall)
                CategoryChips(ui.categories.all.filter { it.category == category || (!it.hidden && it.category != Category.INCOME) }, setOf(category)) { category = it; picked = true }
            }
            if (twins.isNotEmpty()) Toggle(
                if (twins.size == 1) "Also the other transfer of this amount" else "Also the ${twins.size} other transfers of this amount", "Turn on if they went to the same person", all, Modifier.padding(horizontal = 8.dp),
            ) { all = it }
            MainButton("Save", Modifier.fillMaxWidth().padding(horizontal = 24.dp), enabled = name.isNotBlank()) { onSave(if (all) twins + t else listOf(t), name, category); onClose() }
        }
    }
}
