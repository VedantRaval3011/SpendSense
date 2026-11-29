package app.spendsense.core.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TransactionTypeTest {

    private val hundred = Money(10_000)

    @Test
    fun expenseIsOnlyADebit() {
        assertTrue(TransactionType.EXPENSE.supports(Direction.DEBIT))
        assertFalse(TransactionType.EXPENSE.supports(Direction.CREDIT))
    }

    @Test
    fun refundAndIncomeAreOnlyCredits() {
        assertFalse(TransactionType.REFUND.supports(Direction.DEBIT))
        assertFalse(TransactionType.INCOME.supports(Direction.DEBIT))
        assertTrue(TransactionType.REFUND.supports(Direction.CREDIT))
        assertTrue(TransactionType.INCOME.supports(Direction.CREDIT))
    }

    @Test
    fun transfersGoBothWays() {
        assertTrue(TransactionType.TRANSFER.supports(Direction.DEBIT))
        assertTrue(TransactionType.TRANSFER.supports(Direction.CREDIT))
        assertTrue(TransactionType.SELF_TRANSFER.supports(Direction.DEBIT))
        assertTrue(TransactionType.SELF_TRANSFER.supports(Direction.CREDIT))
    }

    @Test
    fun onlyExpensesAndRefundsAffectSpending() {
        assertEquals(10_000L, spendingEffectMinor(TransactionType.EXPENSE, hundred))
        assertEquals(-10_000L, spendingEffectMinor(TransactionType.REFUND, hundred))
        listOf(
            TransactionType.INCOME,
            TransactionType.TRANSFER,
            TransactionType.SELF_TRANSFER,
            TransactionType.CASH_WITHDRAWAL,
            TransactionType.UNKNOWN,
        ).forEach { assertEquals(0L, spendingEffectMinor(it, hundred), "$it must not affect spending") }
    }

    @Test
    fun onlyIncomeAffectsIncome() {
        assertEquals(10_000L, incomeEffectMinor(TransactionType.INCOME, hundred))
        TransactionType.entries.filter { it != TransactionType.INCOME }.forEach {
            assertEquals(0L, incomeEffectMinor(it, hundred), "$it must not count as income")
        }
    }
}
