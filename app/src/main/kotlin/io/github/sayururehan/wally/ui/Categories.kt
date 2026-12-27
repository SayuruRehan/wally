@file:OptIn(ExperimentalLayoutApi::class)

package io.github.sayururehan.wally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Categories
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.CategoryInfo

@Composable
fun CategoriesScreen(vm: MainViewModel, ui: UiState, onBack: () -> Unit) {
    val names = ui.categories
    var editing by rememberSaveable { mutableStateOf<Category?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val counts = remember(ui.txns) { ui.txns.groupingBy { it.category }.eachCount() }
    fun count(c: CategoryInfo) = when (val n = counts[c.category] ?: 0) { 0 -> "No payments"; 1 -> "1 payment"; else -> "$n payments" }

    Scaffold(topBar = { BackBar("Categories", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Note("Add your own, such as Rent or Pets. Tap one to rename or hide it.")
                MainButton("Add category") { adding = true }
            }
            Panel(padding = RowsPadding, gap = 0.dp) {
                names.visible.forEach { c -> Item(c.label, count(c), categoryIcon(c.icon), opens = true, onClick = { editing = c.category }) }
            }
            val hidden = names.all.filter { it.hidden }
            if (hidden.isNotEmpty()) Section("Hidden") {
                Panel(padding = RowsPadding, gap = 0.dp) {
                    hidden.forEach { c -> Item(c.label, count(c), categoryIcon(c.icon), opens = true, onClick = { editing = c.category }) }
                }
            }
        }
    }
    if (adding) CategorySheet(null, names, 0, { adding = false }) { label, icon, _ -> vm.saveCategory(null, label, icon, false) }
    editing?.let { c ->
        val info = names.info(c)
        CategorySheet(info, names, counts[c] ?: 0, { editing = null }, onDelete = { vm.deleteCategory(c) }) { label, icon, hidden -> vm.saveCategory(c, label, icon, hidden) }
    }
}

@Composable
private fun CategorySheet(old: CategoryInfo?, names: Categories, payments: Int, onClose: () -> Unit, onDelete: () -> Unit = {}, onSave: (String, String, Boolean) -> Unit) {
    var label by rememberSaveable { mutableStateOf(old?.label.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(old?.icon ?: "tag") }
    var hidden by rememberSaveable { mutableStateOf(old?.hidden ?: false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val problem = names.problem(label, old?.category)
    Sheet(if (old == null) "New category" else old.label, onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(top = 16.dp, bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                label, { label = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp), label = { Text("Name") }, singleLine = true,
                isError = label.isNotEmpty() && problem != null, supportingText = if (label.isNotEmpty() && problem != null) ({ Text(problem) }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (old == null || old.own) {
                Text("Icon", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleSmall)
                FlowRow(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    Categories.icons.forEach { i ->
                        val on = i == icon
                        Surface(
                            { icon = i }, Modifier.size(48.dp).semantics { contentDescription = "Icon: $i"; selected = on }, shape = MaterialTheme.shapes.medium,
                            color = if (on) MaterialTheme.colorScheme.inverseSurface else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (on) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onSecondaryContainer,
                        ) { Row(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) { Ic(categoryIcon(i)) } }
                    }
                }
            }
            if (old != null && !old.fixed) Toggle("Hide", "New payments that would go here go to ${names.label(Category.OTHER)}. Payments already here stay.", hidden, Modifier.padding(horizontal = 8.dp)) { hidden = it }
            Row(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp)) {
                MainButton(if (old == null) "Add" else "Save", Modifier.weight(1f), enabled = problem == null) { onSave(label, icon, hidden); onClose() }
                if (old?.own == true) QuietButton("Delete") { if (payments == 0) { onDelete(); onClose() } else deleting = true }
            }
        }
    }
    if (deleting) AlertDialog(
        { deleting = false }, title = { Text("Delete ${old?.label}?") },
        text = { Text((if (payments == 1) "Its payment moves" else "Its $payments payments move") + " to ${names.label(Category.OTHER)}. To keep them together, hide the category instead.") },
        confirmButton = { LinkButton("Delete") { deleting = false; onDelete(); onClose() } },
        dismissButton = { LinkButton("Keep") { deleting = false } },
    )
}
