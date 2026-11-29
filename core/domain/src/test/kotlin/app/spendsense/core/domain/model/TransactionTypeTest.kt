package app.spendsense.core.domain.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransactionTypeTest {

    @Test
    fun specTypesAreAllDistinct() {
        val required = listOf("INCOME", "EXPENSE", "TRANSFER", "REFUND", "CREDIT_CARD_PAYMENT", "LOAN_REPAYMENT")
        assertTrue(TransactionType.entries.map { it.name }.containsAll(required))
    }

    @Test
    fun categoryKindsFollowType() {
        assertEquals(CategoryKind.EXPENSE, TransactionType.EXPENSE.categoryKind)
        assertEquals(CategoryKind.EXPENSE, TransactionType.REFUND.categoryKind)
        assertEquals(CategoryKind.INCOME, TransactionType.INCOME.categoryKind)
        assertNull(TransactionType.TRANSFER.categoryKind)
        assertFalse(TransactionType.TRANSFER.isCategorised)
        assertFalse(TransactionType.CREDIT_CARD_PAYMENT.isCategorised)
    }

    @Test
    fun unknownIsNotUserSelectable() {
        assertFalse(TransactionType.UNKNOWN.isUserSelectable)
        assertTrue(TransactionType.entries.filter { it != TransactionType.UNKNOWN }.all { it.isUserSelectable })
    }

    @Test
    fun userCategoriesOutrankAutomaticOnes() {
        val ordered = CategorySource.entries.sortedByDescending { it.priority }
        assertEquals(
            listOf(
                CategorySource.USER,
                CategorySource.USER_RULE,
                CategorySource.MERCHANT_PREFERENCE,
                CategorySource.LEARNED,
                CategorySource.DEFAULT_MERCHANT,
                CategorySource.KEYWORD,
                CategorySource.NONE,
            ),
            ordered,
        )
    }
}
