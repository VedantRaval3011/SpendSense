package app.spendsense.feature.analytics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.accounting.CategoryBreakdown
import app.spendsense.core.domain.accounting.PeriodTotals
import app.spendsense.core.domain.usecase.MonthTotals
import app.spendsense.core.ui.component.BarGroup
import app.spendsense.core.ui.component.ChartSlice
import app.spendsense.core.ui.component.DonutChart
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.component.GroupedBarChart
import app.spendsense.core.ui.component.LabelValueRow
import app.spendsense.core.ui.component.LegendItem
import app.spendsense.core.ui.component.SectionCard
import app.spendsense.core.ui.component.ShareBar
import app.spendsense.core.ui.format.MoneyFormat
import app.spendsense.core.ui.theme.FinanceColors
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AnalyticsScreen(contentPadding: PaddingValues, viewModel: AnalyticsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AnalyticsContent(state, contentPadding, viewModel::previousMonth, viewModel::nextMonth)
}

internal fun percent(basisPoints: Long): String = "%.1f%%".format(Locale.ROOT, basisPoints / 100.0)

@Composable
internal fun AnalyticsContent(state: AnalyticsUiState, contentPadding: PaddingValues, onPrevious: () -> Unit, onNext: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val incomeColor = if (dark) FinanceColors.IncomeDark else FinanceColors.Income
    val expenseColor = if (dark) FinanceColors.ExpenseDark else FinanceColors.Expense

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month") }
                Text(
                    state.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onNext, enabled = !state.isCurrentMonth) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
        }

        val totals = state.totals
        if (totals == null) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }

        if (state.pendingCount > 0) {
            item {
                Text(
                    "${state.pendingCount} detected transaction(s) this month are waiting for review and are not included below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }

        item { IncomeVsSpending(totals, incomeColor, expenseColor) }
        item { SpendingByCategory(state.spending) }
        item { Trend(state.trend, incomeColor, expenseColor) }
        item { IncomeByCategory(state.income, incomeColor) }
    }
}

@Composable
private fun IncomeVsSpending(totals: PeriodTotals, incomeColor: Color, expenseColor: Color) {
    SectionCard(title = "Income vs spending") {
        LabelValueRow("Income", MoneyFormat.format(totals.incomeMinor), valueColor = incomeColor)
        LabelValueRow("Spending", MoneyFormat.format(totals.netSpendingMinor), valueColor = expenseColor)
        if (totals.refundsMinor > 0) {
            Text(
                "Spending is after ${MoneyFormat.format(totals.refundsMinor)} of refunds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider()
        LabelValueRow("Saved", MoneyFormat.format(totals.savedMinor), emphasise = true)
        LabelValueRow("Savings rate", totals.savingsRateBasisPoints?.let(::percent) ?: "No income this month")

        val moved = listOf(
            "Transfers between your accounts" to totals.transfersMinor,
            "Card bill payments" to totals.creditCardPaymentsMinor,
            "Loan repayments" to totals.loanRepaymentsMinor,
            "Sent to people" to totals.sentToPeopleMinor,
            "Received from people" to totals.receivedFromPeopleMinor,
        ).filter { it.second > 0 }
        if (moved.isNotEmpty()) {
            HorizontalDivider()
            Text("Not counted as income or spending", style = MaterialTheme.typography.labelLarge)
            moved.forEach { (label, amount) -> LabelValueRow(label, MoneyFormat.format(amount)) }
        }
    }
}

@Composable
private fun SpendingByCategory(breakdown: CategoryBreakdown?) {
    SectionCard(title = "Spending by category") {
        if (breakdown == null || breakdown.shares.isEmpty()) {
            EmptyState("No spending this month", "Expenses you add will be broken down here.")
            return@SectionCard
        }
        val fallback = MaterialTheme.colorScheme.outline
        val slices = breakdown.shares.map { ChartSlice(it.amountMinor, it.colorArgb?.let { c -> Color(c) } ?: fallback) }
        val description = "Spending by category: " + breakdown.shares.joinToString { "${it.name} ${percent(it.shareBasisPoints)}" }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            DonutChart(slices = slices, description = description) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Total", style = MaterialTheme.typography.labelMedium)
                    Text(MoneyFormat.format(breakdown.totalMinor, showPaise = false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
        breakdown.shares.forEach { share ->
            val key = share.categoryId?.toString() ?: "none"
            val color = share.colorArgb?.let { Color(it) } ?: fallback
            Column(
                Modifier.fillMaxWidth().clickable(enabled = share.subcategories.isNotEmpty()) {
                    expanded = if (key in expanded) expanded - key else expanded + key
                },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LegendItem(color, share.name, Modifier.weight(1f))
                    Text(percent(share.shareBasisPoints), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("  ${MoneyFormat.format(share.amountMinor)}", fontWeight = FontWeight.SemiBold)
                }
                ShareBar(share.shareBasisPoints / 10_000f, color)
                if (key in expanded) {
                    share.subcategories.forEach { sub ->
                        LabelValueRow("    ${sub.name}", MoneyFormat.format(sub.amountMinor))
                    }
                } else if (share.subcategories.isNotEmpty()) {
                    Text(
                        "Tap to see ${share.subcategories.size} subcategories",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (breakdown.netRefundsMinor > 0) {
            Text(
                "Refunds larger than spending in some categories: ${MoneyFormat.format(breakdown.netRefundsMinor)} (not shown in the chart).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Trend(trend: List<MonthTotals>, incomeColor: Color, expenseColor: Color) {
    SectionCard(title = "Last ${trend.size} months") {
        val labelFormat = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
        val groups = trend.map { BarGroup(it.month.format(labelFormat), listOf(it.totals.incomeMinor, it.totals.netSpendingMinor.coerceAtLeast(0))) }
        val description = "Income and spending by month: " + trend.joinToString {
            "${it.month.format(labelFormat)} income ${MoneyFormat.format(it.totals.incomeMinor, showPaise = false)}, spending ${MoneyFormat.format(it.totals.netSpendingMinor, showPaise = false)}"
        }
        GroupedBarChart(groups = groups, colors = listOf(incomeColor, expenseColor), description = description)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendItem(incomeColor, "Income")
            LegendItem(expenseColor, "Spending")
        }
        val withIncome = trend.filter { it.totals.incomeMinor > 0 }
        if (withIncome.isNotEmpty()) {
            val avgSaved = withIncome.sumOf { it.totals.savedMinor } / withIncome.size
            Text(
                "Average saved in months with income: ${MoneyFormat.format(avgSaved)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun IncomeByCategory(breakdown: CategoryBreakdown?, incomeColor: Color) {
    SectionCard(title = "Income by category") {
        if (breakdown == null || breakdown.shares.isEmpty()) {
            Text("No income recorded this month.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        breakdown.shares.forEach { share ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row {
                    Text(share.name, modifier = Modifier.weight(1f))
                    Text(MoneyFormat.format(share.amountMinor), fontWeight = FontWeight.SemiBold)
                }
                ShareBar(share.shareBasisPoints / 10_000f, share.colorArgb?.let { Color(it) } ?: incomeColor)
            }
        }
    }
}

