package app.spendsense.foundation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.BuildConfig
import app.spendsense.ui.theme.SpendSenseTheme

@Composable
fun FoundationScreen(viewModel: FoundationViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    FoundationContent(state)
}

@Composable
internal fun FoundationContent(state: FoundationUiState) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("SpendSense", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Foundation build ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))

            when (state) {
                FoundationUiState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text("Opening encrypted database…", Modifier.padding(start = 12.dp))
                }
                is FoundationUiState.Failed -> StatusCard(
                    title = "Database could not be opened",
                    lines = listOf(state.reason, "Your data has not been changed."),
                    isError = true,
                )
                is FoundationUiState.Ready -> StatusCard(
                    title = "Encrypted database ready",
                    lines = listOf(
                        "Categories: ${state.categoryCount}",
                        "Accounts: ${state.accountCount}",
                        "Transactions: ${state.transactionCount}",
                        "Waiting for review: ${state.reviewCount}",
                    ),
                )
            }

            StatusCard(
                title = "Privacy",
                lines = listOf(
                    "No internet permission: data cannot leave this phone",
                    "Database encrypted with SQLCipher, key held in Android Keystore",
                    "Excluded from cloud backup and device transfer",
                ),
            )
            StatusCard(
                title = "Not in this build yet",
                lines = listOf(
                    "SMS and notification capture (no permissions requested)",
                    "Dashboard, transactions, categories and accounts screens",
                ),
            )
        }
    }
}

@Composable
private fun StatusCard(title: String, lines: List<String>, isError: Boolean = false) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (isError) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FoundationPreview() {
    SpendSenseTheme(dynamicColor = false) {
        FoundationContent(FoundationUiState.Ready(categoryCount = 24, accountCount = 1, transactionCount = 0, reviewCount = 0))
    }
}
