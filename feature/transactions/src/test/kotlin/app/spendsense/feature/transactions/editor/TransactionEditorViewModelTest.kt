package app.spendsense.feature.transactions.editor

import androidx.lifecycle.SavedStateHandle
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.UserPreferences
import app.spendsense.core.domain.usecase.DeleteTransactionUseCase
import app.spendsense.core.domain.usecase.LearnFromUserCategoryUseCase
import app.spendsense.core.domain.usecase.ResolveReviewUseCase
import app.spendsense.core.domain.usecase.SaveTransactionUseCase
import app.spendsense.core.domain.validation.ValidationError
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.filter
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransactionEditorViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-29T15:45:30Z"), ist)
    private val cash = Account(1, "Cash", AccountType.CASH)
    private val bank = Account(2, "HDFC", AccountType.SAVINGS)
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(cash, bank), transactions)
    private val categories = FakeCategoryRepository(
        listOf(
            Category(10, "Food", CategoryKind.EXPENSE, "restaurant", 0xFF000000),
            Category(20, "Salary", CategoryKind.INCOME, "payments", 0xFF000000),
        ),
    )
    private val preferences = FakeUserPreferencesRepository(UserPreferences(defaultAccountId = 2))
    private val reviews = FakeReviewRepository(transactions)
    private val save get() = SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(FakeMerchantRepository()))

    private fun viewModel(vararg args: Pair<String, Any>) = TransactionEditorViewModel(
        savedState = SavedStateHandle(mapOf(*args)),
        saveTransaction = save,
        deleteTransaction = DeleteTransactionUseCase(transactions),
        resolveReview = ResolveReviewUseCase(reviews, transactions, save),
        transactions = transactions,
        accounts = accounts,
        categories = categories,
        preferences = preferences,
        clock = clock,
        zone = ist,
    )

    private suspend fun TestScope.ready(vm: TransactionEditorViewModel): EditorUiState {
        backgroundScope.launch { vm.uiState.collect {} }
        return vm.uiState.filter { it.form != null || it.notFound }.first()
    }

    @Test
    fun newExpenseUsesTodayAndTheLastUsedAccount() = runTest(UnconfinedTestDispatcher()) {
        val state = ready(viewModel())
        val form = state.form!!
        assertEquals(TransactionType.EXPENSE, form.type)
        assertEquals(LocalDate.of(2026, 11, 29), form.date)
        assertEquals(2L, form.accountId, "default account from preferences")
        assertEquals(listOf("Food"), state.categories.map { it.name }, "only expense categories offered")
    }

    @Test
    fun aPinnedAccountBeatsTheLastUsedOne() = runTest(UnconfinedTestDispatcher()) {
        preferences.setPinnedAccount(1)
        assertEquals(1L, ready(viewModel()).form!!.accountId)
    }

    @Test
    fun savingAnExpenseConfirmsItAndRemembersTheAccount() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.onAccountChange(1)
        vm.onAmountChange("₹1,250.50")
        vm.onMerchantChange("Swiggy")
        vm.onCategoryChange(10)
        vm.save()

        assertTrue(vm.uiState.value.finished)
        val saved = transactions.items.value.values.single()
        assertEquals(125_050L, saved.amount.minorUnits)
        assertEquals(TransactionStatus.CONFIRMED, saved.status)
        assertEquals(CategorySource.USER, saved.categorySource)
        assertEquals(SourceType.MANUAL, saved.primarySource)
        assertEquals(1L, preferences.preferences.first().defaultAccountId)
    }

    @Test
    fun formErrorsBlockSaving() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        ready(vm)
        vm.save()
        assertEquals(listOf(FormError.AMOUNT_REQUIRED), vm.uiState.value.formErrors)
        assertTrue(transactions.items.value.isEmpty())
        vm.onAmountChange("100")
        assertTrue(vm.uiState.value.formErrors.isEmpty(), "errors clear as soon as they are fixed")
    }

    @Test
    fun addIncomeStartsAsIncome() = runTest(UnconfinedTestDispatcher()) {
        val state = ready(viewModel(EditorArgs.TYPE to "INCOME"))
        assertEquals(TransactionType.INCOME, state.form!!.type)
        assertEquals(listOf("Salary"), state.categories.map { it.name })
    }

    @Test
    fun editingLoadsTheTransactionAndDeleteRemovesIt() = runTest(UnconfinedTestDispatcher()) {
        val create = viewModel()
        ready(create)
        create.onAmountChange("300")
        create.save()
        val id = transactions.items.value.keys.single()

        val edit = viewModel(EditorArgs.TRANSACTION_ID to id)
        val form = ready(edit).form!!
        assertTrue(form.isEditing)
        assertEquals("300", form.amountText)

        edit.onNoteChange("dinner")
        edit.save()
        assertEquals("dinner", transactions.items.value[id]!!.note)
        assertTrue(transactions.items.value[id]!!.isUserEdited)

        val again = viewModel(EditorArgs.TRANSACTION_ID to id)
        ready(again)
        again.delete()
        assertTrue(transactions.items.value.isEmpty())
        assertTrue(again.uiState.value.finished)
    }

    @Test
    fun savingADetectedTransactionConfirmsItAndClosesItsReview() = runTest(UnconfinedTestDispatcher()) {
        val id = transactions.insert(
            Transaction(
                id = 0, type = TransactionType.UNKNOWN, direction = Direction.DEBIT, amount = Money(12_000),
                occurredAt = clock.instant(), accountId = null, status = TransactionStatus.PENDING_REVIEW, primarySource = SourceType.SMS,
            ),
            NewSource(type = SourceType.SMS, fingerprint = "sms:1"),
        )
        val reviewId = reviews.create(DetectionReview(0, id, setOf(ReviewReason.UNKNOWN_TYPE, ReviewReason.UNKNOWN_ACCOUNT), Confidence(80), "excerpt", clock.instant()))

        val vm = viewModel(EditorArgs.TRANSACTION_ID to id)
        ready(vm)
        vm.save()
        assertTrue(FormError.TYPE_REQUIRED in vm.uiState.value.formErrors, "An unknown kind cannot be saved as is")
        assertTrue(FormError.ACCOUNT_REQUIRED in vm.uiState.value.formErrors)

        vm.onTypeChange(TransactionType.EXPENSE)
        vm.onAccountChange(2)
        vm.save()

        assertTrue(vm.uiState.value.finished)
        assertEquals(TransactionStatus.CONFIRMED, transactions.items.value[id]!!.status)
        assertEquals(ReviewResolution.EDITED_AND_CONFIRMED, reviews.items.value[reviewId]!!.resolution)
    }

    @Test
    fun missingTransactionIsReported() = runTest(UnconfinedTestDispatcher()) {
        assertTrue(ready(viewModel(EditorArgs.TRANSACTION_ID to 999L)).notFound)
    }

    @Test
    fun refundIsPrefilledAndCappedByTheDomain() = runTest(UnconfinedTestDispatcher()) {
        val create = viewModel()
        ready(create)
        create.onAmountChange("500")
        create.onCategoryChange(10)
        create.save()
        val expenseId = transactions.items.value.keys.single()

        val refund = viewModel(EditorArgs.REFUND_OF to expenseId)
        val form = ready(refund).form!!
        assertEquals(TransactionType.REFUND, form.type)
        assertEquals(expenseId, form.linkedTransactionId)
        assertEquals(10L, form.categoryId)

        refund.onAmountChange("600")
        refund.save()
        assertEquals(listOf(ValidationError.RefundExceedsOriginal), refund.uiState.value.domainErrors)
        assertEquals(1, transactions.items.value.size)

        refund.onAmountChange("200")
        refund.save()
        assertTrue(refund.uiState.value.finished)
        assertNull(refund.uiState.value.domainErrors.firstOrNull())
    }
}
