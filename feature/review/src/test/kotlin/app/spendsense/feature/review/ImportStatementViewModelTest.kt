package app.spendsense.feature.review

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.usecase.ImportDetectionsUseCase
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeImportRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ImportStatementViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ist)
    private val hdfc = Account(1, "HDFC Savings", AccountType.SAVINGS, lastFourDigits = "1234")
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(hdfc), transactions)
    private val imports = FakeImportRepository()
    private val process = ProcessDetectionUseCase(
        transactions, accounts, FakeCategoryRepository(), FakeMerchantRepository(), FakeReviewRepository(transactions), clock, ist,
    )

    private fun viewModel() = ImportStatementViewModel(accounts, imports, ImportDetectionsUseCase(process, imports, clock), ist, mainRule.dispatcher)

    private val csv = """
        Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
        20/11/26,UPI-ZOMATO-zomato@hdfcbank-HDFC0000001-612398765430-PAYMENT,0000612398765430,20/11/26,300.00,,9700.00
        21/11/26,UPI-RAMESH KUMAR-9812345678@YBL-YESB0YBLUPI-612398765432-SENT,0000612398765432,21/11/26,500.00,,9200.00
        22/11/26,REFUND-AMAZON,,22/11/26,,199.00,9399.00
    """.trimIndent()

    private suspend fun TestScope.ready(vm: ImportStatementViewModel) {
        backgroundScope.launch { vm.uiState.collect {} }
        vm.uiState.first { it.accounts.isNotEmpty() }
    }

    @Test
    fun previewThenImport() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        assertEquals(hdfc.id, vm.uiState.value.accountId, "The only account is preselected")

        vm.onFileChosen("hdfc-nov.csv") { csv.toByteArray() }
        val preview = assertIs<ImportStage.Preview>(vm.uiState.value.stage).preview
        assertEquals(3, preview.rowCount)
        assertEquals(80_000L, preview.totalOutMinor)
        assertEquals(19_900L, preview.totalInMinor)
        assertEquals(LocalDate.of(2026, 11, 20), preview.from)
        assertTrue(preview.columns.contains("Money out" to "Withdrawal Amt."))
        assertTrue(transactions.items.value.isEmpty(), "Nothing is saved before the user confirms")

        vm.import()
        val summary = assertIs<ImportStage.Finished>(vm.uiState.value.stage).summary
        assertEquals(3, summary.added + summary.needsReview)
        assertEquals(3, transactions.items.value.size)
        assertEquals("hdfc-nov.csv", vm.uiState.value.history.single().label)
    }

    @Test
    fun aFileThatIsNotAStatementExplainsWhy() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onFileChosen("contacts.csv") { "name,phone\nRavi,98123".toByteArray() }
        val failed = assertIs<ImportStage.Failed>(vm.uiState.value.stage)
        assertTrue("CSV" in failed.message)
    }

    @Test
    fun unreadableFile() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onFileChosen("x.csv") { error("permission revoked") }
        assertIs<ImportStage.Failed>(vm.uiState.value.stage)
    }
}
