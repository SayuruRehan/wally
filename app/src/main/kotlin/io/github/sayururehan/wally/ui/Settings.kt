@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.sayururehan.wally.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.BuildConfig
import io.github.sayururehan.wally.HomeWidget
import io.github.sayururehan.wally.LocalLock
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.UiState
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Support
import io.github.sayururehan.wally.data.Theme
import io.github.sayururehan.wally.update.Release
import io.github.sayururehan.wally.update.Updater
import java.time.LocalDate

private enum class Dialog { THEME, START_DAY, CHARGE, NO_SCREEN_LOCK, LICENCES }

@Composable
fun SettingsScreen(vm: MainViewModel, ui: UiState, smsAllowed: Boolean, onPage: (Page) -> Unit) {
    val context = LocalContext.current
    val prefs = ui.prefs
    val update by vm.update.collectAsStateWithLifecycle()
    val backup by vm.backup.collectAsStateWithLifecycle()
    val canNotify by vm.canNotify.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var showBanks by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { refused = it.values.any { ok -> !ok }; vm.refresh() }
    val lock = LocalLock.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        update?.let { UpdateCard(vm, it) }
        if (!smsAllowed) {
            ActionCard(R.drawable.ic_message, "Wally can't read your SMS", "Nothing is added automatically until you allow it.", warnColor) {
                LinkButton("Allow SMS access") { ask.launch(smsPermissions) }
            }
            if (refused) RestrictedHelp { openAppInfo(context) }
        }
        Section("Spending") {
            Panel(padding = RowsPadding, gap = 0.dp) {
                Item("Budget and limits", ui.plan.limits.size.let { if (it == 0) "Income, saving goal and limits" else if (it == 1) "1 limit" else "$it limits" }, R.drawable.ic_budget, opens = true, onClick = { onPage(Page.BUDGET) })
                Item("Categories", "Add your own, rename or hide", R.drawable.ic_tag, opens = true, onClick = { onPage(Page.CATEGORIES) })
                Item("Your month", "Now ${Period.of(LocalDate.now(), prefs.startDay).label}", R.drawable.ic_calendar, "Day ${prefs.startDay}", onClick = { dialog = Dialog.START_DAY })
                Toggle("Count cash withdrawals", "Turn off if you add your cash spending by hand", prefs.countCash, icon = R.drawable.ic_cash) { vm.setPrefs(prefs.copy(countCash = it)) }
            }
        }
        Section("Look and privacy") {
            Panel(padding = RowsPadding, gap = 0.dp) {
                Item("Theme", icon = R.drawable.ic_theme, value = prefs.theme.label, onClick = { dialog = Dialog.THEME })
                if (HomeWidget.canAdd(context)) Item(
                    "Add a widget", "What's left to spend, on your home screen", R.drawable.ic_home, opens = true, onClick = { HomeWidget.add(context) },
                )
                Toggle("Lock Wally", "Asks for your fingerprint, face or phone PIN, and hides Wally in the recent apps", prefs.lock, icon = R.drawable.ic_lock) { on ->
                    if (on && !lock.available()) dialog = Dialog.NO_SCREEN_LOCK
                    else lock.ask(if (on) "Turn on the lock" else "Turn off the lock") { ok -> if (ok) vm.setPrefs(vm.prefs.value.copy(lock = on)) }
                }
                if (prefs.lock) Toggle("Show amounts on the widget", "Anyone who can see your home screen can read them", prefs.widgetAmounts, icon = R.drawable.ic_home) { vm.setPrefs(prefs.copy(widgetAmounts = it)) }
                Item("Backup", backupSummary(backup), R.drawable.ic_backup, opens = true, onClick = { onPage(Page.BACKUP) })
            }
        }
        Section("Notifications") {
            Panel(padding = RowsPadding, gap = 0.dp) {
                Toggle("Point out unusual payments", "Double charges, price rises and unusually large payments", prefs.paymentAlerts, icon = R.drawable.ic_bell) { vm.setPrefs(prefs.copy(paymentAlerts = it)) }
                Toggle("Remind me of bills", "Up to 2 days before a monthly payment is due", prefs.billReminders, icon = R.drawable.ic_calendar) { vm.setPrefs(prefs.copy(billReminders = it)) }
                Toggle("Monthly summary", "When your month is over", prefs.monthSummary, icon = R.drawable.ic_trends) { vm.setPrefs(prefs.copy(monthSummary = it)) }
                if (!canNotify) Item("Allow notifications", "Android is blocking them, so you only see these on Home", R.drawable.ic_warning, opens = true, onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                })
            }
        }
        Section("Foreign payments") {
            Panel(padding = RowsPadding, gap = 0.dp) {
                Toggle("Estimate in rupees", "Uses the exchange rate on the day of the payment. Only the date is sent, to a public rate service.", prefs.convertForeign, icon = R.drawable.ic_foreign) {
                    vm.setPrefs(prefs.copy(convertForeign = it))
                }
                if (prefs.convertForeign) Item("Added by your bank", "On top of the market rate", R.drawable.ic_bank, percent(prefs.bankCharge) + "%", onClick = { dialog = Dialog.CHARGE })
            }
        }
        Section("Banks") {
            val found = ui.txns.mapNotNull { it.bank }.toSet().map(Banks::shortName).sorted()
            Panel(padding = RowsPadding, gap = 0.dp) {
                Item("Supported banks", if (found.isEmpty()) "No bank messages found yet" else "Found on this phone: ${found.joinToString()}", R.drawable.ic_bank, opens = true, onClick = { showBanks = true })
            }
        }
        Section("About") {
            Panel(padding = RowsPadding, gap = 0.dp) {
                Item("Version ${BuildConfig.VERSION_NAME}", if (update == null) "Tap to check for a newer one" else null, R.drawable.ic_update, onClick = { vm.checkForUpdate(quiet = false) })
                Toggle("Look for updates", "Once a day, when you open Wally. Only asks GitHub for the latest version.", prefs.checkUpdates, icon = R.drawable.ic_repeat) { vm.setPrefs(prefs.copy(checkUpdates = it)) }
                Item("Code on GitHub", "Wally is free and open source", R.drawable.ic_info, opens = true, onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.UPDATE_REPO}")))
                })
                Item("Font and icon licences", icon = R.drawable.ic_bills, opens = true, onClick = { dialog = Dialog.LICENCES })
            }
            Note("Your payments never leave this phone unless you save a backup or share a group.")
        }
    }

    fun close() { dialog = null }
    when (dialog) {
        Dialog.THEME -> AlertDialog(
            ::close, title = { Text("Theme") }, confirmButton = { LinkButton("Done", onClick = ::close) },
            text = { Column { Theme.entries.forEach { t -> Item(t.label, onClick = { vm.setPrefs(prefs.copy(theme = t)) }, trailing = { RadioButton(prefs.theme == t, null) }) } } },
        )
        Dialog.START_DAY -> NumberDialog(
            "Your month", "Starts on day", prefs.startDay.toString(), KeyboardType.Number, ::close,
            read = { s -> s.toIntOrNull()?.takeIf { it in 1..31 } }, hint = { d ->
                if (d == null) "Enter a day from 1 to 31" else "Your current month becomes ${Period.of(LocalDate.now(), d).label}. Use your payday to budget from one salary to the next."
            },
        ) { vm.setPrefs(prefs.copy(startDay = it)) }
        Dialog.CHARGE -> NumberDialog(
            "Added by your bank", "Percent", percent(prefs.bankCharge), KeyboardType.Decimal, ::close,
            read = { s -> s.toDoubleOrNull()?.takeIf { it in 0.0..20.0 } },
            hint = { if (it == null) "Enter a number from 0 to 20" else "Banks charge more than the market rate. Compare one payment with your statement and adjust this." },
        ) { vm.setPrefs(prefs.copy(bankCharge = it)) }
        Dialog.NO_SCREEN_LOCK -> AlertDialog(
            ::close, title = { Text("Your phone has no screen lock") }, text = { Text("Wally uses the phone's own lock. Set a PIN or fingerprint in Android's settings, then turn this on.") },
            confirmButton = { LinkButton("Open settings") { close(); context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } },
            dismissButton = { LinkButton("Not now", onClick = ::close) },
        )
        Dialog.LICENCES -> Sheet("Font and icon licences", ::close) {
            val lines = remember { context.resources.openRawResource(R.raw.licences).use { it.readBytes().decodeToString() }.split("\n\n") }
            LazyColumn(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) { items(lines.size) { Note(lines[it] + "\n") } }
        }
        null -> Unit
    }
    if (showBanks) Sheet("Supported banks", { showBanks = false }) {
        fun names(s: Support) = Banks.all.filter { it.support == s }.joinToString { it.bankName }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 32.dp), Arrangement.spacedBy(16.dp)) {
            for ((title, list, detail) in listOf(
                Triple("Works", names(Support.TESTED), null),
                Triple("Should work, needs more testing", names(Support.EXPECTED), "Check the amounts, and tell us on GitHub if something is wrong."),
                Triple("Can't be read yet", names(Support.REVIEW_ONLY), "Their payments wait on Home for you to add."),
            )) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(list)
                detail?.let { Note(it) }
            }
        }
    }
}

