package app.spendsense.feature.transactions.history

import app.spendsense.core.ui.transactions.AmountStyle
import app.spendsense.core.ui.transactions.DayGroup
import app.spendsense.core.ui.transactions.RowBuilder
import app.spendsense.core.ui.transactions.TypeFilter
import app.spendsense.core.ui.transactions.groupByDay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.format.MoneyFormat
import app.spendsense.core.ui.theme.FinanceColors
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TransactionsScreen(
    contentPadding: PaddingValues,
    onOpenTransaction: (Long) -> Unit,
    viewModel: TransactionsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TransactionsContent(
        state = state,
        contentPadding = contentPadding,
        onQueryChange = viewModel::onQueryChange,
        onFilterChange = viewModel::onFilterChange,
        onPreviousMonth = viewModel::previousMonth,
        onNextMonth = viewModel::nextMonth,
        onOpenTransaction = onOpenTransaction,
    )
}

@Composable
internal fun TransactionsContent(
    state: TransactionsUiState,
    contentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onFilterChange: (TypeFilter) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenTransaction: (Long) -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val outColor = if (dark) FinanceColors.ExpenseDark else FinanceColors.Expense
    val inColor = if (dark) FinanceColors.IncomeDark else FinanceColors.Income
    val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())

    LazyColumn(
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        ),
    ) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Search merchant, description or note") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = if (state.query.isNotEmpty()) {
                        { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") } }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!state.isSearching) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPreviousMonth) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                        }
                        Text(
                            state.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onNextMonth, enabled = !state.isCurrentMonth) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TypeFilter.entries.forEach { filter ->
                        FilterChip(selected = state.filter == filter, onClick = { onFilterChange(filter) }, label = { Text(filter.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Out ${MoneyFormat.format(state.moneyOutMinor)}", color = outColor, style = MaterialTheme.typography.bodyMedium)
                    Text("In ${MoneyFormat.format(state.moneyInMinor)}", color = inColor, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (!state.isLoading && state.groups.isEmpty()) {
            item {
                EmptyState(
                    title = if (state.isSearching) "No matches" else "No transactions",
                    message = if (state.isSearching) "Try a different word." else "Tap + to add an expense or income.",
                )
            }
        }

        state.groups.forEach { group ->
            item(key = "day-${group.date}") {
                Text(
                    group.date.format(dayFormat),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(group.rows, key = { it.id }) { row ->
                ListItem(
                    modifier = Modifier.clickable { onOpenTransaction(row.id) },
                    leadingContent = {
                        Box(
                            Modifier.size(12.dp).background(
                                color = row.categoryColor?.let { Color(it) } ?: MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            ),
                        )
                    },
                    headlineContent = { Text(row.title, maxLines = 1) },
                    supportingContent = {
                        Text(if (row.isPending) "Needs review · ${row.subtitle}" else row.subtitle, maxLines = 1)
                    },
                    trailingContent = {
                        val (text, color) = when (row.amountStyle) {
                            AmountStyle.OUT -> "−${MoneyFormat.format(row.amountMinor)}" to outColor
                            AmountStyle.IN -> "+${MoneyFormat.format(row.amountMinor)}" to inColor
                            AmountStyle.MOVED -> MoneyFormat.format(row.amountMinor) to MaterialTheme.colorScheme.onSurface
                        }
                        Text(text, color = color, fontWeight = FontWeight.SemiBold)
                    },
                )
            }
        }
    }
}
