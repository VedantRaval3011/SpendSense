package app.spendsense.core.model

import org.junit.Test
import java.time.Instant
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TransactionTest {

    private fun transaction(
        type: TransactionType = TransactionType.EXPENSE,
        direction: Direction = Direction.DEBIT,
        status: ReviewStatus = ReviewStatus.CONFIRMED,
        reasons: Set<ReviewReason> = emptySet(),
    ) = Transaction(
        id = 1,
        amount = Money(25_000),
        direction = direction,
        type = type,
        channel = PaymentChannel.UPI,
        occurredAt = Instant.parse("2026-11-01T10:15:30Z"),
        accountId = null,
        merchantId = null,
        counterpartyLabel = "Swiggy",
        categoryId = null,
        categorySource = CategorySource.SYSTEM_DEFAULT,
        referenceNumber = "432112345678",
        note = null,
        reviewStatus = status,
        reviewReasons = reasons,
        confidence = Confidence(90),
        primarySource = TransactionSource.SMS,
    )

    @Test
    fun rejectsTypeThatContradictsDirection() {
        assertFailsWith<IllegalArgumentException> { transaction(TransactionType.REFUND, Direction.DEBIT) }
        assertFailsWith<IllegalArgumentException> { transaction(TransactionType.EXPENSE, Direction.CREDIT) }
    }

    @Test
    fun reviewNeedsAReason() {
        assertFailsWith<IllegalArgumentException> { transaction(status = ReviewStatus.NEEDS_REVIEW) }
        transaction(status = ReviewStatus.NEEDS_REVIEW, reasons = setOf(ReviewReason.LOW_CONFIDENCE))
    }

    @Test
    fun unknownTypeCannotBeConfirmed() {
        assertFailsWith<IllegalArgumentException> {
            transaction(TransactionType.UNKNOWN, Direction.DEBIT, ReviewStatus.CONFIRMED)
        }
    }

    @Test
    fun onlyConfirmedTransactionsCount() {
        assertTrue(transaction().countsInTotals)
        assertFalse(
            transaction(status = ReviewStatus.NEEDS_REVIEW, reasons = setOf(ReviewReason.LOW_CONFIDENCE)).countsInTotals,
        )
        assertFalse(transaction(status = ReviewStatus.REJECTED).countsInTotals)
    }

    @Test
    fun accountsKeepOnlyLastFourDigits() {
        assertFailsWith<IllegalArgumentException> {
            Account(1, "HDFC Savings", "HDFC Bank", AccountType.BANK_ACCOUNT, "50100123456789")
        }
        Account(1, "HDFC Savings", "HDFC Bank", AccountType.BANK_ACCOUNT, "6789")
    }
}
