package app.spendsense.feature.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.accounting.CategoryBreakdown
import app.spendsense.core.domain.accounting.PeriodTotals
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.usecase.MonthTotals
import app.spendsense.core.domain.usecase.ObserveMonthlyTrendUseCase
import app.spendsense.core.domain.usecase.ObservePendingCountUseCase
import app.spendsense.core.domain.usecase.ObservePeriodSummaryUseCase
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

data class AnalyticsUiState(
    val month: YearMonth,
    val isCurrentMonth: Boolean = true,
    val totals: PeriodTotals? = null,
    val spending: CategoryBreakdown? = null,
    val income: CategoryBreakdown? = null,
    val trend: List<MonthTotals> = emptyList(),
    /** Detections in this month still waiting for review; not included in the numbers. */
    val pendingCount: Int = 0,
    val transactionCount: Int = 0,
) {
    val isLoading: Boolean get() = totals == null
}

@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    private val summary: ObservePeriodSummaryUseCase,
    private val trend: ObserveMonthlyTrendUseCase,
    private val pending: ObservePendingCountUseCase,
    private val categories: CategoryRepository,
    clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    private val currentMonth = YearMonth.now(clock.withZone(zone))
    private val month = MutableStateFlow(currentMonth)

    val uiState: StateFlow<AnalyticsUiState> = month.flatMapLatest { selected ->
        val period = Period.month(selected, zone)
        combine(
            summary(period),
            trend(selected, TREND_MONTHS, zone),
            pending(period.start, period.end),
            categories.observeAllCategories(),
            categories.observeAllSubcategories(),
        ) { s, months, pendingCount, categoryList, subcategoryList ->
            AnalyticsUiState(
                month = selected,
                isCurrentMonth = selected == currentMonth,
                totals = s.totals,
                spending = CategoryBreakdown.from(s.spendingByCategory, categoryList, subcategoryList),
                income = CategoryBreakdown.from(s.incomeByCategory, categoryList, subcategoryList),
                trend = months,
                pendingCount = pendingCount,
                transactionCount = s.transactionCount,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUiState(currentMonth))

    fun previousMonth() = month.update { it.minusMonths(1) }
    fun nextMonth() = month.update { if (it < currentMonth) it.plusMonths(1) else it }

    companion object {
        const val TREND_MONTHS = 6
    }
}
