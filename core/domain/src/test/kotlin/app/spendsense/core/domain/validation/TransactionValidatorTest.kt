package app.spendsense.core.domain.validation

import app.spendsense.core.domain.Fixtures.FOOD
import app.spendsense.core.domain.Fixtures.SALARY
import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.cash
import app.spendsense.core.domain.Fixtures.loan
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionType
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransactionValidatorTest {

    private val accounts = listOf(savings, cash, card, loan).associateBy { it.id }
    private val categories = listOf(
        Category(FOOD, "Food", CategoryKind.EXPENSE, "restaurant", 0xFF000000),
        Category(SALARY, "Salary", CategoryKind.INCOME, "payments", 0xFF000000),
    ).associateBy { it.id }
    private val subcategories = mapOf(100L to Subcategory(100, FOOD, "Delivery"), 200L to Subcategory(200, SALARY, "Bonus"))
    private val stored = mutableMapOf<Long, Transaction>()

    private val validator = TransactionValidator(
        accounts = accounts::get,
        categories = categories::get,
        subcategories = subcategories::get,
        transactions = stored::get,
        refundsOf = { id -> stored.values.filter { it.linkedTransactionId == id } },
    )

    @Test
    fun validExpensePasses() {
        assertTrue(validator.validate(txn(TransactionType.EXPENSE, 100, categoryId = FOOD)).isEmpty())
    }

    @Test
    fun expenseCannotUseAnIncomeCategory() {
        assertEquals(
            listOf(ValidationError.CategoryKindMismatch),
            validator.validate(txn(TransactionType.EXPENSE, 100, categoryId = SALARY)),
        )
    }

    @Test
    fun subcategoryMustBelongToItsCategory() {
        val wrong = txn(TransactionType.EXPENSE, 100, categoryId = FOOD).copy(subcategoryId = 200)
        assertEquals(listOf(ValidationError.SubcategoryMismatch), validator.validate(wrong))
    }

    @Test
    fun cardPaymentMustGoToACreditCard() {
        val toCash = txn(TransactionType.CREDIT_CARD_PAYMENT, 100, counter = cash)
        assertEquals(listOf(ValidationError.WrongDestinationAccountType(AccountType.CREDIT_CARD)), validator.validate(toCash))
        assertTrue(validator.validate(txn(TransactionType.CREDIT_CARD_PAYMENT, 100, counter = card)).isEmpty())
    }

    @Test
    fun loanRepaymentMustGoToALoanIfGiven() {
        assertTrue(validator.validate(txn(TransactionType.LOAN_REPAYMENT, 100, counter = loan)).isEmpty())
        assertEquals(
            listOf(ValidationError.WrongDestinationAccountType(AccountType.LOAN)),
            validator.validate(txn(TransactionType.LOAN_REPAYMENT, 100, counter = cash)),
        )
    }

    @Test
    fun transfersCannotHaveCategories() {
        val transfer = txn(TransactionType.TRANSFER, 100, counter = cash, categoryId = FOOD)
        assertEquals(listOf(ValidationError.CategoryNotAllowed), validator.validate(transfer))
    }

    @Test
    fun refundsCannotExceedTheOriginal() {
        val purchase = txn(TransactionType.EXPENSE, 1_000).also { stored[it.id] = it }
        txn(TransactionType.REFUND, 600, linkedTo = purchase.id).also { stored[it.id] = it }

        assertTrue(validator.validate(txn(TransactionType.REFUND, 400, linkedTo = purchase.id)).isEmpty())
        assertEquals(
            listOf(ValidationError.RefundExceedsOriginal),
            validator.validate(txn(TransactionType.REFUND, 401, linkedTo = purchase.id)),
        )
    }

    @Test
    fun refundMustPointAtAnExpense() {
        val income = txn(TransactionType.INCOME, 1_000).also { stored[it.id] = it }
        assertEquals(
            listOf(ValidationError.RefundOfNonExpense),
            validator.validate(txn(TransactionType.REFUND, 100, linkedTo = income.id)),
        )
        assertEquals(listOf(ValidationError.OriginalNotFound), validator.validate(txn(TransactionType.REFUND, 100, linkedTo = 999_999)))
    }

    @Test
    fun unknownAccountIsReported() {
        val ghost = txn(TransactionType.EXPENSE, 100).copy(accountId = 77)
        assertEquals(listOf(ValidationError.AccountNotFound), validator.validate(ghost))
    }
}
