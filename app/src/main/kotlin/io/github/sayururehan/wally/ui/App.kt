package io.github.sayururehan.wally.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.Filter
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.Open
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.data.Txn
import java.time.YearMonth

enum class Tab(val label: String, @DrawableRes val icon: Int) {
    HOME("Home", R.drawable.ic_home),
    TRANSACTIONS("Payments", R.drawable.ic_list),
    SPLIT("Split", R.drawable.ic_split),
    TRENDS("Trends", R.drawable.ic_trends),
    SETTINGS("Settings", R.drawable.ic_settings),
}

/** Screens that open on top of the tabs. */
enum class Page { REVIEW, MONTHLY, BUDGET, CATEGORIES, BACKUP, NAMES, SUMMARY }

/** What the editor is open for: an existing entry, a message from Review, or (with neither) something new. */
data class Editing(val txn: Long? = null, val review: Long? = null) : java.io.Serializable

/** What the form for shared expenses is open for. Without a [group] the user picks one there. */
data class Splitting(val group: Long? = null, val expense: Long? = null, val txn: Long? = null) : java.io.Serializable

@Composable
fun App(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val smsAllowed by vm.smsAllowed.collectAsStateWithLifecycle()
    val skipped by vm.skippedSms.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        val answer = snackbar.showSnackbar(n.text, if (n.undo != null) "Undo" else null, duration = if (n.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
        // Cleared only now, because clearing it takes the message off the screen.
        vm.noticeDone(n, undo = answer == SnackbarResult.ActionPerformed)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!smsAllowed && !skipped) { Welcome(vm); return@Surface }
        val ui = state ?: return@Surface
        CompositionLocalProvider(LocalCategories provides ui.categories) {
            Box(Modifier.fillMaxSize()) {
                Screens(vm, ui, smsAllowed)
                val opening by vm.opening.collectAsStateWithLifecycle()
                if (opening == Open.WIDGET && ui.prefs.lock && !ui.prefs.widgetAmounts) AlertDialog(
                    { vm.opening.value = null }, title = { Text("Show amounts on the widget?") },
                    text = { Text("The widget hides them because Wally is locked. If you show them, anyone who can see your home screen can read them. Wally itself stays locked.") },
                    confirmButton = { LinkButton("Show amounts") { vm.opening.value = null; vm.setPrefs(ui.prefs.copy(widgetAmounts = true)) } },
                    dismissButton = { LinkButton("Keep hidden") { vm.opening.value = null } },
                )
                // Above the navigation bar or a Save button.
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 80.dp))
            }
        }
    }
}

