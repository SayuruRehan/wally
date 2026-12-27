package io.github.sayururehan.wally.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sayururehan.wally.MainViewModel
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.core.SealedFile
import io.github.sayururehan.wally.data.BackupState
import io.github.sayururehan.wally.dayOf
import java.time.LocalDate

fun backupSummary(b: BackupState) = when {
    b.failed -> "The weekly backup didn't work"
    b.savedAt == 0L -> "Never saved"
    else -> "Last saved " + dayOf(b.savedAt).let { d -> if (d >= LocalDate.now().minusDays(1)) dayLabel(d).lowercase() else dayLabel(d) }
}

/** Where the folder picker starts, because Android refuses the top of the storage and Downloads. */
private val DOCUMENTS = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

/** What the user was about to do when they were asked for a password. */
private enum class Next { NOTHING, SAVE, WEEKLY }

@Composable
fun BackupScreen(vm: MainViewModel, onBack: () -> Unit) {
    val state by vm.backup.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val restoring by vm.restoring.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf<Next?>(null) }
    val today = LocalDate.now()
    val saveLocked = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { it?.let { to -> vm.saveBackup(to, locked = true) } }
    val saveOpen = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { to -> vm.saveBackup(to, locked = false) } }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::openBackup) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { it?.let(vm::setBackupFolder) }

    fun go(next: Next) = when (next) {
        Next.SAVE -> saveLocked.launch("wally-backup-$today.wally")
        Next.WEEKLY -> folder.launch(DOCUMENTS)
        Next.NOTHING -> Unit
    }
    fun start(next: Next) { if (state.hasPassword) go(next) else asking = next }

    Scaffold(topBar = { BackBar("Backup", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Note("One file with everything in Wally, locked with a password only you know. ${backupSummary(state)}.")
                MainButton("Save a backup", Modifier.fillMaxWidth()) { start(Next.SAVE) }
            }
            if (state.failed) ActionCard(R.drawable.ic_warning, "The last weekly backup didn't work", "The folder may have been moved or deleted, or the phone may be full. Choose the folder again.", warnColor)
            Panel(padding = RowsPadding, gap = 0.dp) {
                Toggle("Back up every week", "To a folder you choose. Keeps the last 4.", state.folder != null, icon = R.drawable.ic_calendar) { if (it) start(Next.WEEKLY) else vm.setBackupFolder(null) }
                state.folder?.let { Item("Folder", folderName(it), R.drawable.ic_folder, opens = true, onClick = { folder.launch(DOCUMENTS) }) }
                Item(
                    if (state.hasPassword) "Change password" else "Set a password", if (state.hasPassword) "Backups you already saved keep their old one" else null,
                    R.drawable.ic_key, opens = true, onClick = { asking = Next.NOTHING },
                )
                // Files are matched by content, not by name, as storage apps rename and relabel them.
                Item("Restore a backup", "Replaces what's in Wally now", R.drawable.ic_update, opens = true, onClick = { pick.launch(arrayOf("*/*")) })
            }
            Note("A folder on this phone doesn't help if the phone is lost. Copy a backup to another place now and then, or choose a folder that another app syncs.")
        }
    }

    asking?.let { next ->
        PasswordDialog(
            change = state.hasPassword, busy, onClose = { asking = null },
            onWithout = if (next == Next.SAVE) ({ asking = null; saveOpen.launch("wally-backup-$today.json") }) else null,
        ) { password -> vm.setBackupPassword(password) { asking = null; go(next) } }
    }
    restoring?.let { r ->
        var password by remember { mutableStateOf("") }
        AlertDialog(
            { if (!busy) vm.restoring.value = null },
            title = { Text("Restore this backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Everything in Wally now is replaced by what's in the backup.")
                    if (r.locked) PasswordField("Backup password", password, r.problem) { password = it }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { LinkButton("Restore", enabled = !busy && (!r.locked || password.isNotEmpty())) { vm.restore(password) } },
            dismissButton = { LinkButton("Cancel", enabled = !busy) { vm.restoring.value = null } },
        )
    }
}

/** The end of the folder's path, such as "Documents/Wally". */
private fun folderName(uri: String): String = try {
    DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfterLast(':').ifEmpty { "Phone storage" }
} catch (_: IllegalArgumentException) { "Chosen folder" }

@Composable
private fun PasswordDialog(change: Boolean, busy: Boolean, onClose: () -> Unit, onWithout: (() -> Unit)?, onSet: (String) -> Unit) {
    // Not kept when Android stops the app, so it is never written down anywhere.
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val short = first.length < SealedFile.MIN_PASSWORD
    AlertDialog(
        { if (!busy) onClose() },
        title = { Text(if (change) "Change password" else "Set a backup password") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text("Write it down somewhere safe. Without it, nobody can open your backups, and Wally can't reset it.")
                PasswordField("Password", first, if (first.isNotEmpty() && short) "Use at least ${SealedFile.MIN_PASSWORD} characters" else null) { first = it }
                PasswordField("Same password again", second, if (second.isNotEmpty() && !short && !first.startsWith(second)) "These don't match" else null) { second = it }
                if (onWithout != null) LinkButton("Save without a password", enabled = !busy, onClick = onWithout)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { LinkButton("Continue", enabled = !busy && !short && first == second) { onSet(first) } },
        dismissButton = { LinkButton("Cancel", enabled = !busy, onClick = onClose) },
    )
}

@Composable
private fun PasswordField(label: String, value: String, problem: String?, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = problem != null,
        supportingText = if (problem != null) ({ Text(problem) }) else null,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { LinkButton(if (visible) "Hide" else "Show") { visible = !visible } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
    )
}
