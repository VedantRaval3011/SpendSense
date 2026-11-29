package app.spendsense.feature.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.component.LabelValueRow
import app.spendsense.core.ui.component.SectionCard
import app.spendsense.core.ui.component.ShareBar
import app.spendsense.core.ui.transactions.AmountStyle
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
    onOpenTransaction: (Long) -> Unit,
    onSeeAllTransactions: () -> Unit,
    onSeeAnalytics: () -> Unit,
    onOpenReview: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DashboardContent(state, contentPadding, DashboardActions(onManageAccounts, onOpenTransaction, onSeeAllTransactions, onSeeAnalytics, onOpenReview))
}

internal data class DashboardActions(
    val onManageAccounts: () -> Unit = {},
    val onOpenTransaction: (Long) -> Unit = {},
    val onSeeAllTransactions: () -> Unit = {},
    val onSeeAnalytics: () -> Unit = {},
    val onOpenReview: () -> Unit = {},
)

@Composable
internal fun DashboardContent(state: DashboardUiState, contentPadding: PaddingValues, actions: DashboardActions = DashboardActions()) {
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
        is DashboardUiState.Ready -> ReadyContent(state, contentPadding, actions)
    }
}

@Composable
private fun ReadyContent(state: DashboardUiState.Ready, contentPadding: PaddingValues, actions: DashboardActions) {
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
        if (state.pendingReviews > 0) {
            item(key = "review") {
                Card(
                    onClick = actions.onOpenReview,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            if (state.pendingReviews == 1) "1 transaction to review" else "${state.pendingReviews} transactions to review",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            "Not counted below until you confirm",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }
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
                    message = "Tap + to add an expense or income.",
                )
            }
        }
        if (state.topCategories.isNotEmpty()) {
            item {
                SectionCard(title = "Top spending") {
                    val total = state.netSpendingMinor.coerceAtLeast(1)
                    state.topCategories.forEach { share ->
                        val color = share.colorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.outline
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LabelValueRow(share.name, MoneyFormat.format(share.amountMinor))
                            ShareBar((share.amountMinor.toFloat() / total).coerceIn(0f, 1f), color)
                        }
                    }
                    TextButton(onClick = actions.onSeeAnalytics) { Text("See all categories") }
                }
            }
        }
        if (state.recent.isNotEmpty()) {
            item {
                SectionCard(title = "Recent transactions") {
                    state.recent.forEach { row ->
                        Row(
                            Modifier.fillMaxWidth().clickable { actions.onOpenTransaction(row.id) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(row.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                Text(
                                    row.date.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) + " · " + row.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            val (text, color) = when (row.amountStyle) {
                                AmountStyle.OUT -> "\u2212${MoneyFormat.format(row.amountMinor)}" to expenseColor
                                AmountStyle.IN -> "+${MoneyFormat.format(row.amountMinor)}" to incomeColor
                                AmountStyle.MOVED -> MoneyFormat.format(row.amountMinor) to MaterialTheme.colorScheme.onSurface
                            }
                            Text(text, color = color, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    TextButton(onClick = actions.onSeeAllTransactions) { Text("See all transactions") }
                }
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
                TextButton(onClick = actions.onManageAccounts) { Text("Manage accounts") }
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
