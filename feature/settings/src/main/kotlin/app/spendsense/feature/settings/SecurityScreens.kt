package app.spendsense.feature.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.ui.component.PickerField
import app.spendsense.core.ui.component.PickerOption
import app.spendsense.core.ui.security.AppLockBridge
import app.spendsense.core.ui.security.DeviceAuth
import app.spendsense.core.ui.security.findFragmentActivity
import kotlin.system.exitProcess

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSubScreen(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        content = content,
    )
}

@Composable
fun SecurityScreen(onBack: () -> Unit, viewModel: SecurityViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val erase by viewModel.eraseState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmErase by rememberSaveable { mutableStateOf(false) }

    // Unlock first for anything that weakens protection or can't be undone.
    fun withUnlock(reason: String, action: () -> Unit) {
        val activity = context.findFragmentActivity() ?: return
        when (DeviceAuth.availability(context)) {
            DeviceAuth.Availability.READY -> DeviceAuth.authenticate(activity, reason) { result ->
                when (result) {
                    DeviceAuth.Result.Success -> { notice = null; action() }
                    DeviceAuth.Result.Cancelled -> Unit
                    is DeviceAuth.Result.Failed -> notice = result.message
                }
            }
            DeviceAuth.Availability.NO_SCREEN_LOCK -> notice = "Set a screen lock (PIN, pattern or password) in your phone's settings first."
            DeviceAuth.Availability.UNAVAILABLE -> notice = "This phone can't confirm it's you, so the app lock isn't available."
        }
    }

    LaunchedEffect(erase) {
        if (erase == EraseState.Erased) restartApp(context)
    }

    SettingsSubScreen("Security & privacy", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            ListItem(
                headlineContent = { Text("App lock") },
                supportingContent = { Text("Ask for your fingerprint, face or phone PIN to open SpendSense.") },
                trailingContent = {
                    Switch(
                        checked = prefs.appLockEnabled,
                        onCheckedChange = { on ->
                            withUnlock(if (on) "Turn on app lock" else "Turn off app lock") { viewModel.setLockEnabled(on) }
                        },
                    )
                },
            )
            if (prefs.appLockEnabled) {
                PickerField(
                    label = "Lock again",
                    selectedLabel = LOCK_TIMEOUTS.firstOrNull { it.first == prefs.lockTimeoutSeconds }?.second ?: "Immediately",
                    options = LOCK_TIMEOUTS.map { PickerOption(it.first, it.second) },
                    onSelect = viewModel::setTimeout,
                    supportingText = "After you leave the app. Opening a file picker or settings from SpendSense doesn't count.",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Text(
                    "The app's preview in recent apps is hidden while the lock is on (Android 13 and newer).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
            ListItem(
                headlineContent = { Text("Block screenshots") },
                supportingContent = { Text("Stops screenshots and screen recording of SpendSense, and hides it in recent apps on every Android version.") },
                trailingContent = { Switch(checked = prefs.blockScreenshots, onCheckedChange = viewModel::setBlockScreenshots) },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Your data", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 8.dp))
            Text(
                "Everything is stored only on this phone, in an encrypted database whose key is held by Android's secure key store. " +
                    "SpendSense has no internet permission, so nothing can be sent anywhere.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Button(
                onClick = {
                    if (prefs.appLockEnabled) withUnlock("Delete all data") { confirmErase = true } else confirmErase = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                enabled = erase != EraseState.Erasing,
            ) { Text("Delete all data") }
            if (erase == EraseState.Erasing) CircularProgressIndicator(Modifier.padding(horizontal = 16.dp))
            (erase as? EraseState.Failed)?.let { Text(it.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
    }

    if (confirmErase) {
        var typed by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Delete all data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Every transaction, account, category, budget, rule and setting will be deleted from this phone, " +
                            "and the encryption key destroyed. This can't be undone. Export your transactions first if you want a copy.\n\n" +
                            "Type ${SecurityViewModel.CONFIRM_WORD} to confirm.",
                    )
                    OutlinedTextField(value = typed, onValueChange = { typed = it }, singleLine = true, label = { Text(SecurityViewModel.CONFIRM_WORD) })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmErase = false; viewModel.eraseEverything(typed) },
                    enabled = typed.trim() == SecurityViewModel.CONFIRM_WORD,
                ) { Text("Delete everything", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
        )
    }
}

/** Starts the app fresh in a new process: nothing from before the erase stays in memory. */
private fun restartApp(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    } ?: return
    context.startActivity(intent)
    exitProcess(0)
}

@Composable
fun PreferencesScreen(onBack: () -> Unit, viewModel: PreferencesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SettingsSubScreen("Preferences", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PickerField(
                label = "Default account for new entries",
                selectedLabel = state.accounts.firstOrNull { it.id == state.defaultAccountId }?.name ?: "The last one I used",
                options = listOf(PickerOption<Long?>(null, "The last one I used")) + state.accounts.map { PickerOption<Long?>(it.id, it.name) },
                onSelect = viewModel::setDefaultAccount,
                modifier = Modifier.fillMaxWidth(),
            )
            ListItem(headlineContent = { Text("Currency") }, supportingContent = { Text("${state.currencyCode} (Indian rupee). More currencies later.") })
            ListItem(
                headlineContent = { Text("App notifications and permissions") },
                supportingContent = { Text("Open Android's settings for SpendSense") },
                trailingContent = {
                    TextButton(onClick = {
                        AppLockBridge.leavingOnPurpose()
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) { Text("Open") }
                },
            )
        }
    }
}
