package io.github.sayururehan.wally.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.Txn

enum class Tab(val label: String, private val vector: ImageVector?) {
    HOME("Home", Icons.Filled.Home),
    TRANSACTIONS("Transactions", Icons.AutoMirrored.Filled.List),
    TRENDS("Trends", null),
    SETTINGS("Settings", Icons.Filled.Settings);

    val icon: ImageVector @Composable get() = vector ?: ImageVector.vectorResource(R.drawable.ic_trends)
}

/** What the editor is open for: an existing entry, a message from Review, or something new. */
data class Editing(val txn: Txn? = null, val review: Review? = null)

@Composable
fun App(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val smsAllowed by vm.smsAllowed.collectAsStateWithLifecycle()
    val skipped by vm.skippedSms.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var showBudget by rememberSaveable { mutableStateOf(false) }
    var showMonthly by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(notice) {
        notice?.let { vm.notice.value = null; snackbar.showSnackbar(it) }
    }

    if (!smsAllowed && !skipped) {
        Surface(Modifier.fillMaxSize()) { Welcome(vm) }
        return
    }
    val ui = state
    if (ui == null) {
        Surface(Modifier.fillMaxSize()) {}
        return
    }

    editing?.let { e ->
        BackHandler { editing = null }
        Editor(
            e,
            isMonthly = ui.monthly.any { it.merchantKey == e.txn?.merchantKey },
            onClose = { editing = null },
            onSave = { t, forVendor, monthly -> vm.save(t, forVendor, monthly, e.review); editing = null },
            onDelete = { vm.delete(it); editing = null },
        )
        return
    }
    if (reviewing) {
        BackHandler { reviewing = false }
        ReviewScreen(ui.reviews, onBack = { reviewing = false }, onAdd = { editing = Editing(review = it) }, onDismiss = vm::dismiss)
        return
    }
    if (showMonthly) {
        BackHandler { showMonthly = false }
        MonthlyScreen(ui.monthly, onBack = { showMonthly = false }, onAdd = vm::addMonthly, onRemove = vm::removeMonthly)
        return
    }
    if (showBudget) {
        BackHandler { showBudget = false }
        BudgetScreen(vm, ui, onBack = { showBudget = false })
        return
    }
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }

    fun open(t: Tab, f: Filter = Filter()) { vm.filter.value = f; tab = t }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { if (tab != t) open(t) },
                        icon = { Icon(t.icon, null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.TRANSACTIONS) ExtendedFloatingActionButton(
                onClick = { editing = Editing() },
                icon = { Icon(Icons.Filled.Add, "Add expense") },
                text = { Text("Add expense") },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                Tab.HOME -> HomeScreen(vm, ui, onReview = { reviewing = true }, onMonthly = { showMonthly = true }, onBudget = { showBudget = true }, onOpen = { open(Tab.TRANSACTIONS, it) }, onEdit = { editing = Editing(txn = it) })
                Tab.TRANSACTIONS -> TransactionsScreen(vm, ui, onEdit = { editing = Editing(txn = it) })
                Tab.TRENDS -> TrendsScreen(ui, onOpen = { open(Tab.TRANSACTIONS, it) })
                Tab.SETTINGS -> SettingsScreen(vm, ui.prefs, ui.txns.mapNotNull { it.bank }.toSet(), smsAllowed)
            }
        }
    }
}
