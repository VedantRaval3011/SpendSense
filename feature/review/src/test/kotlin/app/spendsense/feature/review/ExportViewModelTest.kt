package app.spendsense.feature.review

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.usecase.ExportTransactionsUseCase
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ExportViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-30T06:00:00Z"), ist)
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(Account(1, "HDFC", AccountType.SAVINGS)), transactions)
    private fun vm() = ExportViewModel(ExportTransactionsUseCase(transactions, accounts, FakeCategoryRepository(), ist), clock, ist)

    private suspend fun add(day: Int) = transactions.insert(
        Transaction(0, TransactionType.EXPENSE, Direction.DEBIT, Money(24_900), Instant.parse("2026-11-%02dT06:00:00Z".format(day)), accountId = 1, merchantName = "Swiggy"),
        NewSource(type = SourceType.MANUAL, fingerprint = "m$day"),
    )

    @Test
    fun exportIsPreparedThenSavedWhereTheUserChooses() = runTest(UnconfinedTestDispatcher()) {
        add(3); add(20)
        val vm = vm()
        vm.setRange(ExportRange.THIS_MONTH)
        vm.prepare()
        val ready = assertIs<ExportStage.Ready>(vm.uiState.value.stage)
        assertEquals(2, ready.count)
        assertEquals("spendsense-transactions-2026-11-01-to-2026-11-30.csv", ready.suggestedName)
        assertTrue(ready.csv.contains("Swiggy"))
        vm.saved("export.csv")
        assertEquals(ExportStage.Saved(2, "export.csv"), vm.uiState.value.stage)
    }

    @Test
    fun anEmptyPeriodSaysSo() = runTest(UnconfinedTestDispatcher()) {
        add(3)
        val vm = vm()
        vm.setRange(ExportRange.LAST_MONTH)
        vm.prepare()
        assertIs<ExportStage.Failed>(vm.uiState.value.stage)
    }

    @Test
    fun cancellingSaveAsGoesBackQuietly() = runTest(UnconfinedTestDispatcher()) {
        add(3)
        val vm = vm()
        vm.prepare()
        vm.cancelled()
        assertEquals(ExportStage.Idle, vm.uiState.value.stage)
    }
}
