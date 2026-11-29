package app.spendsense.feature.transactions.editor

import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CounterAccountRule
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionType
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** One part of a split while it is being edited. */
data class SplitDraft(
    val categoryId: Long? = null,
    val subcategoryId: Long? = null,
    val amountText: String = "",
)

/** Problems the form can detect on its own, before the domain validator runs. */
enum class FormError {
    TYPE_REQUIRED,
    AMOUNT_REQUIRED,
    AMOUNT_INVALID,
    AMOUNT_ZERO,
    ACCOUNT_REQUIRED,
    DESTINATION_REQUIRED,
    SAME_ACCOUNT,
    SPLIT_AMOUNT_INVALID,
    SPLITS_DO_NOT_ADD_UP,
    SPLIT_NEEDS_TWO_PARTS,
}

/**
 * Everything the user has typed into the transaction editor. Pure Kotlin, so all form rules are
 * unit-tested without Android. Converting to a [Transaction] goes through [validate] first.
 */
data class TransactionForm(
    val date: LocalDate,
    val time: LocalTime,
    val type: TransactionType = TransactionType.EXPENSE,
    /** Only meaningful for PERSON_TRANSFER (sent = DEBIT, received = CREDIT). */
    val direction: Direction = Direction.DEBIT,
    val amountText: String = "",
    val accountId: Long? = null,
    val counterAccountId: Long? = null,
    val merchant: String = "",
    val categoryId: Long? = null,
    val subcategoryId: Long? = null,
    val paymentMethod: PaymentMethod? = null,
    val description: String = "",
    val note: String = "",
    val referenceNumber: String = "",
    val splits: List<SplitDraft> = emptyList(),
    val linkedTransactionId: Long? = null,
    /** The saved transaction being edited, so fields the form doesn't show are preserved. */
    val original: Transaction? = null,
) {
    val isEditing: Boolean get() = original != null
    val isSplit: Boolean get() = splits.isNotEmpty()

    /** Which category list to offer, or null when this type has no category. */
    val categoryKind: CategoryKind?
        get() = categoryKindFor(type, direction)

    val needsDestination: Boolean get() = type.counterAccount != CounterAccountRule.NONE

    val amountMinor: Long? get() = Money.parseMajor(amountText)?.minorUnits

    /** Amount not yet assigned to split parts (negative when parts exceed the total). */
    val unallocatedMinor: Long?
        get() {
            val total = amountMinor ?: return null
            val parts = splits.map { Money.parseMajor(it.amountText)?.minorUnits ?: 0L }
            return total - parts.sum()
        }

    /**
     * Changes the type and drops anything the new type can't have, so the form never holds an
     * impossible combination (an income category on an expense, a destination on an income…).
     */
    fun withType(newType: TransactionType): TransactionForm {
        val newDirection = if (newType.supports(direction)) direction else newType.allowedDirections.first()
        val keepCategory = categoryKindFor(newType, newDirection) == categoryKind && categoryKindFor(newType, newDirection) != null
        return copy(
            type = newType,
            direction = newDirection,
            counterAccountId = if (newType.counterAccount == CounterAccountRule.NONE) null else counterAccountId,
            categoryId = if (keepCategory) categoryId else null,
            subcategoryId = if (keepCategory) subcategoryId else null,
            splits = if (keepCategory) splits else emptyList(),
            linkedTransactionId = if (newType == TransactionType.REFUND) linkedTransactionId else null,
        )
    }

    fun withDirection(newDirection: Direction): TransactionForm {
        if (!type.supports(newDirection)) return this
        val kindChanges = categoryKindFor(type, newDirection) != categoryKind
        return copy(
            direction = newDirection,
            categoryId = if (kindChanges) null else categoryId,
            subcategoryId = if (kindChanges) null else subcategoryId,
            splits = if (kindChanges) emptyList() else splits,
        )
    }

    fun withCategory(id: Long?): TransactionForm =
        if (id == categoryId) this else copy(categoryId = id, subcategoryId = null)

    /** Turns a single-category transaction into two parts, the first keeping the current category. */
    fun startSplit(): TransactionForm =
        if (isSplit || categoryKind == null) {
            this
        } else {
            copy(
                splits = listOf(SplitDraft(categoryId, subcategoryId, amountText), SplitDraft()),
                categoryId = null,
                subcategoryId = null,
            )
        }

    fun stopSplit(): TransactionForm =
        copy(splits = emptyList(), categoryId = splits.firstOrNull()?.categoryId, subcategoryId = splits.firstOrNull()?.subcategoryId)

    fun validate(): List<FormError> = buildList {
        val amount = amountMinor
        when {
            amountText.isBlank() -> add(FormError.AMOUNT_REQUIRED)
            amount == null -> add(FormError.AMOUNT_INVALID)
            amount == 0L -> add(FormError.AMOUNT_ZERO)
        }
        if (type == TransactionType.UNKNOWN) add(FormError.TYPE_REQUIRED)
        if (accountId == null) add(FormError.ACCOUNT_REQUIRED)
        if (type.counterAccount == CounterAccountRule.REQUIRED && counterAccountId == null) add(FormError.DESTINATION_REQUIRED)
        if (counterAccountId != null && counterAccountId == accountId) add(FormError.SAME_ACCOUNT)
        if (isSplit) {
            if (splits.size < 2) add(FormError.SPLIT_NEEDS_TWO_PARTS)
            val parts = splits.map { Money.parseMajor(it.amountText)?.minorUnits }
            if (parts.any { it == null || it == 0L }) {
                add(FormError.SPLIT_AMOUNT_INVALID)
            } else if (amount != null && parts.sumOf { it!! } != amount) {
                add(FormError.SPLITS_DO_NOT_ADD_UP)
            }
        }
    }

    /** Builds the transaction to save. Call only when [validate] returned no errors. */
    fun toTransaction(zone: ZoneId): Transaction {
        check(validate().isEmpty()) { "Form is not valid" }
        val amount = Money(amountMinor!!)
        val base = original ?: Transaction(
            id = 0,
            type = type,
            direction = direction,
            amount = amount,
            occurredAt = date.atTime(time).atZone(zone).toInstant(),
            accountId = accountId,
        )
        return base.copy(
            type = type,
            direction = direction,
            amount = amount,
            occurredAt = date.atTime(time).atZone(zone).toInstant(),
            accountId = accountId,
            counterAccountId = if (type.counterAccount == CounterAccountRule.NONE) null else counterAccountId,
            merchantName = merchant.trim().ifEmpty { null },
            // A renamed merchant must be matched again; the old link no longer applies.
            merchantId = if (original != null && original.merchantName == merchant.trim().ifEmpty { null }) original.merchantId else null,
            description = description.trim().ifEmpty { null },
            note = note.trim().ifEmpty { null },
            categoryId = if (isSplit || categoryKind == null) null else categoryId,
            subcategoryId = if (isSplit || categoryKind == null) null else subcategoryId,
            paymentMethod = paymentMethod,
            referenceNumber = referenceNumber.trim().ifEmpty { null },
            linkedTransactionId = if (type == TransactionType.REFUND) linkedTransactionId else null,
            splits = if (isSplit) {
                splits.map { TransactionSplit(amount = Money(Money.parseMajor(it.amountText)!!.minorUnits), categoryId = it.categoryId, subcategoryId = it.subcategoryId) }
            } else {
                emptyList()
            },
        )
    }

    companion object {
        fun categoryKindFor(type: TransactionType, direction: Direction): CategoryKind? = when (type) {
            TransactionType.EXPENSE, TransactionType.REFUND -> CategoryKind.EXPENSE
            TransactionType.INCOME -> CategoryKind.INCOME
            TransactionType.PERSON_TRANSFER -> if (direction == Direction.DEBIT) CategoryKind.EXPENSE else CategoryKind.INCOME
            else -> null
        }

        fun new(type: TransactionType, date: LocalDate, time: LocalTime, accountId: Long?): TransactionForm =
            TransactionForm(date = date, time = time, accountId = accountId).withType(type)

        /** A refund of [expense], prefilled with its account, merchant and category. */
        fun refundOf(expense: Transaction, date: LocalDate, time: LocalTime): TransactionForm = TransactionForm(
            date = date,
            time = time,
            type = TransactionType.REFUND,
            direction = Direction.CREDIT,
            accountId = expense.accountId,
            merchant = expense.merchantName.orEmpty(),
            categoryId = expense.categoryId,
            subcategoryId = expense.subcategoryId,
            paymentMethod = expense.paymentMethod,
            linkedTransactionId = expense.id,
        )

        fun from(transaction: Transaction, zone: ZoneId): TransactionForm {
            val local = transaction.occurredAt.atZone(zone)
            return TransactionForm(
                date = local.toLocalDate(),
                time = local.toLocalTime(),
                type = transaction.type,
                direction = transaction.direction,
                amountText = formatInput(transaction.amount.minorUnits),
                accountId = transaction.accountId,
                counterAccountId = transaction.counterAccountId,
                merchant = transaction.merchantName.orEmpty(),
                categoryId = transaction.categoryId,
                subcategoryId = transaction.subcategoryId,
                paymentMethod = transaction.paymentMethod,
                description = transaction.description.orEmpty(),
                note = transaction.note.orEmpty(),
                referenceNumber = transaction.referenceNumber.orEmpty(),
                splits = transaction.splits.map { SplitDraft(it.categoryId, it.subcategoryId, formatInput(it.amount.minorUnits)) },
                linkedTransactionId = transaction.linkedTransactionId,
                original = transaction,
            )
        }

        private fun formatInput(minor: Long): String {
            val paise = minor % 100
            return if (paise == 0L) "${minor / 100}" else "${minor / 100}.${paise.toString().padStart(2, '0')}"
        }
    }
}
