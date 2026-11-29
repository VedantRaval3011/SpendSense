package app.spendsense.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.accounting.CategoryBreakdown
import app.spendsense.core.domain.accounting.CategoryShare
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.ReviewRepository
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.ui.transactions.RowBuilder
import app.spendsense.core.ui.transactions.TransactionRow
import app.spendsense.core.domain.usecase.ObserveAccountsUseCase
import app.spendsense.core.domain.usecase.ObservePeriodSummaryUseCase
import app.spendsense.core.domain.usecase.Period
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class AccountRow(val id: Long, val name: String, val type: AccountType, val balanceMinor: Long)

sealed interface DashboardUiState {
    data object Loading : DashboardUiState

    data class Ready(
        val month: YearMonth,
        val incomeMinor: Long,
        val netSpendingMinor: Long,
        val savedMinor: Long,
        /** Basis points (2550 = 25.5%), or null when there is no income this month. */
        val savingsRateBasisPoints: Long?,
        val accounts: List<AccountRow>,
        val netWorthMinor: Long,
        val transactionCount: Int,
        val topCategories: List<CategoryShare> = emptyList(),
        val recent: List<TransactionRow> = emptyList(),
        /** Detected transactions waiting for the user; not in any total above. */
        val pendingReviews: Int = 0,
    ) : DashboardUiState

    data class Failed(val reason: String) : DashboardUiState
}

@HiltViewModel
class DashboardViewModel internal constructor(
    summary: Lazy<ObservePeriodSummaryUseCase>,
    accounts: Lazy<ObserveAccountsUseCase>,
    categories: Lazy<CategoryRepository>,
    transactions: Lazy<TransactionRepository>,
    reviews: Lazy<ReviewRepository>,
    clock: Clock,
    zone: ZoneId,
    ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    // Lazy dependencies: the encrypted database opens off the main thread, and a failure to
    // open it is shown on screen rather than crashing the app.
    @Inject
    constructor(
        summary: Lazy<ObservePeriodSummaryUseCase>,
        accounts: Lazy<ObserveAccountsUseCase>,
        categories: Lazy<CategoryRepository>,
        transactions: Lazy<TransactionRepository>,
        reviews: Lazy<ReviewRepository>,
        clock: Clock,
        zone: ZoneId,
    ) : this(summary, accounts, categories, transactions, reviews, clock, zone, Dispatchers.IO)

    private val month = YearMonth.now(clock.withZone(zone))

    val uiState: StateFlow<DashboardUiState> = flow<DashboardUiState> {
        emitAll(
            combine(
                summary.get().invoke(Period.month(month, zone)),
                accounts.get().invoke(includeArchived = true),
                categories.get().observeAllCategories(),
                categories.get().observeAllSubcategories(),
                transactions.get().observeRecent(RECENT_COUNT),
            ) { monthSummary, allAccounts, categoryList, subcategoryList, recentList ->
                val overview = allAccounts.copy(accounts = allAccounts.accounts.filterNot { it.account.isArchived })
                val rows = RowBuilder(allAccounts.accounts.map { it.account }, categoryList, subcategoryList, zone)
                DashboardUiState.Ready(
                    month = month,
                    incomeMinor = monthSummary.totals.incomeMinor,
                    netSpendingMinor = monthSummary.totals.netSpendingMinor,
                    savedMinor = monthSummary.totals.savedMinor,
                    savingsRateBasisPoints = monthSummary.totals.savingsRateBasisPoints,
                    accounts = overview.accounts.map { AccountRow(it.account.id, it.account.name, it.account.type, it.balanceMinor) },
                    netWorthMinor = overview.netWorthMinor,
                    transactionCount = monthSummary.transactionCount,
                    topCategories = CategoryBreakdown.from(monthSummary.spendingByCategory, categoryList, subcategoryList)
                        .shares.take(TOP_CATEGORIES),
                    recent = recentList.map(rows::build),
                )
            }.combine(reviews.get().observeOpenCount()) { ready, pending -> ready.copy(pendingReviews = pending) },
        )
    }
        .flowOn(ioDispatcher)
        .catch { emit(DashboardUiState.Failed(it.message ?: it::class.java.simpleName)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState.Loading)

    private companion object {
        const val RECENT_COUNT = 5
        const val TOP_CATEGORIES = 3
    }
}
