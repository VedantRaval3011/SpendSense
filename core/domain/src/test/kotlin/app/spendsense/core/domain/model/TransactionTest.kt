package app.spendsense.core.domain.model

import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.cash
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.split
import app.spendsense.core.domain.Fixtures.txn
import org.junit.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TransactionTest {

    @Test
    fun typeMustMatchDirection() {
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.EXPENSE, 10, direction = Direction.CREDIT) }
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.REFUND, 10, direction = Direction.DEBIT) }
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.INCOME, 10, direction = Direction.DEBIT) }
    }

    @Test
    fun transfersNeedTwoDifferentAccounts() {
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.TRANSFER, 10) }
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.TRANSFER, 10, counter = savings) }
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.TRANSFER, 10, account = null, counter = cash) }
        txn(TransactionType.TRANSFER, 10, counter = cash)
    }

    @Test
    fun cardPaymentNeedsTheCard() {
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.CREDIT_CARD_PAYMENT, 10) }
        txn(TransactionType.CREDIT_CARD_PAYMENT, 10, counter = card)
    }

    @Test
    fun expensesHaveNoDestinationAccount() {
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.EXPENSE, 10, counter = cash) }
    }

    @Test
    fun onlyRefundsLinkToAnOriginal() {
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.EXPENSE, 10, linkedTo = 5) }
        txn(TransactionType.REFUND, 10, linkedTo = 5)
    }

    @Test
    fun unknownCannotBeConfirmed() {
        assertFailsWith<IllegalArgumentException> { txn(TransactionType.UNKNOWN, 10) }
        txn(TransactionType.UNKNOWN, 10, status = TransactionStatus.PENDING_REVIEW)
    }

    @Test
    fun splitsMustAddUpAndNeedTwoParts() {
        assertFailsWith<IllegalArgumentException> {
            txn(TransactionType.EXPENSE, 1_000, splits = listOf(split(800, 1), split(100, 2)))
        }
        assertFailsWith<IllegalArgumentException> {
            txn(TransactionType.EXPENSE, 1_000, splits = listOf(split(1_000, 1)))
        }
        assertFailsWith<IllegalArgumentException> {
            txn(TransactionType.TRANSFER, 1_000, counter = cash, splits = listOf(split(500, 1), split(500, 2)))
        }
        txn(TransactionType.EXPENSE, 1_000, splits = listOf(split(800, 1), split(200, 2)))
    }

    @Test
    fun accountsKeepOnlyLastFourDigits() {
        assertFailsWith<IllegalArgumentException> {
            Account(1, "HDFC", AccountType.SAVINGS, lastFourDigits = "50100123456789")
        }
        assertTrue(Account(1, "HDFC", AccountType.SAVINGS, lastFourDigits = "6789").name.isNotEmpty())
    }

    @Test
    fun reviewsMustStateAReasonAndDropExcerptsWhenResolved() {
        val now = java.time.Instant.now()
        assertFailsWith<IllegalArgumentException> {
            DetectionReview(1, 1, emptySet(), Confidence(40), null, now)
        }
        assertFailsWith<IllegalArgumentException> {
            DetectionReview(1, 1, setOf(ReviewReason.LOW_CONFIDENCE), Confidence(40), "Rs 100 debited", now, ReviewResolution.CONFIRMED, now)
        }
    }

    @Test
    fun customBudgetNeedsEndDate() {
        assertFailsWith<IllegalArgumentException> {
            Budget(1, "Trip", Money(100), BudgetPeriod.CUSTOM, java.time.LocalDate.of(2026, 12, 1))
        }
    }
}