private fun percent(d: Double) = d.toString().removeSuffix(".0")

@Composable
private fun <T : Any> NumberDialog(title: String, label: String, old: String, keyboard: KeyboardType, onClose: () -> Unit, read: (String) -> T?, hint: (T?) -> String, onSave: (T) -> Unit) {
    var text by rememberSaveable { mutableStateOf(old) }
    val value = read(text)
    AlertDialog(
        onClose, title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(label) }, singleLine = true, isError = value == null, supportingText = { Text(hint(value)) },
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            )
        },
        confirmButton = { LinkButton("Save", enabled = value != null) { onSave(value!!); onClose() } },
        dismissButton = { LinkButton("Cancel", onClick = onClose) },
    )
}

@Composable
fun UpdateCard(vm: MainViewModel, release: Release) {
    val context = LocalContext.current
    val status by vm.updateStatus.collectAsStateWithLifecycle()
    // Android asks once for permission to install from this app. Carry on by itself after a yes.
    val allow = rememberLauncherForActivityResult(StartActivityForResult()) { if (vm.canInstall()) vm.install(release) }
    Panel(gap = 12.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Ic(R.drawable.ic_update, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text("Version ${release.version} is ready", style = MaterialTheme.typography.titleSmall)
                if (release.notes.isNotEmpty()) Note(release.notes, maxLines = 8)
            }
        }
        when (val s = status) {
            is Updater.Status.Downloading -> LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth())
            Updater.Status.Installing -> Text("Installing. Wally will close when it's done, and your data stays.")
            else -> {
                if (s is Updater.Status.Failed) Text(s.reason)
                MainButton(if (s is Updater.Status.Failed) "Try again" else "Update", Modifier.fillMaxWidth()) {
                    if (vm.canInstall()) vm.install(release)
                    else allow.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)))
                }
            }
        }
    }
}
