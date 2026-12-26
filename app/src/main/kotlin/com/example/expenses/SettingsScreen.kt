@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.expenses

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.example.expenses.sms.ImportWorker
import androidx.navigation.NavHostController

@Composable
fun SettingsScreen(
    salaryDay: Int, nav: NavHostController, setDay: (Int) -> Unit, back: () -> Unit, deleteAll: () -> Unit,
    exportBackup: () -> Unit, restoreBackup: () -> Unit
) {
    val context = LocalContext.current
    var days by remember { mutableIntStateOf(30) }
    var day by remember(salaryDay) { mutableIntStateOf(salaryDay) }
    var permissionAction by remember { mutableStateOf<String?>(null) }
    var explain by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val action = permissionAction
        if (action == "import" && granted(Manifest.permission.READ_SMS)) ImportWorker.enqueue(context, days)
        permissionDenied = (action == "import" && !granted(Manifest.permission.READ_SMS)) ||
            (action == "receive" && !granted(Manifest.permission.RECEIVE_SMS))
        permissionAction = null
    }
    val infos by remember(context) { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ImportWorker.NAME) }
        .collectAsState(initial = emptyList())
    val work = infos.firstOrNull()
    Screen("Settings", back, bottomBar = { AppNavigationBar(nav, "settings") }) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SMS access", style = MaterialTheme.typography.titleLarge)
        Text("Import reads past bank messages. New message access lets the app process incoming bank SMS. Manual entry works without either permission.")
        AssistChip(onClick = {}, label = { Text("ICICI Bank · On device") })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(7, 30, 90, 365).forEach { n -> FilterChip(days == n, { days = n }, label = { Text("${n}d") }) }
        }
        Button(onClick = {
            if (granted(Manifest.permission.READ_SMS)) ImportWorker.enqueue(context, days) else explain = "import"
        }) { Text("Import history") }
        Button(onClick = { if (!granted(Manifest.permission.RECEIVE_SMS)) explain = "receive" },
            enabled = !granted(Manifest.permission.RECEIVE_SMS)) {
            Text(if (granted(Manifest.permission.RECEIVE_SMS)) "New SMS access enabled" else "Enable new SMS access")
        }
        if (permissionDenied) Text("SMS access was denied. You can still add transactions manually.")
        if (work != null) {
            val data = if (work.state.isFinished) work.outputData else work.progress
            Text("Import: ${work.state.name} · ${data.getInt("scanned", 0)} scanned · ${data.getInt("accepted", 0)} matched")
            if (data.getInt("accepted", 0) == 0 && work.state.isFinished) {
                Text("Other or unrecognized senders: ${data.getInt("SENDER", 0)}")
                Text("ICICI messages skipped · sensitive or promotional: ${data.getInt("SENSITIVE", 0)} · no INR amount: ${data.getInt("MONEY", 0)} · no payment keyword: ${data.getInt("EVENT", 0)} · too long: ${data.getInt("SIZE", 0)}")
            }
            if (!work.state.isFinished) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        }
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Budget period", style = MaterialTheme.typography.titleLarge)
        Text("Month starts on day $day")
        Slider(value = day.toFloat(), onValueChange = { day = it.toInt().coerceIn(1, 28) }, valueRange = 1f..28f, steps = 26)
        Button(onClick = { setDay(day) }, modifier = Modifier.fillMaxWidth()) { Text("Save month start") }
        }
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Privacy", style = MaterialTheme.typography.titleLarge)
        Text("The app locks when it leaves the screen. Screenshots and recent-app previews are blocked. Android cloud backup is disabled.")
        Text("Create a password-encrypted backup to move your data to another device. Keep the password safe; it cannot be recovered.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = exportBackup, modifier = Modifier.fillMaxWidth()) { Text("Export encrypted backup") }
        OutlinedButton(onClick = restoreBackup, modifier = Modifier.fillMaxWidth()) { Text("Restore encrypted backup") }
        OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete all app data") }
        }
        }
    }
    if (explain != null) AlertDialog(onDismissRequest = { explain = null },
        title = { Text("Allow SMS access?") },
        text = { Text(if (explain == "import") "Read SMS permission is needed to scan your selected history. Only matching bank messages are saved."
            else "Receive SMS permission is needed to process new bank messages in the background.") },
        confirmButton = { TextButton(onClick = {
            permissionAction = explain
            val action = explain
            explain = null
            launcher.launch(if (action == "import") arrayOf(Manifest.permission.READ_SMS) else arrayOf(Manifest.permission.RECEIVE_SMS))
        }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { explain = null }) { Text("Cancel") } })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Delete all app data?") },
        text = { Text("Transactions, imported messages, categories and budgets will be permanently removed.") },
        confirmButton = { TextButton(onClick = { deleteAll(); confirmDelete = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}
