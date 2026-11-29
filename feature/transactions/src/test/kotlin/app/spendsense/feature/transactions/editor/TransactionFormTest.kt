package app.spendsense.feature.transactions.editor

import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionType
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransactionFormTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 11, 29)
    private val time = LocalTime.of(21, 15)
    private fun expense() = TransactionForm.new(TransactionType.EXPENSE, date, time, accountId = 1)

    @Test
    fun newFormsStartWithTheRightDirection() {
        assertEquals(Direction.DEBIT, expense().direction)
        assertEquals(Direction.CREDIT, TransactionForm.new(TransactionType.INCOME, date, time, 1).direction)
        assertEquals(CategoryKind.INCOME, TransactionForm.new(TransactionType.INCOME, date, time, 1).categoryKind)
    }

    @Test
    fun amountIsRequiredAndMustBePositive() {
        assertEquals(listOf(FormError.AMOUNT_REQUIRED), expense().validate())
        assertEquals(listOf(FormError.AMOUNT_INVALID), expense().copy(amountText = "12.345").validate())
        assertEquals(listOf(FormError.AMOUNT_ZERO), expense().copy(amountText = "0").validate())
        assertTrue(expense().copy(amountText = "1,250.50").validate().isEmpty())
    }

    @Test
    fun switchingTypeDropsFieldsTheNewTypeCannotHave() {
        val withCategory = expense().copy(categoryId = 10, subcategoryId = 100, amountText = "500")

        val transfer = withCategory.withType(TransactionType.TRANSFER)
        assertNull(transfer.categoryId)
        assertNull(transfer.subcategoryId)
        assertNull(transfer.categoryKind)

        val income = withCategory.withType(TransactionType.INCOME)
        assertNull(income.categoryId, "an expense category can't stay on income")
        assertEquals(Direction.CREDIT, income.direction)

        val refund = withCategory.withType(TransactionType.REFUND)
        assertEquals(10L, refund.categoryId, "refunds use expense categories, so it stays")

        val backToExpense = expense().copy(counterAccountId = 2).withType(TransactionType.TRANSFER).withType(TransactionType.EXPENSE)
        assertNull(backToExpense.counterAccountId)
    }

    @Test
    fun transfersNeedADifferentDestination() {
        val transfer = expense().copy(amountText = "100").withType(TransactionType.TRANSFER)
        assertEquals(listOf(FormError.DESTINATION_REQUIRED), transfer.validate())
        assertEquals(listOf(FormError.SAME_ACCOUNT), transfer.copy(counterAccountId = 1).validate())
        assertTrue(transfer.copy(counterAccountId = 2).validate().isEmpty())
        assertTrue(expense().copy(amountText = "100").withType(TransactionType.LOAN_REPAYMENT).validate().isEmpty(), "loan account is optional")
    }

    @Test
    fun personTransferDirectionPicksTheCategoryList() {
        val sent = expense().withType(TransactionType.PERSON_TRANSFER).copy(categoryId = 10)
        assertEquals(CategoryKind.EXPENSE, sent.categoryKind)
        val received = sent.withDirection(Direction.CREDIT)
        assertEquals(CategoryKind.INCOME, received.categoryKind)
        assertNull(received.categoryId)
        assertEquals(sent, sent.withDirection(Direction.DEBIT))
    }

    @Test
    fun splitsMustAddUp() {
        val split = expense().copy(amountText = "1000", categoryId = 10).startSplit()
        assertEquals(listOf(SplitDraft(10, null, "1000"), SplitDraft()), split.splits)
        assertNull(split.categoryId)

        val parts = split.copy(splits = listOf(SplitDraft(10, null, "800"), SplitDraft(11, null, "150")))
        assertEquals(listOf(FormError.SPLITS_DO_NOT_ADD_UP), parts.validate())
        assertEquals(5_000L, parts.unallocatedMinor)

        val ok = parts.copy(splits = listOf(SplitDraft(10, null, "800"), SplitDraft(11, null, "200")))
        assertTrue(ok.validate().isEmpty())
        val txn = ok.toTransaction(ist)
        assertEquals(listOf(80_000L, 20_000L), txn.splits.map { it.amount.minorUnits })
        assertNull(txn.categoryId)

        assertEquals(listOf(FormError.SPLIT_AMOUNT_INVALID), ok.copy(splits = listOf(SplitDraft(10, null, "1000"), SplitDraft(11, null, ""))).validate())
        assertEquals(10L, ok.stopSplit().categoryId)
    }

    @Test
    fun buildsATransactionInTheUsersTimeZone() {
        val txn = expense().copy(amountText = "250", merchant = "  Swiggy ", paymentMethod = PaymentMethod.UPI, note = " ").toTransaction(ist)
        assertEquals(Instant.parse("2026-11-29T15:45:00Z"), txn.occurredAt)
        assertEquals(25_000L, txn.amount.minorUnits)
        assertEquals("Swiggy", txn.merchantName)
        assertNull(txn.note)
        assertEquals(PaymentMethod.UPI, txn.paymentMethod)
    }

    @Test
    fun invalidFormsCannotBeConverted() {
        assertFailsWith<IllegalStateException> { expense().toTransaction(ist) }
    }

    @Test
    fun editingRoundTripsAndKeepsHiddenFields() {
        val saved = Transaction(
            id = 7,
            type = TransactionType.EXPENSE,
            direction = Direction.DEBIT,
            amount = Money(123_405),
            occurredAt = Instant.parse("2026-11-20T04:30:00Z"),
            accountId = 1,
            merchantId = 55,
            merchantName = "Swiggy",
            referenceNumber = "432112345678",
            splits = listOf(TransactionSplit(amount = Money(100_000), categoryId = 10), TransactionSplit(amount = Money(23_405), categoryId = 11)),
        )
        val form = TransactionForm.from(saved, ist)
        assertEquals("1234.05", form.amountText)
        assertEquals(LocalTime.of(10, 0), form.time)
        assertEquals(listOf("1000", "234.05"), form.splits.map { it.amountText })

        assertEquals(saved, form.toTransaction(ist), "unchanged form gives back the same transaction")
        assertEquals(55L, form.copy(note = "x").toTransaction(ist).merchantId)
        assertNull(form.copy(merchant = "Zomato").toTransaction(ist).merchantId, "renamed merchant drops the old link")
    }

    @Test
    fun refundFormIsPrefilledFromTheExpense() {
        val expenseTxn = Transaction(
            id = 9, type = TransactionType.EXPENSE, direction = Direction.DEBIT, amount = Money(50_000),
            occurredAt = Instant.parse("2026-11-01T10:00:00Z"), accountId = 3, merchantName = "Amazon", categoryId = 12,
        )
        val refund = TransactionForm.refundOf(expenseTxn, date, time)
        assertEquals(TransactionType.REFUND, refund.type)
        assertEquals(9L, refund.linkedTransactionId)
        assertEquals(3L, refund.accountId)
        assertEquals("Amazon", refund.merchant)
        assertNull(refund.withType(TransactionType.EXPENSE).linkedTransactionId)
    }
}
