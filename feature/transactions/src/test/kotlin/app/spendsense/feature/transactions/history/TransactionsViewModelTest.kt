package app.spendsense.feature.transactions.history

import app.spendsense.core.ui.transactions.AmountStyle
import app.spendsense.core.ui.transactions.DayGroup
import app.spendsense.core.ui.transactions.RowBuilder
import app.spendsense.core.ui.transactions.TypeFilter
import app.spendsense.core.ui.transactions.groupByDay

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.testing.FakeAccountRepository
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

class TransactionsViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ist)
    private val cash = Account(1, "Cash", AccountType.CASH)
    private val bank = Account(2, "HDFC", AccountType.SAVINGS)
    private val transactions = FakeTransactionRepository()
    private var n = 0

    private suspend fun add(type: TransactionType, rupees: Long, at: String, merchant: String? = null, counter: Long? = null, status: TransactionStatus = TransactionStatus.CONFIRMED, direction: Direction = type.allowedDirections.first()) {
        transactions.insert(
            Transaction(0, type, direction, Money(rupees * 100), Instant.parse(at), accountId = 1, counterAccountId = counter, merchantName = merchant, status = status),
            NewSource(SourceType.MANUAL, "f${n++}"),
        )
    }

    private fun viewModel() = TransactionsViewModel(transactions, FakeAccountRepository(listOf(cash, bank), transactions), FakeCategoryRepository(), clock, ist)

    @Test
    fun showsTheCurrentMonthWithTotalsAndFilters() = runTest(UnconfinedTestDispatcher()) {
        add(TransactionType.EXPENSE, 250, "2026-11-28T10:00:00Z", merchant = "Swiggy")
        add(TransactionType.INCOME, 80_000, "2026-11-01T05:00:00Z", merchant = "Acme")
        add(TransactionType.TRANSFER, 2_000, "2026-11-10T05:00:00Z", counter = 2)
        add(TransactionType.EXPENSE, 999, "2026-11-12T05:00:00Z", status = TransactionStatus.PENDING_REVIEW)
        add(TransactionType.EXPENSE, 100, "2026-10-31T17:00:00Z") // 31 Oct 22:30 IST

        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        val state = vm.uiState.filter { !it.isLoading }.first()

        assertEquals(YearMonth.of(2026, 11), state.month)
        assertEquals(4, state.groups.sumOf { it.rows.size })
        assertEquals(25_000L, state.moneyOutMinor, "pending and transfers are not money out")
        assertEquals(8_000_000L, state.moneyInMinor)

        vm.onFilterChange(TypeFilter.TRANSFERS)
        assertEquals(listOf("Cash → HDFC"), vm.uiState.value.groups.flatMap { it.rows }.map { it.subtitle })
    }

    @Test
    fun monthNavigationStopsAtTheCurrentMonth() = runTest(UnconfinedTestDispatcher()) {
        add(TransactionType.EXPENSE, 100, "2026-10-31T17:00:00Z")
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }

        vm.nextMonth()
        assertEquals(YearMonth.of(2026, 11), vm.uiState.value.month)
        vm.previousMonth()
        assertEquals(YearMonth.of(2026, 10), vm.uiState.value.month)
        assertEquals(1, vm.uiState.value.groups.sumOf { it.rows.size })
    }

    @Test
    fun searchLooksAcrossAllMonths() = runTest(UnconfinedTestDispatcher()) {
        add(TransactionType.EXPENSE, 100, "2026-01-05T05:00:00Z", merchant = "Swiggy")
        add(TransactionType.EXPENSE, 200, "2026-11-05T05:00:00Z", merchant = "swiggy instamart")
        add(TransactionType.EXPENSE, 300, "2026-11-06T05:00:00Z", merchant = "Metro")
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }

        vm.onQueryChange("swiggy")
        val state = vm.uiState.value
        assertEquals(true, state.isSearching)
        assertEquals(2, state.groups.sumOf { it.rows.size })
    }
}
