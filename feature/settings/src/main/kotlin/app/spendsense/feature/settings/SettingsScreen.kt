package app.spendsense.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** One row in Settings. [availability] is shown when the destination is not built yet. */
data class SettingsEntry(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val availability: String? = null,
    val onClick: (() -> Unit)? = null,
)

/**
 * The Settings sections named in the product spec. Entries whose screens arrive in later steps
 * say when, instead of opening an empty screen.
 */
fun defaultSettingsEntries(
    onAccounts: (() -> Unit)? = null,
    onCategories: (() -> Unit)? = null,
    onAutomation: (() -> Unit)? = null,
    onImport: (() -> Unit)? = null,
    onSecurity: (() -> Unit)? = null,
    onPreferences: (() -> Unit)? = null,
): List<SettingsEntry> = listOf(
    SettingsEntry(
        "Accounts", "Bank accounts, cards, cash wallets and opening balances", Icons.Filled.AccountCircle,
        availability = if (onAccounts == null) "Not available" else null, onClick = onAccounts,
    ),
    SettingsEntry(
        "Categories", "Custom categories, subcategories, icons and colours", Icons.Filled.Star,
        availability = if (onCategories == null) "Not available" else null, onClick = onCategories,
    ),
    SettingsEntry(
        "Automation", "Review queue, test a bank SMS; automatic reading of SMS and notifications", Icons.Filled.Build,
        availability = if (onAutomation == null) "Not available" else null, onClick = onAutomation,
    ),
    SettingsEntry(
        "Import / export", "Import bank statements (Excel or CSV), export your transactions", Icons.Filled.Share,
        availability = if (onImport == null) "Not available" else null, onClick = onImport,
    ),
    SettingsEntry(
        "Security & privacy", "App lock, screenshots, delete all data", Icons.Filled.Lock,
        availability = if (onSecurity == null) "Not available" else null, onClick = onSecurity,
    ),
    SettingsEntry(
        "Preferences", "Default account, currency", Icons.Filled.Settings,
        availability = if (onPreferences == null) "Not available" else null, onClick = onPreferences,
    ),
    SettingsEntry("Backup", "Encrypted backup file you control", Icons.Filled.Refresh, "Coming in Phase 4"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    versionName: String,
    onBack: () -> Unit,
    onAccounts: () -> Unit,
    onCategories: () -> Unit,
    onAutomation: () -> Unit,
    onImport: () -> Unit,
    onSecurity: () -> Unit,
    onPreferences: () -> Unit,
    entries: List<SettingsEntry> = defaultSettingsEntries(onAccounts, onCategories, onAutomation, onImport, onSecurity, onPreferences),
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
            entries.forEach { entry ->
                item(key = entry.title) {
                    ListItem(
                        modifier = if (entry.onClick != null) Modifier.clickable(onClick = entry.onClick) else Modifier,
                        leadingContent = { Icon(entry.icon, contentDescription = null) },
                        headlineContent = { Text(entry.title) },
                        supportingContent = {
                            Text(
                                if (entry.availability != null) "${entry.description}\n${entry.availability}" else entry.description,
                            )
                        },
                    )
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item(key = "about") {
                ListItem(
                    leadingContent = { Icon(Icons.Filled.Info, contentDescription = null) },
                    headlineContent = { Text("About SpendSense $versionName") },
                    supportingContent = {
                        Text(
                            "No internet permission: your data cannot leave this phone.\n" +
                                "Database encrypted with SQLCipher; key protected by Android Keystore.\n" +
                                "Excluded from cloud backup and device transfer.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                )
            }
        }
    }
}
