package app.spendsense.feature.transactions.history

import app.spendsense.core.ui.transactions.AmountStyle
import app.spendsense.core.ui.transactions.DayGroup
import app.spendsense.core.ui.transactions.RowBuilder
import app.spendsense.core.ui.transactions.TypeFilter
import app.spendsense.core.ui.transactions.groupByDay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.domain.usecase.Period
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class TransactionsUiState(
    val month: YearMonth,
    val isCurrentMonth: Boolean,
    val query: String = "",
    val filter: TypeFilter = TypeFilter.ALL,
    val groups: List<DayGroup> = emptyList(),
    /** Sum of rows shown as money out / in (pending detections excluded). */
    val moneyOutMinor: Long = 0,
    val moneyInMinor: Long = 0,
    val isLoading: Boolean = true,
) {
    val isSearching: Boolean get() = query.isNotBlank()
}

private data class Query(val month: YearMonth, val text: String, val filter: TypeFilter)

@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    private val currentMonth = YearMonth.now(clock.withZone(zone))
    private val query = MutableStateFlow(Query(currentMonth, "", TypeFilter.ALL))

    val uiState: StateFlow<TransactionsUiState> = query.flatMapLatest { q ->
        val source = if (q.text.isBlank()) {
            val period = Period.month(q.month, zone)
            transactions.observeBetween(period.start, period.end)
        } else {
            transactions.search(q.text.trim())
        }
        combine(
            source,
            accounts.observeAccounts(includeArchived = true),
            categories.observeAllCategories(),
            categories.observeAllSubcategories(),
        ) { list, accountList, categoryList, subcategoryList ->
            val builder = RowBuilder(accountList, categoryList, subcategoryList, zone)
            val rows = list.filter { it.type in q.filter.types }.map(builder::build)
            val counted = rows.filterNot { it.isPending }
            TransactionsUiState(
                month = q.month,
                isCurrentMonth = q.month == currentMonth,
                query = q.text,
                filter = q.filter,
                groups = groupByDay(rows),
                moneyOutMinor = counted.filter { it.amountStyle == AmountStyle.OUT }.sumOf { it.amountMinor },
                moneyInMinor = counted.filter { it.amountStyle == AmountStyle.IN }.sumOf { it.amountMinor },
                isLoading = false,
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TransactionsUiState(month = currentMonth, isCurrentMonth = true),
    )

    fun onQueryChange(text: String) = query.update { it.copy(text = text.take(MAX_QUERY)) }
    fun onFilterChange(filter: TypeFilter) = query.update { it.copy(filter = filter) }
    fun previousMonth() = query.update { it.copy(month = it.month.minusMonths(1)) }

    /** Future months hold nothing, so navigation stops at the current month. */
    fun nextMonth() = query.update { if (it.month < currentMonth) it.copy(month = it.month.plusMonths(1)) else it }

    private companion object {
        const val MAX_QUERY = 60
    }
}
