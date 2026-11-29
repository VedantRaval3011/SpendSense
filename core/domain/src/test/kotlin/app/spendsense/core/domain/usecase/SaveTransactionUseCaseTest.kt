package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.Fixtures.FOOD
import app.spendsense.core.domain.Fixtures.SALARY
import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.cash
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.validation.ValidationError
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SaveTransactionUseCaseTest {

    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(savings, cash, card), transactions)
    private val categories = FakeCategoryRepository(
        listOf(
            Category(FOOD, "Food", CategoryKind.EXPENSE, "restaurant", 0xFF000000),
            Category(SALARY, "Salary", CategoryKind.INCOME, "payments", 0xFF000000),
        ),
    )
    private val save = SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(FakeMerchantRepository()))

    @Test
    fun newManualExpenseIsConfirmedWithAManualSource() = runBlocking<Unit> {
        val result = save(txn(TransactionType.EXPENSE, 250, categoryId = FOOD, id = 0, status = TransactionStatus.PENDING_REVIEW))

        val id = assertIs<SaveResult.Saved>(result).id
        val saved = transactions.get(id)!!
        assertEquals(TransactionStatus.CONFIRMED, saved.status)
        assertEquals(SourceType.MANUAL, saved.primarySource)
        assertEquals(CategorySource.USER, saved.categorySource)
        assertEquals(SourceType.MANUAL, transactions.sources[id]!!.single().type)
        assertTrue(transactions.sources[id]!!.single().fingerprint.startsWith("manual:"))
    }

    @Test
    fun invalidTransactionIsNotSaved() = runBlocking<Unit> {
        val result = save(txn(TransactionType.EXPENSE, 250, categoryId = SALARY, id = 0))
        assertEquals(SaveResult.Invalid(listOf(ValidationError.CategoryKindMismatch)), result)
        assertTrue(transactions.items.value.isEmpty())
    }

    @Test
    fun editingMarksTheTransactionAndKeepsItsOrigin() = runBlocking<Unit> {
        val id = (save(txn(TransactionType.EXPENSE, 250, id = 0)) as SaveResult.Saved).id
        // Pretend it was originally an automatic detection with a keyword category.
        transactions.update(
            transactions.get(id)!!.copy(primarySource = SourceType.SMS, categoryId = FOOD, categorySource = CategorySource.KEYWORD, categoryConfidence = Confidence(60)),
        )

        save(transactions.get(id)!!.copy(note = "team lunch"))
        val noteOnly = transactions.get(id)!!
        assertEquals(SourceType.SMS, noteOnly.primarySource)
        assertEquals(CategorySource.KEYWORD, noteOnly.categorySource, "unchanged category keeps its source")
        assertTrue(noteOnly.isUserEdited)

        save(noteOnly.copy(categoryId = null))
        assertEquals(CategorySource.NONE, transactions.get(id)!!.categorySource)

        save(transactions.get(id)!!.copy(categoryId = FOOD))
        val recategorised = transactions.get(id)!!
        assertEquals(CategorySource.USER, recategorised.categorySource, "a user's choice is protected from automation")
        assertEquals(Confidence.CERTAIN, recategorised.categoryConfidence)
    }

    @Test
    fun cardPaymentMustTargetACard() = runBlocking<Unit> {
        val result = save(txn(TransactionType.CREDIT_CARD_PAYMENT, 1_000, counter = cash, id = 0))
        assertIs<SaveResult.Invalid>(result)
        assertIs<SaveResult.Saved>(save(txn(TransactionType.CREDIT_CARD_PAYMENT, 1_000, counter = card, id = 0)))
    }

    @Test
    fun refundLimitCountsEarlierRefunds() = runBlocking<Unit> {
        val purchase = (save(txn(TransactionType.EXPENSE, 1_000, id = 0)) as SaveResult.Saved).id
        assertIs<SaveResult.Saved>(save(txn(TransactionType.REFUND, 700, linkedTo = purchase, id = 0)))
        assertEquals(
            SaveResult.Invalid(listOf(ValidationError.RefundExceedsOriginal)),
            save(txn(TransactionType.REFUND, 301, linkedTo = purchase, id = 0)),
        )
    }

    @Test
    fun editingARefundDoesNotCountItselfTwice() = runBlocking<Unit> {
        val purchase = (save(txn(TransactionType.EXPENSE, 1_000, id = 0)) as SaveResult.Saved).id
        val refund = (save(txn(TransactionType.REFUND, 1_000, linkedTo = purchase, id = 0)) as SaveResult.Saved).id
        assertIs<SaveResult.Saved>(save(transactions.get(refund)!!.copy(note = "full refund")))
    }

    @Test
    fun deleteUnlinksRefunds() = runBlocking<Unit> {
        val purchase = (save(txn(TransactionType.EXPENSE, 1_000, id = 0)) as SaveResult.Saved).id
        val refund = (save(txn(TransactionType.REFUND, 400, linkedTo = purchase, id = 0)) as SaveResult.Saved).id
        DeleteTransactionUseCase(transactions)(purchase)
        assertEquals(null, transactions.get(refund)!!.linkedTransactionId)
    }
}
