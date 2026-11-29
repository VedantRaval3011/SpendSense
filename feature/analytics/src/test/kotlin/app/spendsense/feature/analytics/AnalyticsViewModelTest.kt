package app.spendsense.feature.analytics

import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.usecase.ObserveMonthlyTrendUseCase
import app.spendsense.core.domain.usecase.ObservePendingCountUseCase
import app.spendsense.core.domain.usecase.ObservePeriodSummaryUseCase
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.assertEquals

class AnalyticsViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ist)
    private val transactions = FakeTransactionRepository()
    private val categories = FakeCategoryRepository(
        listOf(
            Category(1, "Food", CategoryKind.EXPENSE, "restaurant", 0xFFE5734B),
            Category(2, "Travel", CategoryKind.EXPENSE, "flight", 0xFF29B6F6),
            Category(3, "Salary", CategoryKind.INCOME, "payments", 0xFF2E7D32),
        ),
    )
    private var n = 0

    private suspend fun add(type: TransactionType, rupees: Long, at: String, category: Long? = null, status: TransactionStatus = TransactionStatus.CONFIRMED) {
        transactions.insert(
            Transaction(0, type, type.allowedDirections.first(), Money(rupees * 100), Instant.parse(at), accountId = 1, categoryId = category, status = status),
            NewSource(SourceType.MANUAL, "f${n++}"),
        )
    }

    private fun viewModel() = AnalyticsViewModel(
        ObservePeriodSummaryUseCase(transactions),
        ObserveMonthlyTrendUseCase(transactions),
        ObservePendingCountUseCase(transactions),
        categories,
        clock,
        ist,
    )

    @Test
    fun breaksDownTheMonthAndShowsTheTrend() = runTest(UnconfinedTestDispatcher()) {
        add(TransactionType.INCOME, 80_000, "2026-11-01T05:00:00Z", category = 3)
        add(TransactionType.EXPENSE, 6_000, "2026-11-10T05:00:00Z", category = 1)
        add(TransactionType.EXPENSE, 4_000, "2026-11-11T05:00:00Z", category = 2)
        add(TransactionType.EXPENSE, 9_000, "2026-11-12T05:00:00Z", category = 2, status = TransactionStatus.PENDING_REVIEW)
        add(TransactionType.EXPENSE, 3_000, "2026-10-12T05:00:00Z", category = 1)

        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        val state = vm.uiState.filter { !it.isLoading }.first()

        assertEquals(1_000_000L, state.totals!!.netSpendingMinor)
        assertEquals(listOf("Food" to 6_000L, "Travel" to 4_000L), state.spending!!.shares.map { it.name to it.shareBasisPoints })
        assertEquals(listOf("Salary"), state.income!!.shares.map { it.name })
        assertEquals(1, state.pendingCount)
        assertEquals(6, state.trend.size)
        assertEquals(YearMonth.of(2026, 11), state.trend.last().month)
        assertEquals(300_000L, state.trend[4].totals.netSpendingMinor)

        vm.previousMonth()
        assertEquals(YearMonth.of(2026, 10), vm.uiState.value.month)
        assertEquals(listOf("Food"), vm.uiState.value.spending!!.shares.map { it.name })
        vm.nextMonth()
        vm.nextMonth()
        assertEquals(YearMonth.of(2026, 11), vm.uiState.value.month, "can't go past the current month")
    }

    @Test
    fun percentagesFormatWithOneDecimal() {
        assertEquals("33.3%", percent(3_333))
        assertEquals("100.0%", percent(10_000))
    }
}
