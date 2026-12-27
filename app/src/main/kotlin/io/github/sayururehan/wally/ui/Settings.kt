package io.github.sayururehan.wally.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Support
import io.github.sayururehan.wally.data.Prefs
import io.github.sayururehan.wally.update.Release
import io.github.sayururehan.wally.update.Updater
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, prefs: Prefs, banks: Set<String>, smsAllowed: Boolean) {
    val context = LocalContext.current
    val update by vm.update.collectAsStateWithLifecycle()
    var refused by rememberSaveable { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<Uri?>(null) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { refused = it.values.any { ok -> !ok }; vm.refresh() }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let(vm::export) }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { restoring = it }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Section("Your month") {
            var day by rememberSaveable { mutableStateOf(prefs.startDay.toString()) }
            fun valid(s: String) = s.toIntOrNull()?.takeIf { it in 1..31 }
            OutlinedTextField(
                day, { day = it; valid(it)?.let { v -> vm.setPrefs(prefs.copy(startDay = v)) } }, Modifier.fillMaxWidth(),
                label = { Text("Starts on day") }, singleLine = true, isError = valid(day) == null,
                supportingText = {
                    Text(valid(day)?.let { "Your current month is ${Period.of(LocalDate.now(), it).label}. Use your payday to budget from one salary to the next." } ?: "Enter a day from 1 to 31")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Section("Bank messages") {
            if (smsAllowed) BankList(banks)
            else {
                Text("Wally can't read your SMS, so nothing is added automatically.", color = muted)
                if (refused) RestrictedHelp { openAppInfo(context) }
                Button({ ask.launch(smsPermissions) }) { Text("Allow SMS access") }
            }
            Toggle("Count cash withdrawals", "Turn off if you add your cash spending by hand", prefs.countCash) {
                vm.setPrefs(prefs.copy(countCash = it))
            }
        }
        Section("Notifications") {
            Toggle("Point out unusual payments", "Double charges, price rises and unusually large payments", prefs.paymentAlerts) {
                vm.setPrefs(prefs.copy(paymentAlerts = it))
            }
            val canNotify by vm.canNotify.collectAsStateWithLifecycle()
            if (!canNotify) {
                Text("Android isn't letting Wally show notifications, so you'll only see these on Home.", color = muted)
                OutlinedButton({
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Allow notifications") }
            }
        }
        Section("Foreign payments") {
            Toggle("Estimate in rupees", "Uses the exchange rate on the day of the payment. Only the date is sent, to a public rate service.", prefs.convertForeign) {
                vm.setPrefs(prefs.copy(convertForeign = it))
            }
            if (prefs.convertForeign) {
                var charge by rememberSaveable { mutableStateOf(prefs.bankCharge.toString().removeSuffix(".0")) }
                fun valid(s: String) = s.toDoubleOrNull()?.takeIf { it in 0.0..20.0 }
                OutlinedTextField(
                    charge, { charge = it; valid(it)?.let { v -> vm.setPrefs(prefs.copy(bankCharge = v)) } }, Modifier.fillMaxWidth(),
                    label = { Text("Added by your bank, in percent") }, singleLine = true, isError = valid(charge) == null,
                    supportingText = { Text("Banks charge more than the market rate. Compare one payment with your statement and adjust this.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        }
        Section("Backup") {
            Text("Saves everything to one file. It isn't encrypted, so keep it somewhere private.", color = muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ save.launch("wally-backup-${LocalDate.now()}.json") }) { Text("Save backup") }
                OutlinedButton({ pick.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Restore backup") }
            }
        }
        Section("Updates") {
            Text("You have version ${BuildConfig.VERSION_NAME}.", color = muted)
            Toggle("Look for updates", "Once a day, when you open Wally. Only asks GitHub for the latest version.", prefs.checkUpdates) {
                vm.setPrefs(prefs.copy(checkUpdates = it))
            }
            update?.let { UpdateCard(vm, it) } ?: OutlinedButton({ vm.checkForUpdate(quiet = false) }) { Text("Check now") }
        }
        Section("About") {
            Text("Wally is free and open source. Your transactions never leave this phone unless you save a backup.", color = muted)
            TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.UPDATE_REPO}"))) }) {
                Text("See the code on GitHub")
            }
        }
    }

    restoring?.let { file ->
        AlertDialog(
            { restoring = null },
            title = { Text("Replace what's in Wally?") },
            text = { Text("Everything in Wally now will be replaced by the backup.") },
            confirmButton = { TextButton({ restoring = null; vm.restore(file) }) { Text("Replace") } },
            dismissButton = { TextButton({ restoring = null }) { Text("Cancel") } },
        )
    }
}

/** [found] holds the banks that have sent at least one message Wally could read. */
@Composable
private fun BankList(found: Set<String>) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var open by rememberSaveable { mutableStateOf(false) }
    Text(if (found.isEmpty()) "No bank messages found yet." else "Found on this phone: ${found.map(Banks::shortName).sorted().joinToString()}.", color = muted)
    if (!open) TextButton({ open = true }) { Text("See all supported banks") }
    else {
        fun names(s: Support) = Banks.all.filter { it.support == s }.joinToString { it.bankName }
        Text("Reads messages from ${names(Support.TESTED)}.", color = muted)
        Text("Should read, but needs more testing: ${names(Support.EXPECTED)}. Check the amounts, and tell us on GitHub if something is wrong.", color = muted)
        Text("Can't read yet: ${names(Support.REVIEW_ONLY)}. Their payments wait on Home for you to add.", color = muted)
    }
}

@Composable
fun UpdateCard(vm: MainViewModel, release: Release) {
    val context = LocalContext.current
    val status by vm.updateStatus.collectAsStateWithLifecycle()
    // Android asks once for permission to install from this app. Carry on by itself after a yes.
    val allow = rememberLauncherForActivityResult(StartActivityForResult()) { if (vm.canInstall()) vm.install(release) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
    ) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Version ${release.version} is ready", style = MaterialTheme.typography.titleMedium)
            if (release.notes.isNotEmpty()) Text(release.notes, maxLines = 8)
            when (val s = status) {
                is Updater.Status.Downloading -> LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth())
                Updater.Status.Installing -> Text("Installing. Wally will close when it's done, and your data stays.")
                else -> {
                    if (s is Updater.Status.Failed) Text(s.reason)
                    Button({
                        if (vm.canInstall()) vm.install(release)
                        else allow.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)))
                    }) { Text(if (s is Updater.Status.Failed) "Try again" else "Update") }
                }
            }
        }
    }
}
