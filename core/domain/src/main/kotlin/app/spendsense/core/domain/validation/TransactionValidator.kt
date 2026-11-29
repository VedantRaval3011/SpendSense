package app.spendsense.core.domain.validation

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType

/**
 * Checks a transaction against the rest of the user's data before it is saved. The
 * [Transaction] constructor already rejects combinations that are wrong on their own.
 */
class TransactionValidator(
    private val accounts: (Long) -> Account?,
    private val categories: (Long) -> Category?,
    private val subcategories: (Long) -> Subcategory?,
    private val transactions: (Long) -> Transaction?,
    /** Already-confirmed refunds of a given expense, excluding the one being validated. */
    private val refundsOf: (Long) -> List<Transaction>,
) {

    fun validate(txn: Transaction): List<ValidationError> = buildList {
        val account = txn.accountId?.let(accounts)
        if (txn.accountId != null && account == null) add(ValidationError.AccountNotFound)
        if (account != null && account.currencyCode != txn.amount.currencyCode) add(ValidationError.CurrencyMismatch)

        txn.counterAccountId?.let { id ->
            val counter = accounts(id)
            when {
                counter == null -> add(ValidationError.AccountNotFound)
                txn.type.counterAccountType != null && counter.type != txn.type.counterAccountType ->
                    add(ValidationError.WrongDestinationAccountType(txn.type.counterAccountType!!))
                counter.currencyCode != txn.amount.currencyCode -> add(ValidationError.CurrencyMismatch)
            }
        }

        if (txn.amount.minorUnits == 0L) add(ValidationError.ZeroAmount)

        val categoryRefs = if (txn.splits.isEmpty()) {
            listOf(txn.categoryId to txn.subcategoryId)
        } else {
            txn.splits.map { it.categoryId to it.subcategoryId }
        }
        categoryRefs.forEach { (categoryId, subcategoryId) -> checkCategory(txn, categoryId, subcategoryId) }

        if (txn.type == TransactionType.REFUND && txn.linkedTransactionId != null) {
            val original = transactions(txn.linkedTransactionId)
            when {
                original == null -> add(ValidationError.OriginalNotFound)
                original.type != TransactionType.EXPENSE -> add(ValidationError.RefundOfNonExpense)
                original.amount.currencyCode != txn.amount.currencyCode -> add(ValidationError.CurrencyMismatch)
                else -> {
                    val alreadyRefunded = refundsOf(original.id)
                        .filter { it.id != txn.id && it.status == TransactionStatus.CONFIRMED }
                        .sumOf { it.amount.minorUnits }
                    if (alreadyRefunded + txn.amount.minorUnits > original.amount.minorUnits) {
                        add(ValidationError.RefundExceedsOriginal)
                    }
                }
            }
        }
    }

    private fun MutableList<ValidationError>.checkCategory(txn: Transaction, categoryId: Long?, subcategoryId: Long?) {
        if (categoryId == null) return
        if (!txn.type.isCategorised) {
            add(ValidationError.CategoryNotAllowed)
            return
        }
        val category = categories(categoryId)
        if (category == null) {
            add(ValidationError.CategoryNotFound)
            return
        }
        val requiredKind = txn.type.categoryKind
        if (requiredKind != null && category.kind != requiredKind) add(ValidationError.CategoryKindMismatch)
        if (subcategoryId != null) {
            val subcategory = subcategories(subcategoryId)
            if (subcategory == null || subcategory.categoryId != categoryId) add(ValidationError.SubcategoryMismatch)
        }
    }
}

sealed interface ValidationError {
    data object AccountNotFound : ValidationError
    data object CurrencyMismatch : ValidationError
    data class WrongDestinationAccountType(val required: app.spendsense.core.domain.model.AccountType) : ValidationError
    data object ZeroAmount : ValidationError
    data object CategoryNotAllowed : ValidationError
    data object CategoryNotFound : ValidationError
    data object CategoryKindMismatch : ValidationError
    data object SubcategoryMismatch : ValidationError
    data object OriginalNotFound : ValidationError
    data object RefundOfNonExpense : ValidationError
    data object RefundExceedsOriginal : ValidationError
}
