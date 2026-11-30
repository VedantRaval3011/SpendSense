package app.spendsense.feature.review

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.model.ApprovalMode
import app.spendsense.core.ui.security.AppLockBridge

private val SMS_PERMISSIONS = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
private const val LISTENER = "app.spendsense.capture.PaymentNotificationListener"

private enum class Disclosure { NOTIFICATIONS, SMS }

/** Settings → Automation: what SpendSense reads automatically, and the review queue. */
@Composable
fun AutomationScreen(
    onBack: () -> Unit,
    onOpenQueue: () -> Unit,
    onTryMessage: () -> Unit,
    onOpenPayees: () -> Unit,
    viewModel: AutomationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // System settings can change while the user is away; check again each time the screen returns.
    var notificationAccess by rememberSaveable { mutableStateOf(false) }
    var smsPermission by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        notificationAccess = hasNotificationAccess(context)
        smsPermission = hasSmsPermission(context)
        onPauseOrDispose { }
    }
    var disclosure by rememberSaveable { mutableStateOf<Disclosure?>(null) }
    var smsBlocked by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        smsPermission = result.values.all { it }
        if (smsPermission) {
            smsBlocked = false
            viewModel.setSmsCapture(true)
        } else {
            smsBlocked = true
        }
    }

    BackScaffold("Automation", onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        ) {
            ListItem(
                modifier = Modifier.clickable(onClick = onOpenQueue),
                leadingContent = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                headlineContent = { Text("Review queue") },
                supportingContent = { Text(if (state.pendingCount == 0) "Nothing waiting" else "${state.pendingCount} waiting for you") },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text("Read automatically", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            CaptureSwitch(
                title = "Payment app notifications",
                status = when {
                    !state.notificationCaptureEnabled -> "Off"
                    !notificationAccess -> "Waiting for notification access. Tap to allow it"
                    else -> "On: Google Pay, PhonePe, Paytm, BHIM, Amazon Pay, CRED, MobiKwik"
                },
                checked = state.notificationCaptureEnabled && notificationAccess,
                onCheckedChange = { on ->
                    if (on) disclosure = Disclosure.NOTIFICATIONS else viewModel.setNotificationCapture(false)
                },
                onClickWhenWaiting = if (state.notificationCaptureEnabled && !notificationAccess) {
                    { openNotificationAccess(context) }
                } else null,
            )

            if (state.smsSupported) {
                CaptureSwitch(
                    title = "Bank SMS",
                    status = when {
                        !state.smsCaptureEnabled -> "Off"
                        !smsPermission -> "Permission was removed. Turn on again to allow it"
                        else -> "On: transaction alerts from banks. OTPs and personal messages are ignored"
                    },
                    checked = state.smsCaptureEnabled && smsPermission,
                    onCheckedChange = { on ->
                        if (on) disclosure = Disclosure.SMS else viewModel.setSmsCapture(false)
                    },
                )
                if (smsBlocked) RestrictedSettingsHelp(context, what = "SMS permission")
            } else {
                Text(
                    "This version can't read SMS: Google Play limits that permission. Notifications and statement import work fully.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (state.notificationCaptureEnabled && !notificationAccess) RestrictedSettingsHelp(context, what = "notification access")

            Text(
                "Everything is read and stored only on this phone; SpendSense has no internet permission. Message text is not kept: " +
                    "only the amount, date, a masked excerpt for review and a fingerprint to avoid duplicates. Anything unclear goes to the review queue.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ApprovalSection(
                mode = state.approvalMode,
                approvableNow = state.approvableNow,
                rememberedPayees = state.rememberedPayees,
                message = state.message,
                onModeChange = viewModel::setApprovalMode,
                onApproveNow = viewModel::approveWaitingNow,
                onMessageShown = viewModel::messageShown,
                onOpenPayees = onOpenPayees,
            )

            if (state.smsSupported) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                PastSmsScan(
                    scan = state.scan,
                    enabled = smsPermission,
                    onScan = viewModel::scanPast,
                    onOpenQueue = onOpenQueue,
                    onDismiss = viewModel::scanResultSeen,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ListItem(
                modifier = Modifier.clickable(onClick = onTryMessage),
                leadingContent = { Icon(Icons.Filled.Edit, contentDescription = null) },
                headlineContent = { Text("Add from a bank SMS") },
                supportingContent = { Text("Paste a message to add it, and see what SpendSense reads from it") },
            )
        }
    }

    when (disclosure) {
        Disclosure.NOTIFICATIONS -> DisclosureDialog(
            title = "Read payment notifications?",
            body = "SpendSense will read notifications from Google Pay, PhonePe, Paytm, BHIM, Amazon Pay, CRED and MobiKwik to record " +
                "payments you make and receive.\n\nAndroid will ask you to allow notification access. Android shows a listener every " +
                "notification, but SpendSense ignores every app not on that list without reading it.\n\nNothing leaves this phone. " +
                "The notification text isn't stored, only the transaction. You can turn this off here at any time.",
            confirm = "Continue",
            onConfirm = {
                disclosure = null
                viewModel.setNotificationCapture(true)
                if (!hasNotificationAccess(context)) openNotificationAccess(context)
            },
            onDismiss = { disclosure = null },
        )
        Disclosure.SMS -> DisclosureDialog(
            title = "Read bank SMS?",
            body = "SpendSense will read SMS from banks to record your transactions automatically: new messages as they arrive, " +
                "and past ones only when you ask for a scan.\n\nOnly bank transaction alerts are used. OTPs, offers and messages from " +
                "personal numbers are skipped, and SpendSense never sends SMS.\n\nNothing leaves this phone; SpendSense has no internet " +
                "permission. The message text isn't stored, only the transaction and a masked excerpt for review. You can turn this " +
                "off here at any time.",
            confirm = "Allow SMS access",
            onConfirm = {
                disclosure = null
                if (hasSmsPermission(context)) {
                    smsPermission = true
                    viewModel.setSmsCapture(true)
                } else {
                    permissionLauncher.launch(SMS_PERMISSIONS)
                }
            },
            onDismiss = { disclosure = null },
        )
        null -> Unit
    }
}

@Composable
private fun ApprovalSection(
    mode: ApprovalMode,
    approvableNow: Int,
    rememberedPayees: Int,
    message: String?,
    onModeChange: (ApprovalMode) -> Unit,
    onApproveNow: () -> Unit,
    onMessageShown: () -> Unit,
    onOpenPayees: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Approve automatically", style = MaterialTheme.typography.titleSmall)
        Text(
            "SpendSense remembers what you choose for each person or shop (the kind of transaction, the category and any name you " +
                "give them) and fills it in next time.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOf(
            ApprovalMode.OFF to ("Ask me" to "Everything uncertain waits in the review queue. Remembered choices are filled in, ready for one tap."),
            ApprovalMode.REMEMBERED to ("For people and shops I've decided before" to "Approved straight away when you've chosen for this payee before."),
            ApprovalMode.EVERYTHING_SAFE to ("Everything that's safe" to "Also new payees. You can fix anything later."),
        ).forEach { (option, texts) ->
            Row(
                Modifier.fillMaxWidth().clickable { onModeChange(option) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = mode == option, onClick = { onModeChange(option) })
                Column(Modifier.weight(1f)) {
                    Text(texts.first, style = MaterialTheme.typography.bodyLarge)
                    Text(texts.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(
            "Never approved automatically: possible duplicates, messages that disagree with each other, and transactions whose account " +
                "or kind is unknown. Everything approved for you is listed in Review for 7 days, where you can change it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (mode != ApprovalMode.OFF && approvableNow > 0) {
            Button(onClick = onApproveNow, modifier = Modifier.padding(top = 4.dp)) {
                Text(if (approvableNow == 1) "Approve the 1 waiting now" else "Approve the $approvableNow waiting now")
            }
        }
        message?.let {
            Text(it, color = MaterialTheme.colorScheme.primary)
            androidx.compose.runtime.LaunchedEffect(it) { kotlinx.coroutines.delay(4_000); onMessageShown() }
        }
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onOpenPayees),
        headlineContent = { Text("Remembered payees") },
        supportingContent = { Text(if (rememberedPayees == 0) "Nothing remembered yet" else "$rememberedPayees remembered. See or forget them") },
    )
}

@Composable
private fun CaptureSwitch(
    title: String,
    status: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClickWhenWaiting: (() -> Unit)? = null,
) {
    ListItem(
        modifier = if (onClickWhenWaiting != null) Modifier.clickable(onClick = onClickWhenWaiting) else Modifier,
        headlineContent = { Text(title) },
        supportingContent = { Text(status) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onCheckedChange) },
    )
}

@Composable
private fun DisclosureDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

/**
 * Android 13+ blocks SMS permission and notification access for apps installed outside an app
 * store until the user allows "restricted settings" in the app's info page.
 */
@Composable
private fun RestrictedSettingsHelp(context: Context, what: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Can't turn on $what?", style = MaterialTheme.typography.titleSmall)
            Text(
                "Android blocks this for apps installed from a file. Open App info, tap ⋮ (top right), choose " +
                    "\"Allow restricted settings\", confirm, then come back and try again.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { openAppInfo(context) }) { Text("Open App info") }
        }
    }
}

@Composable
private fun PastSmsScan(scan: ScanState, enabled: Boolean, onScan: (Int) -> Unit, onOpenQueue: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Scan past bank SMS", style = MaterialTheme.typography.titleSmall)
        Text(
            if (enabled) "Add transactions from messages already on your phone. Anything already recorded is skipped."
            else "Turn on Bank SMS first.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (scan) {
            is ScanState.Running -> {
                Text(if (scan.total == 0) "Reading messages…" else "Checking ${scan.done} of ${scan.total} messages…")
                LinearProgressIndicator(
                    progress = { if (scan.total == 0) 0f else scan.done / scan.total.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is ScanState.Done -> Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val s = scan.summary
                    Text("Last ${scan.days} days: ${s.messages} messages from banks and services", style = MaterialTheme.typography.titleSmall)
                    Text("${s.added} added · ${s.needsReview} to review · ${s.alreadyRecorded} already recorded · ${s.ignored} not transactions")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (s.needsReview > 0) Button(onClick = onOpenQueue) { Text("Review ${s.needsReview}") }
                        TextButton(onClick = onDismiss) { Text("Done") }
                    }
                }
            }
            is ScanState.Failed -> Text(scan.message, color = MaterialTheme.colorScheme.error)
            ScanState.Idle -> Unit
        }
        if (scan !is ScanState.Running) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 90, 180).forEach { days ->
                    OutlinedButton(onClick = { onScan(days) }, enabled = enabled) { Text("$days days") }
                }
            }
        }
    }
}

private fun hasNotificationAccess(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

private fun hasSmsPermission(context: Context): Boolean =
    SMS_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

private fun openNotificationAccess(context: Context) {
    AppLockBridge.leavingOnPurpose()
    val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context.packageName, LISTENER).flattenToString())
    } else {
        null
    }
    val general = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    for (intent in listOfNotNull(detail, general)) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private fun openAppInfo(context: Context) {
    AppLockBridge.leavingOnPurpose()
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
