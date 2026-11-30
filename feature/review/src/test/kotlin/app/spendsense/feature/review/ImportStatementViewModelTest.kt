package app.spendsense.feature.review

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.usecase.ImportDetectionsUseCase
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.parser.statement.ColumnRole
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.testing.FakeImportLayoutRepository
import app.spendsense.core.testing.FakeImportRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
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
        transactions, accounts, FakeCategoryRepository(), FakeMerchantRepository(), FakeReviewRepository(transactions), clock, ist, FakeUserPreferencesRepository(),)

    private val layouts = FakeImportLayoutRepository()

    private fun viewModel() = ImportStatementViewModel(accounts, imports, layouts, ImportDetectionsUseCase(process, imports, clock), ist, mainRule.dispatcher)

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
    fun workAppEncryptedFileSaysHowToFixIt() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        val wrapped = byteArrayOf(0) + "MSMAMARPCRYPT".toByteArray() + ByteArray(2000) { (it * 31).toByte() }
        vm.onFileChosen("OpTransactionHistory.xls") { wrapped }
        val failed = assertIs<ImportStage.Failed>(vm.uiState.value.stage)
        assertTrue("work" in failed.message && "personal browser" in failed.message, failed.message)
    }

    @Test
    fun unreadableFile() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onFileChosen("x.csv") { error("permission revoked") }
        assertIs<ImportStage.Failed>(vm.uiState.value.stage)
    }

    private val unsignedNoBalance = """
        Date,Narration,Amount,Flag
        01/11/2026,Coffee,180.00,X
        02/11/2026,Cashback,20.00,Y
        03/11/2026,Lunch,240.00,X
    """.trimIndent()

    @Test
    fun previewSaysWhenTheBalanceConfirmsTheColumns() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onFileChosen("hdfc.csv") { csv.toByteArray() }
        val preview = assertIs<ImportStage.Preview>(vm.uiState.value.stage).preview
        assertTrue(preview.report.balanceVerified)
        assertTrue(preview.columns.contains("Balance" to "Closing Balance"))
    }

    @Test
    fun theUserCanSwapMoneyInAndOut() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onFileChosen("hdfc.csv") { csv.toByteArray() }
        vm.swapMoneyColumns()
        val preview = assertIs<ImportStage.Preview>(vm.uiState.value.stage).preview
        assertEquals(19_900L, preview.totalOutMinor)
        assertEquals(80_000L, preview.totalInMinor)
    }

    @Test
    fun unclearColumnsAskTheUserAndTheAnswerIsRememberedAfterImport() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onFileChosen("bank.csv") { unsignedNoBalance.toByteArray() }
        val choose = assertIs<ImportStage.ChooseColumns>(vm.uiState.value.stage)
        assertEquals(listOf("Date", "Narration", "Amount", "Flag"), choose.layout.columns.map { it.label })

        vm.chooseColumn(ColumnRole.DATE, 0)
        vm.chooseColumn(ColumnRole.DESCRIPTION, 1)
        vm.chooseColumn(ColumnRole.AMOUNT, 2)
        // Still no way to tell in from out: the screen says what's missing instead of guessing.
        val still = assertIs<ImportStage.ChooseColumns>(vm.uiState.value.stage)
        assertTrue(still.layout.warnings.single().contains("Debit / credit"))

        // Flag X/Y isn't a Dr/Cr word, so the user marks it all as money out via the Money out column instead.
        vm.chooseColumn(ColumnRole.MONEY_OUT, 2)
        val preview = assertIs<ImportStage.Preview>(vm.uiState.value.stage).preview
        assertEquals(3, preview.rowCount)
        assertTrue(preview.sample.all { it.direction == Direction.DEBIT })

        vm.import()
        assertIs<ImportStage.Finished>(vm.uiState.value.stage)
        assertEquals(1, layouts.layouts.size, "The confirmed layout is remembered")

        // Next month's file from the same bank goes straight to the preview.
        val next = viewModel()
        ready(next)
        next.onFileChosen("bank-dec.csv") { unsignedNoBalance.replace("11/2026", "12/2026").toByteArray() }
        val again = assertIs<ImportStage.Preview>(next.uiState.value.stage).preview
        assertTrue(again.report.remembered)
        assertEquals(3, again.rowCount)
    }
}
