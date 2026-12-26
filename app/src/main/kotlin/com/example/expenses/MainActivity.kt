@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.expenses

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.app.KeyguardManager
import android.view.WindowManager
import android.provider.Settings as AndroidSettings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import androidx.navigation.NavHostController
import androidx.work.WorkManager
import com.example.expenses.data.*
import com.example.expenses.parser.Direction
import com.example.expenses.sms.ImportWorker
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.*
import java.util.Locale
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val lock: LockViewModel by viewModels()
    private var authenticating = false
    private val allowedAuthenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        lock.pendingExportUri = uri
    }
    private val restorePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        lock.pendingRestoreUri = uri
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { FinanceTheme {
            if (lock.unlocked) ExpenseNavigation(
                onExportBackup = { exportPicker.launch("expense-tracker-backup.exp1") },
                onRestoreBackup = { restorePicker.launch(arrayOf("application/octet-stream", "application/*", "*/*")) },
                pendingExportUri = lock.pendingExportUri,
                pendingRestoreUri = lock.pendingRestoreUri,
                consumeExportUri = { lock.pendingExportUri = null },
                consumeRestoreUri = { lock.pendingRestoreUri = null }
            ) else LockScreen(
                message = lock.message,
                canAuthenticate = canAuthenticate(),
                onUnlock = ::unlock,
                onOpenSecuritySettings = { startActivity(Intent(AndroidSettings.ACTION_SECURITY_SETTINGS)) }
            )
        } }
    }

    @Suppress("DEPRECATION")
    private fun unlock() {
        if (!canAuthenticate()) {
            lock.message = "Set up a screen lock or fingerprint in Android Settings before opening your expenses."
            return
        }
        authenticating = true
        lock.message = null
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authenticating = false
                    lock.unlocked = true
                    lock.message = null
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authenticating = false
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        lock.message = errString.toString()
                    }
                }
            })
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock your expenses")
            .setSubtitle("Use biometrics or your device screen lock")
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setAllowedAuthenticators(allowedAuthenticators)
                else setDeviceCredentialAllowed(true)
            }.build()
        prompt.authenticate(promptInfo)
    }

    private fun canAuthenticate(): Boolean {
        val manager = BiometricManager.from(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return manager.canAuthenticate(allowedAuthenticators) == BiometricManager.BIOMETRIC_SUCCESS
        }
        val biometricReady = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        val deviceSecure = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
        return biometricReady || deviceSecure
    }

    override fun onStop() {
        if (!isChangingConfigurations && !authenticating) lock.unlocked = false
        super.onStop()
    }
}

@HiltViewModel
class LockViewModel @Inject constructor() : ViewModel() {
    var unlocked by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var pendingExportUri by mutableStateOf<Uri?>(null)
    var pendingRestoreUri by mutableStateOf<Uri?>(null)
}

@Composable
private fun LockScreen(message: String?, canAuthenticate: Boolean, onUnlock: () -> Unit, onOpenSecuritySettings: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Expense tracker", style = MaterialTheme.typography.headlineMedium)
            Text(message ?: "Unlock to view your transactions and spending analysis.", style = MaterialTheme.typography.bodyLarge)
            if (canAuthenticate) Button(onClick = onUnlock) { Text("Unlock") }
            else Button(onClick = onOpenSecuritySettings) { Text("Open screen lock settings") }
        }
    }
}

@HiltViewModel
class ExpenseViewModel @Inject constructor(val repo: ExpenseRepository, val settings: Settings, private val backup: EncryptedBackup) : ViewModel() {
    var backupBusy by mutableStateOf(false)
    var backupError by mutableStateOf<String?>(null)
    var backupComplete by mutableStateOf<String?>(null)
    init { viewModelScope.launch { repo.seedCategories(); repo.repairUnknownPayees() } }
    fun launchAction(action: suspend () -> Unit) = viewModelScope.launch { action() }
    fun exportBackup(uri: Uri, password: CharArray) = viewModelScope.launch {
        backupBusy = true; backupError = null; backupComplete = null
        try { backup.exportTo(uri, password); backupComplete = "Encrypted backup saved." }
        catch (_: Exception) { password.fill('\u0000'); backupError = "Could not save the backup. Check the selected location and try again." }
        finally { backupBusy = false }
    }
    fun restoreBackup(uri: Uri, password: CharArray) = viewModelScope.launch {
        backupBusy = true; backupError = null; backupComplete = null
        try { backup.restoreFrom(uri, password); backupComplete = "Backup restored." }
        catch (_: Exception) { password.fill('\u0000'); backupError = "Could not restore this backup. Check the password and file; existing data was kept." }
        finally { backupBusy = false }
    }
}