@Composable
private fun Screens(vm: MainViewModel, ui: UiState, smsAllowed: Boolean) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var editing by rememberSaveable { mutableStateOf<Editing?>(null) }
    /** The month that [Page.SUMMARY] is about, such as "2026-11". */
    var summaryOf by rememberSaveable { mutableStateOf("") }
    fun openSummary(p: Period) { summaryOf = p.month.toString(); vm.sawSummary(p); page = Page.SUMMARY }

    val opening by vm.opening.collectAsStateWithLifecycle()
    LaunchedEffect(opening) {
        when (opening) {
            // Never takes the place of an entry that the user is still typing.
            Open.ADD -> if (editing == null) editing = Editing()
            Open.SUMMARY -> openSummary(ui.current.previous())
            Open.MONTHLY -> page = Page.MONTHLY
            Open.WIDGET -> if (ui.prefs.lock && !ui.prefs.widgetAmounts) return@LaunchedEffect // Asked in App.
            null -> return@LaunchedEffect
        }
        vm.opening.value = null
    }
    // Keeps scroll positions and half-made choices while another screen is on top.
    val pages = rememberSaveableStateHolder()
    fun close() { page?.let { pages.removeState(it.name) }; page = null }

    /** The group on screen, and the one whose name and people are being changed (0 for a new one). */
    var group by rememberSaveable { mutableStateOf<Long?>(null) }
    var grouping by rememberSaveable { mutableStateOf<Long?>(null) }
    var splitting by rememberSaveable { mutableStateOf<Splitting?>(null) }
    fun edit(t: Txn) {
        val s = ui.sharedBy[t.id]?.expense
        // An entry that Wally added for a shared expense is changed there.
        if (s?.ownTxn == true) splitting = Splitting(s.groupId, s.id) else editing = Editing(txn = t.id)
    }

    grouping?.let { id ->
        val g = ui.groups.firstOrNull { it.id == id }
        if (id != 0L && g == null) { grouping = null; return }
        GroupEditor(
            g, ui, onClose = { grouping = null }, onDelete = { grouping = null; group = null; vm.deleteGroup(it) },
            // A new group opens, unless it was made for an expense that is waiting for it.
            onSave = { info, people -> vm.saveGroup(info, people) { saved -> if (id == 0L && splitting == null) group = saved; grouping = null } },
        )
        return
    }
    splitting?.let { s ->
        val g = s.group?.let { id -> ui.groups.firstOrNull { it.id == id } }
        val shared = s.expense?.let { id -> g?.shared?.firstOrNull { it.expense.id == id } }
        val txn = s.txn?.let { id -> ui.txns.firstOrNull { it.id == id } }
        if ((s.group != null && g == null) || (s.expense != null && shared == null) || (s.txn != null && txn == null)) { splitting = null; return }
        fun done() { pages.removeState("split"); splitting = null }
        pages.SaveableStateProvider("split") {
            SplitEditor(
                ui, g, shared, txn, onClose = ::done, onNewGroup = { grouping = 0 }, onDelete = { done(); vm.deleteShared(it) },
                onSave = { e, parts, payment -> vm.saveShared(e, parts, payment); done() },
            )
        }
        return
    }
    editing?.let { e ->
        val txn = e.txn?.let { id -> ui.txns.firstOrNull { it.id == id } }
        val review = e.review?.let { id -> ui.reviews.firstOrNull { it.id == id } }
        if ((e.txn != null && txn == null) || (e.review != null && review == null)) { editing = null; return }
        Editor(
            txn, review, ui, txn?.let { ui.sharedBy[it.id] },
            onClose = { editing = null },
            onSplit = {
                val s = txn?.let { ui.sharedBy[it.id] }?.expense
                splitting = if (s != null) Splitting(s.groupId, s.id) else Splitting(txn = txn?.id)
            },
            onSave = { t, forVendor, monthly -> vm.save(t, forVendor, monthly, review); editing = null },
            onDelete = { editing = null; vm.delete(listOf(it)) },
        )
        return
    }
    page?.let { p ->
        BackHandler { close() }
        pages.SaveableStateProvider(p.name) {
            when (p) {
                Page.REVIEW -> ReviewScreen(ui.reviews, ::close, onAdd = { editing = Editing(review = it.id) }, onDismiss = vm::dismiss)
                Page.MONTHLY -> MonthlyScreen(ui.monthly, ::close, onAdd = vm::addMonthly, onRemove = vm::removeMonthly)
                Page.BUDGET -> BudgetScreen(vm, ui, ::close)
                Page.CATEGORIES -> CategoriesScreen(vm, ui, ::close)
                Page.BACKUP -> BackupScreen(vm, ::close)
                Page.NAMES -> NamesScreen(vm, ui, ::close)
                Page.SUMMARY -> SummaryScreen(
                    ui, Period(YearMonth.parse(summaryOf), ui.prefs.startDay), ::close,
                    onOpen = { close(); vm.filter.value = it; pages.removeState(Tab.TRANSACTIONS.name); tab = Tab.TRANSACTIONS }, onEdit = ::edit,
                )
            }
        }
        return
    }
    group?.let { id ->
        val g = ui.groups.firstOrNull { it.id == id }
        if (g == null) { group = null; return }
        fun leave() { pages.removeState("group"); group = null }
        BackHandler { leave() }
        pages.SaveableStateProvider("group") {
            GroupScreen(vm, ui, g, ::leave, onEdit = { grouping = id }, onAdd = { splitting = Splitting(id) }, onOpen = { splitting = Splitting(id, it.expense.id) })
        }
        return
    }
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }

    // The add button steps aside while reading down a list, so it doesn't cover amounts.
    var showAdd by remember(tab) { mutableStateOf(true) }
    var selecting by remember(tab) { mutableStateOf(false) }
    val reading = remember(tab) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y < -1f) showAdd = false else if (consumed.y > 1f || available.y > 1f) showAdd = true
                return Offset.Zero
            }
        }
    }

    fun open(f: Filter) { vm.filter.value = f; pages.removeState(Tab.TRANSACTIONS.name); tab = Tab.TRANSACTIONS }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Ic(t.icon) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = muted, unselectedTextColor = muted,
                        ),
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility((tab == Tab.HOME || tab == Tab.TRANSACTIONS) && showAdd && !selecting, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) { FloatingActionButton(
                onClick = { editing = Editing() }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = MaterialTheme.shapes.large,
            ) { Ic(R.drawable.ic_add, "Add expense or money in") } }
        },
    ) { padding ->
        Box(Modifier.padding(padding).nestedScroll(reading)) {
            pages.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.HOME -> HomeScreen(vm, ui, onPage = { page = it }, onSummary = ::openSummary, onOpen = ::open, onEdit = ::edit)
                    Tab.TRANSACTIONS -> TransactionsScreen(vm, ui, onEdit = ::edit, onSelecting = { selecting = it }, onNames = { page = Page.NAMES })
                    Tab.SPLIT -> SplitScreen(ui, onOpen = { group = it.id }, onNew = { grouping = 0 })
                    Tab.TRENDS -> TrendsScreen(vm, ui, onOpen = ::open)
                    Tab.SETTINGS -> SettingsScreen(vm, ui, smsAllowed, onPage = { page = it })
                }
            }
        }
    }
}
