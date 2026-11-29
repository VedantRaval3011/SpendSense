package app.spendsense.feature.dashboard

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.usecase.ObserveAccountsUseCase
import app.spendsense.core.domain.usecase.ObservePeriodSummaryUseCase
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.MainDispatcherRule
import dagger.Lazy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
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
import kotlin.test.assertIs

class DashboardViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    // 30 Nov 2026, 20:00 UTC = 1 Dec 2026, 01:30 in India: the dashboard must show December.
    private val clock = Clock.fixed(Instant.parse("2026-11-30T20:00:00Z"), ist)
    private val cash = Account(1, "Cash", AccountType.CASH)
    private val card = Account(2, "Card", AccountType.CREDIT_CARD)
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(cash, card), transactions)

    private fun viewModel() = DashboardViewModel(
        summary = Lazy { ObservePeriodSummaryUseCase(transactions) },
        accounts = Lazy { ObserveAccountsUseCase(accounts) },
        categories = Lazy { FakeCategoryRepository() },
        transactions = Lazy { transactions },
        reviews = Lazy { FakeReviewRepository(transactions) },
        clock = clock,
        zone = ist,
        ioDispatcher = mainRule.dispatcher,
    )

    private suspend fun add(type: TransactionType, rupees: Long, account: Account, at: String) {
        transactions.insert(
            Transaction(0, type, type.allowedDirections.first(), Money(rupees * 100), Instant.parse(at), account.id),
            NewSource(SourceType.MANUAL, "fp-$rupees-$at"),
        )
    }

    @Test
    fun showsTheCurrentMonthInTheUsersTimeZone() = runTest(UnconfinedTestDispatcher()) {
        add(TransactionType.INCOME, 50_000, cash, "2026-11-30T19:00:00Z") // 1 Dec 00:30 IST
        add(TransactionType.EXPENSE, 10_000, cash, "2026-11-30T18:00:00Z") // 30 Nov 23:30 IST
        add(TransactionType.EXPENSE, 2_000, card, "2026-12-02T10:00:00Z")

        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        val state = vm.uiState.filterIsInstance<DashboardUiState.Ready>().first()

        assertEquals(YearMonth.of(2026, 12), state.month)
        assertEquals(5_000_000L, state.incomeMinor)
        assertEquals(200_000L, state.netSpendingMinor)
        assertEquals(4_800_000L, state.savedMinor)
        assertEquals(9_600L, state.savingsRateBasisPoints)
        assertEquals(2, state.transactionCount)
        assertEquals(-200_000L, state.accounts.first { it.id == card.id }.balanceMinor)
        assertEquals(4_000_000L - 200_000L, state.netWorthMinor)
        assertEquals(3, state.recent.size, "recent shows the latest across months")
        assertEquals(listOf("Uncategorised"), state.topCategories.map { it.name })
    }

    @Test
    fun databaseFailureIsShownNotThrown() = runTest(UnconfinedTestDispatcher()) {
        val vm = DashboardViewModel(
            summary = Lazy { error("Database key could not be decrypted") },
            accounts = Lazy { ObserveAccountsUseCase(accounts) },
            categories = Lazy { FakeCategoryRepository() },
            transactions = Lazy { transactions },
            reviews = Lazy { FakeReviewRepository(transactions) },
            clock = clock,
            zone = ist,
            ioDispatcher = mainRule.dispatcher,
        )
        backgroundScope.launch { vm.uiState.collect {} }
        val state = vm.uiState.filterIsInstance<DashboardUiState.Failed>().first()
        assertIs<DashboardUiState.Failed>(state)
        assertEquals("Database key could not be decrypted", state.reason)
    }
}