fun money(paise: Long): String = "₹" + BigDecimal.valueOf(paise, 2).setScale(2).toPlainString()
fun paise(text: String): Long? = runCatching {
    BigDecimal(text.trim()).movePointRight(2).longValueExact().also { require(it > 0) }
}.getOrNull()

@Composable
fun ExpenseNavigation(
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    pendingExportUri: Uri?,
    pendingRestoreUri: Uri?,
    consumeExportUri: () -> Unit,
    consumeRestoreUri: () -> Unit,
    vm: ExpenseViewModel = viewModel()
) {
    val nav = rememberNavController()
    val transactions by vm.repo.transactions.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by vm.repo.categories.collectAsStateWithLifecycle(initialValue = emptyList())
    val budgets by vm.repo.budgets.collectAsStateWithLifecycle(initialValue = emptyList())
    val reviews by vm.repo.reviews.collectAsStateWithLifecycle(initialValue = emptyList())
    val splits by vm.repo.splits.collectAsStateWithLifecycle(initialValue = emptyList())
    val salaryDay by vm.settings.salaryDay.collectAsStateWithLifecycle(initialValue = 1)
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            var search by remember { mutableStateOf("") }
            var directionFilter by remember { mutableStateOf("ALL") }
            val visible = transactions.filter {
                it.merchant.contains(search, ignoreCase = true) &&
                    (directionFilter == "ALL" || it.direction == directionFilter)
            }
            Scaffold(topBar = { TopAppBar(
                title = { Column {
                    Text("Expense tracker", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.secondary, CircleShape))
                        Text("ICICI SMS · On device", style = MaterialTheme.typography.labelSmall)
                    }
                } },
                actions = { IconButton(onClick = { nav.navigate("settings") }) { Text("⚙", style = MaterialTheme.typography.titleLarge) } }
            ) },
                bottomBar = { AppNavigationBar(nav, "home") },
                containerColor = MaterialTheme.colorScheme.background,
                floatingActionButton = { FloatingActionButton(onClick = { nav.navigate("entry") }) { Text("+") } }) { padding ->
                LazyColumn(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        val (start, end) = monthRange(salaryDay)
                        val returnedPayments = returnedPaymentIds(transactions)
                        val spendingRows = transactions.filter { it.id !in returnedPayments && it.direction == "DEBIT" && !it.excludedFromSpending && it.date in start until end }
                        val spent = spendingRows.sumOf { it.amountPaise }
                        val budgetLeft = budgets.sumOf { budget ->
                            val used = spendingRows.sumOf { tx ->
                                val parts = splits.filter { it.transactionId == tx.id }
                                if (parts.isEmpty()) {
                                    if (tx.categoryId == budget.categoryId) tx.amountPaise else 0L
                                } else parts.filter { it.categoryId == budget.categoryId }.sumOf { it.amountPaise }
                            }
                            (budget.limitPaise - used).coerceAtLeast(0)
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Spent this month", color = MaterialTheme.colorScheme.secondaryContainer,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(money(spent), color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.headlineLarge)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Budget left · ${money(budgetLeft)}", color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    if (budgets.isEmpty()) Text("No budget set", color = MaterialTheme.colorScheme.tertiaryContainer)
                                }
                                val limit = budgets.sumOf { it.limitPaise }
                                LinearProgressIndicator(
                                    progress = { if (limit <= 0) 0f else (spent.toDouble() / limit).toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.24f))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    FilledTonalButton(onClick = { nav.navigate("analysis") }) { Text("▮  Spending analysis") }
                                    TextButton(onClick = { nav.navigate("budgets") }) {
                                        Text(if (budgets.isEmpty()) "Set budget" else "Budgets",
                                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                }
                            }
                        }
                        if (reviews.isNotEmpty()) Card(onClick = { nav.navigate("review") },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(36.dp).background(FinanceAlertAmber, CircleShape),
                                    contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    Text("!", color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        style = MaterialTheme.typography.titleLarge)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("${reviews.size} SMS need review", style = MaterialTheme.typography.titleMedium)
                                    Text("Confirm an alert or dismiss it")
                                }
                                Text("›", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        Text("Recent transactions", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(search, { search = it }, label = { Text("Search merchant") }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("ALL", "DEBIT", "CREDIT").forEach { filter ->
                                FilterChip(directionFilter == filter, { directionFilter = filter }, label = { Text(filter) })
                            }
                        }
                    }
                    if (visible.isEmpty()) item { Text("No matching transactions.") }
                    items(visible, key = { it.id }) { tx ->
                        Card(onClick = { nav.navigate("detail/${tx.id}") }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(42.dp).background(
                                    if (tx.direction == "CREDIT") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                                    MaterialTheme.shapes.medium), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    Text(if (tx.direction == "CREDIT") "↙" else "▣",
                                        color = if (tx.direction == "CREDIT") MaterialTheme.colorScheme.onSecondaryContainer
                                            else MaterialTheme.colorScheme.onTertiaryContainer)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(tx.merchant, style = MaterialTheme.typography.titleMedium)
                                    Text("${dateLabel(tx.date)} · ${categories.find { it.id == tx.categoryId }?.name ?: "Uncategorised"}",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                    Text((if (tx.direction == "CREDIT") "+" else "−") + money(tx.amountPaise),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (tx.direction == "CREDIT") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
                                    Text(tx.type, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
        composable("entry") {
            EntryScreen(onBack = { nav.popBackStack() }) { amount, direction, merchant, category, note ->
                vm.launchAction { vm.repo.addManual(amount, direction, merchant, category, note); nav.popBackStack() }
            }
        }
        composable("analysis") {
            AnalysisScreen({ nav.popBackStack() }, transactions, categories, splits, budgets, salaryDay, nav)
        }
        composable("budgets") {
            Screen("Monthly budgets", { nav.popBackStack() }, bottomBar = { AppNavigationBar(nav, "budgets") }) {
                var selected by remember { mutableLongStateOf(0L) }
                var amount by remember { mutableStateOf("") }
                val (start, end) = monthRange(salaryDay)
                val budgetMonth = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
                Card(Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Monthly category caps", color = MaterialTheme.colorScheme.secondaryContainer)
                            Text("${budgets.size} of ${categories.size} set",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        Text(budgetMonth.month.name.lowercase().replaceFirstChar { it.uppercase() } + " " + budgetMonth.year,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.headlineSmall)
                        Text("Set limits and follow spending across your salary month.",
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                categories.forEach { category ->
                    val limit = budgets.find { it.categoryId == category.id }?.limitPaise
                    val returnedPayments = returnedPaymentIds(transactions)
                    val total = transactions.filter { it.id !in returnedPayments && it.direction == "DEBIT" && !it.excludedFromSpending && it.date in start until end }.sumOf { tx ->
                        val parts = splits.filter { it.transactionId == tx.id }
                        if (parts.isEmpty()) { if (tx.categoryId == category.id) tx.amountPaise else 0L }
                        else parts.filter { it.categoryId == category.id }.sumOf { it.amountPaise }
                    }
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(category.name, style = MaterialTheme.typography.titleMedium)
                                    Text(if (limit == null) "${money(total)} spent · No budget" else "${money(total)} spent · ${money((limit - total).coerceAtLeast(0))} left",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                FilledTonalButton(onClick = { selected = category.id; amount = "" }) {
                                    Text(if (limit == null) "Set budget" else "Edit")
                                }
                            }
                            if (limit != null) {
                                LinearProgressIndicator(progress = { (total.toDouble() / limit).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                if (total >= limit) Text("Budget reached", color = MaterialTheme.colorScheme.error)
                                else if (total.toDouble() / limit >= 0.8) Text("80% budget alert", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                if (selected != 0L) AlertDialog(onDismissRequest = { selected = 0 },
                    title = { Text("Monthly limit in INR") },
                    text = { OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }) },
                    confirmButton = { TextButton(enabled = paise(amount) != null, onClick = {
                        val id = selected; val value = paise(amount)!!
                        vm.launchAction { vm.repo.budget(id, value); selected = 0 }
                    }) { Text("Save") } },
                    dismissButton = { TextButton(onClick = { selected = 0 }) { Text("Cancel") } })
            }
        }
        composable("review") {
            Screen("Needs review", { nav.popBackStack() }, bottomBar = { AppNavigationBar(nav, "review") }) {
                if (reviews.isEmpty()) Text("No messages need review.")
                reviews.forEach { raw ->
                    var editing by remember(raw.id) { mutableStateOf(false) }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(raw.sender, style = MaterialTheme.typography.titleMedium)
                            Text(raw.reason.orEmpty())
                            Text(raw.body)
                            Row {
                                TextButton(onClick = { editing = true }) { Text("Add as transaction") }
                                TextButton(onClick = { vm.launchAction { vm.repo.dismiss(raw.id) } }) { Text("Dismiss") }
                            }
                        }
                    }
                    if (editing) TransactionDialog(onDismiss = { editing = false }) { amount, direction, merchant ->
                        vm.launchAction { vm.repo.resolve(raw.id, amount, direction, merchant); editing = false }
                    }
                }
            }
        }
        composable("settings") {
            SettingsScreen(salaryDay, nav, { vm.launchAction { vm.settings.setSalaryDay(it) } },
                { nav.popBackStack() }, { vm.launchAction { vm.repo.clearAll(); vm.settings.clear(); vm.repo.seedCategories() } },
                onExportBackup, onRestoreBackup)
        }
        composable("detail/{id}") { entry ->
            val id = entry.arguments?.getString("id")?.toLongOrNull()
            val tx = transactions.find { it.id == id }
            Screen("Transaction", { nav.popBackStack() }) {
                if (tx != null) {
                    Text("${tx.merchant} · ${money(tx.amountPaise)}", style = MaterialTheme.typography.headlineSmall)
                    Text("${tx.direction} · ${dateLabel(tx.date)}")
                    var merchant by remember(tx.id) { mutableStateOf(tx.merchant) }
                    OutlinedTextField(merchant, { merchant = it }, label = { Text("Merchant") })
                    Button(enabled = merchant.isNotBlank(), onClick = { vm.launchAction { vm.repo.merchant(tx.id, merchant) } }) {
                        Text("Save merchant")
                    }
                    Row {
                        Checkbox(tx.excludedFromSpending, { excluded -> vm.launchAction { vm.repo.exclude(tx.id, excluded) } })
                        Text("Exclude from spending (transfer or card bill)")
                    }
                    var applyAll by remember { mutableStateOf(true) }
                    Text("Category tag", style = MaterialTheme.typography.titleMedium)
                    Text("Choose the label for this payee. Similar transactions use the same label automatically.")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        categories.forEach { category ->
                            FilterChip(selected = tx.categoryId == category.id,
                                onClick = { vm.launchAction { vm.repo.categorize(tx, category.id, applyAll) } },
                                label = { Text(category.name) })
                        }
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(applyAll, { applyAll = it })
                        Text("Apply this tag to all transactions with this payee")
                    }
                    var note by remember(tx.id) { mutableStateOf(tx.note) }
                    OutlinedTextField(note, { note = it }, label = { Text("Note") })
                    Button(onClick = { vm.launchAction { vm.repo.note(tx.id, note) } }) { Text("Save note") }
                    var splitOpen by remember { mutableStateOf(false) }
                    if (tx.direction == "DEBIT" && categories.size >= 2) Button(onClick = { splitOpen = true }) { Text("Split transaction") }
                    if (splitOpen) SplitDialog(tx, categories, { splitOpen = false }) { parts ->
                        vm.launchAction { vm.repo.split(tx, parts); splitOpen = false }
                    }
                } else Text("Transaction unavailable.")
            }
        }
    }
    if (pendingExportUri != null) BackupPasswordDialog(
        title = "Create encrypted backup",
        message = "Choose a password of at least ${EncryptedBackup.MIN_PASSWORD_LENGTH} characters. You will need it to restore this file.",
        busy = vm.backupBusy, error = vm.backupError, complete = vm.backupComplete,
        onDismiss = { if (!vm.backupBusy) { consumeExportUri(); vm.backupError = null; vm.backupComplete = null } },
        onSubmit = { password -> vm.exportBackup(pendingExportUri, password) },
        submitLabel = "Encrypt and save")
    if (pendingRestoreUri != null) BackupPasswordDialog(
        title = "Restore encrypted backup",
        message = "Restoring replaces the current transactions, messages, categories, rules, budgets and splits. Enter the backup password.",
        busy = vm.backupBusy, error = vm.backupError, complete = vm.backupComplete,
        onDismiss = { if (!vm.backupBusy) { consumeRestoreUri(); vm.backupError = null; vm.backupComplete = null } },
        onSubmit = { password -> vm.restoreBackup(pendingRestoreUri, password) },
        submitLabel = "Restore and replace")
    if (vm.backupComplete != null) AlertDialog(onDismissRequest = {
        consumeExportUri(); consumeRestoreUri(); vm.backupComplete = null; vm.backupError = null
    }, title = { Text("Backup complete") }, text = { Text(vm.backupComplete.orEmpty()) },
        confirmButton = { TextButton(onClick = { consumeExportUri(); consumeRestoreUri(); vm.backupComplete = null; vm.backupError = null }) { Text("OK") } })
}

@Composable
private fun BackupPasswordDialog(
    title: String, message: String, busy: Boolean, error: String?, complete: String?, onDismiss: () -> Unit,
    onSubmit: (CharArray) -> Unit, submitLabel: String
) {
    var password by remember(title) { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message)
            OutlinedTextField(password, { password = it }, label = { Text("Backup password") },
                visualTransformation = PasswordVisualTransformation(), enabled = !busy, singleLine = true)
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            if (complete != null) Text(complete, color = MaterialTheme.colorScheme.primary)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        TextButton(enabled = !busy && password.length >= EncryptedBackup.MIN_PASSWORD_LENGTH && complete == null,
            onClick = { val chars = password.toCharArray(); password = ""; onSubmit(chars) }) { Text(submitLabel) }
    }, dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } })
}

fun monthRange(day: Int): Pair<Long, Long> {
    val today = LocalDate.now()
    val start = if (today.dayOfMonth >= day) today.withDayOfMonth(day) else today.minusMonths(1).withDayOfMonth(day)
    val zone = ZoneId.systemDefault()
    return start.atStartOfDay(zone).toInstant().toEpochMilli() to start.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
}
fun dateLabel(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy"))

@Composable
fun AppNavigationBar(nav: NavHostController, selected: String) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        val items = listOf(
            Triple("home", "Home", "⌂"),
            Triple("budgets", "Budgets", "◴"),
            Triple("review", "Review", "!"),
            Triple("analysis", "Analysis", "↗")
        )
        items.forEach { (route, label, glyph) ->
            NavigationBarItem(selected = selected == route, onClick = {
                if (route == "home") {
                    val returnedToHome = nav.popBackStack("home", inclusive = false)
                    if (!returnedToHome && nav.currentDestination?.route != "home") {
                        nav.navigate("home") { launchSingleTop = true }
                    }
                } else {
                    nav.navigate(route) {
                        popUpTo(nav.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }, icon = { Text(glyph, style = MaterialTheme.typography.titleLarge) },
                label = { Text(label) })
        }
    }
}

@Composable
fun Screen(title: String, back: () -> Unit, bottomBar: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        bottomBar = bottomBar,
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { TextButton(onClick = back) { Text("←") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun EntryScreen(onBack: () -> Unit, save: (Long, Direction, String, Long?, String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var direction by remember { mutableStateOf(Direction.DEBIT) }
    Screen("Add cash transaction", onBack) {
        OutlinedTextField(amount, { amount = it }, label = { Text("Amount in INR") })
        OutlinedTextField(merchant, { merchant = it }, label = { Text("Merchant or description") })
        Row { Direction.entries.forEach { d -> FilterChip(direction == d, { direction = d }, label = { Text(d.name) }) } }
        OutlinedTextField(note, { note = it }, label = { Text("Note") })
        Button(enabled = paise(amount) != null && merchant.isNotBlank(),
            onClick = { save(paise(amount)!!, direction, merchant, null, note) }) { Text("Save transaction") }
    }
}

@Composable
fun TransactionDialog(onDismiss: () -> Unit, save: (Long, Direction, String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var direction by remember { mutableStateOf(Direction.DEBIT) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Review transaction") }, text = {
        Column {
            OutlinedTextField(amount, { amount = it }, label = { Text("Amount in INR") })
            OutlinedTextField(merchant, { merchant = it }, label = { Text("Merchant") })
            Row { Direction.entries.forEach { d -> FilterChip(direction == d, { direction = d }, label = { Text(d.name) }) } }
        }
    }, confirmButton = { TextButton(enabled = paise(amount) != null && merchant.isNotBlank(),
        onClick = { save(paise(amount)!!, direction, merchant) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun SplitDialog(tx: ExpenseTransaction, categories: List<Category>, dismiss: () -> Unit, save: (List<Pair<Long, Long>>) -> Unit) {
    var first by remember { mutableLongStateOf(categories.first().id) }
    var second by remember { mutableLongStateOf(categories[1].id) }
    var amount by remember { mutableStateOf("") }
    val value = paise(amount)
    AlertDialog(onDismissRequest = dismiss, title = { Text("Split into two categories") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("First category")
            categories.forEach { c -> FilterChip(first == c.id, { first = c.id }, label = { Text(c.name) }) }
            OutlinedTextField(amount, { amount = it }, label = { Text("First amount in INR") })
            Text("Second category")
            categories.forEach { c -> FilterChip(second == c.id, { second = c.id }, label = { Text(c.name) }) }
        }
    }, confirmButton = { TextButton(enabled = value != null && value < tx.amountPaise && first != second,
        onClick = { save(listOf(first to value!!, second to (tx.amountPaise - value))) }) { Text("Save split") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}
