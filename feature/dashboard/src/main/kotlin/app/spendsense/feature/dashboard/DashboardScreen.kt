package app.spendsense.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.component.LabelValueRow
import app.spendsense.core.ui.component.SectionCard
import app.spendsense.core.ui.format.MoneyFormat
import app.spendsense.core.ui.theme.FinanceColors
import app.spendsense.core.ui.theme.SpendSenseTheme
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DashboardScreen(
    contentPadding: PaddingValues,
    onManageAccounts: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DashboardContent(state, contentPadding, onManageAccounts)
}

@Composable
internal fun DashboardContent(state: DashboardUiState, contentPadding: PaddingValues, onManageAccounts: () -> Unit = {}) {
    when (state) {
        DashboardUiState.Loading -> Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        is DashboardUiState.Failed -> Box(Modifier.fillMaxSize().padding(contentPadding)) {
            EmptyState(
                title = "Your data could not be opened",
                message = "${state.reason}\nNothing has been changed or deleted.",
            )
        }
        is DashboardUiState.Ready -> ReadyContent(state, contentPadding, onManageAccounts)
    }
}

@Composable
private fun ReadyContent(state: DashboardUiState.Ready, contentPadding: PaddingValues, onManageAccounts: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val incomeColor = if (dark) FinanceColors.IncomeDark else FinanceColors.Income
    val expenseColor = if (dark) FinanceColors.ExpenseDark else FinanceColors.Expense
    val monthName = state.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 88.dp, // room for the Add button
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(title = monthName) {
                LabelValueRow("Income", MoneyFormat.format(state.incomeMinor), valueColor = incomeColor)
                LabelValueRow("Spending", MoneyFormat.format(state.netSpendingMinor), valueColor = expenseColor)
                HorizontalDivider()
                LabelValueRow("Saved", MoneyFormat.format(state.savedMinor), emphasise = true)
                state.savingsRateBasisPoints?.let { bp ->
                    Text(
                        "Savings rate ${"%.1f".format(Locale.ROOT, bp / 100.0)}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (state.transactionCount == 0) {
            item {
                EmptyState(
                    title = "No transactions this month",
                    message = "Tap + to add an expense or income. Adding transactions arrives in the next build.",
                )
            }
        }
        item {
            SectionCard(title = "Accounts") {
                state.accounts.forEach { row ->
                    LabelValueRow(
                        label = row.name,
                        value = if (row.type.isLiability && row.balanceMinor < 0) {
                            "Owe ${MoneyFormat.format(-row.balanceMinor)}"
                        } else {
                            MoneyFormat.format(row.balanceMinor)
                        },
                    )
                }
                HorizontalDivider()
                LabelValueRow("Net worth", MoneyFormat.format(state.netWorthMinor), emphasise = true)
                TextButton(onClick = onManageAccounts) { Text("Manage accounts") }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DashboardPreview() {
    SpendSenseTheme(dynamicColor = false) {
        DashboardContent(
            DashboardUiState.Ready(
                month = YearMonth.of(2026, 11),
                incomeMinor = 8_000_000,
                netSpendingMinor = 3_245_050,
                savedMinor = 4_754_950,
                savingsRateBasisPoints = 5_943,
                accounts = listOf(
                    AccountRow(1, "Cash", AccountType.CASH, 250_000),
                    AccountRow(2, "HDFC Savings", AccountType.SAVINGS, 12_500_000),
                    AccountRow(3, "ICICI Card", AccountType.CREDIT_CARD, -1_800_000),
                ),
                netWorthMinor = 10_950_000,
                transactionCount = 42,
            ),
            PaddingValues(),
        )
    }
}
