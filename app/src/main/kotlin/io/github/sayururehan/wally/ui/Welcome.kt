package io.github.sayururehan.wally.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.MainViewModel

val smsPermissions = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

fun openAppInfo(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
)

@Composable
fun Welcome(vm: MainViewModel) {
    val context = LocalContext.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answer ->
        refused = answer.values.any { !it }
        vm.refresh()
    }
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Text("See where your money goes", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Wally reads the SMS alerts from Commercial Bank and turns them into a record of your spending, including the ones already on your phone.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Everything stays on this phone. There is no account and no server. Wally only goes online for new versions and exchange rates, and you can turn both off.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (refused) RestrictedHelp { openAppInfo(context) }
        Button(onClick = { ask.launch(smsPermissions) }, Modifier.fillMaxWidth()) { Text("Allow SMS access") }
        TextButton(onClick = vm::skipSms, Modifier.fillMaxWidth()) { Text("Add expenses by hand instead") }
    }
}

@Composable
fun RestrictedHelp(onOpen: () -> Unit) = Card(
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Android blocked SMS access", style = MaterialTheme.typography.titleMedium)
        Text("Android does this for apps installed from outside the Play Store. You only need to fix it once:")
        Text("1. Open app info\n2. Tap ⋮ at the top right, then “Allow restricted settings”\n3. Tap Permissions, then SMS, then Allow")
        Text("If you don't see that option, go straight to step 3.")
        OutlinedButton(onClick = onOpen) { Text("Open app info") }
    }
}
