package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.domain.validation.TransactionValidator
import app.spendsense.core.domain.validation.ValidationError
import java.util.UUID
import javax.inject.Inject

sealed interface SaveResult {
    data class Saved(val id: Long) : SaveResult
    data class Invalid(val errors: List<ValidationError>) : SaveResult
}

/**
 * Creates or edits a transaction entered by the user.
 *
 * - New manual entries are confirmed straight away and get a MANUAL source record.
 * - A category chosen by the user is marked [CategorySource.USER], so automatic
 *   categorisation never overwrites it.
 * - Edits keep the original source and status, and set [Transaction.isUserEdited].
 */
class SaveTransactionUseCase @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val learn: LearnFromUserCategoryUseCase,
) {

    suspend operator fun invoke(draft: Transaction): SaveResult {
        val existing = if (draft.id != 0L) transactions.get(draft.id) else null
        val toSave = if (existing == null) prepareNew(draft) else prepareEdit(existing, draft)

        val errors = validator(toSave).validate(toSave)
        if (errors.isNotEmpty()) return SaveResult.Invalid(errors)

        val result = if (existing == null) {
            val id = transactions.insert(
                toSave,
                NewSource(type = SourceType.MANUAL, fingerprint = "manual:${UUID.randomUUID()}"),
            )
            SaveResult.Saved(id)
        } else {
            transactions.update(toSave)
            SaveResult.Saved(toSave.id)
        }
        // Teach the categorisation engine when the user picks a category for a merchant.
        val chosen = toSave.categoryId
        val changedByUser = toSave.categorySource == CategorySource.USER &&
            (existing == null || existing.categoryId != chosen || existing.subcategoryId != toSave.subcategoryId)
        if (chosen != null && changedByUser && toSave.splits.isEmpty()) {
            learn(toSave.merchantName, chosen, toSave.subcategoryId)
        }
        // Editing a detected transaction is a decision about its payee: remember it for next time.
        if (existing != null && toSave.primarySource != SourceType.MANUAL) learn.rememberPayee(toSave)
        return result
    }

    /** A detected transaction the user confirmed as it was. */
    suspend fun rememberDecision(txn: Transaction) = learn.rememberPayee(txn)

    private fun prepareNew(draft: Transaction): Transaction = draft.copy(
        id = 0,
        status = TransactionStatus.CONFIRMED,
        primarySource = SourceType.MANUAL,
        categorySource = if (draft.hasCategory()) CategorySource.USER else CategorySource.NONE,
        categoryConfidence = Confidence.CERTAIN,
        isUserEdited = false,
    )

    private fun prepareEdit(existing: Transaction, draft: Transaction): Transaction {
        val categoryChanged = existing.categoryId != draft.categoryId ||
            existing.subcategoryId != draft.subcategoryId ||
            existing.splits.map { it.categoryId to it.subcategoryId } != draft.splits.map { it.categoryId to it.subcategoryId }
        return draft.copy(
            primarySource = existing.primarySource,
            status = existing.status,
            categorySource = when {
                !draft.hasCategory() -> CategorySource.NONE
                categoryChanged -> CategorySource.USER
                else -> existing.categorySource
            },
            categoryConfidence = if (categoryChanged) Confidence.CERTAIN else existing.categoryConfidence,
            isUserEdited = true,
        )
    }

    private fun Transaction.hasCategory() = categoryId != null || splits.any { it.categoryId != null }

    /** Loads everything the transaction refers to, then validates synchronously. */
    private suspend fun validator(txn: Transaction): TransactionValidator {
        val accountMap = mutableMapOf<Long, Account>()
        listOfNotNull(txn.accountId, txn.counterAccountId).forEach { id -> accounts.get(id)?.let { accountMap[id] = it } }

        val categoryIds = (listOf(txn.categoryId) + txn.splits.map { it.categoryId }).filterNotNull().toSet()
        val subcategoryIds = (listOf(txn.subcategoryId) + txn.splits.map { it.subcategoryId }).filterNotNull().toSet()
        val categoryMap = mutableMapOf<Long, Category>()
        categoryIds.forEach { id -> categories.getCategory(id)?.let { categoryMap[id] = it } }
        val subcategoryMap = mutableMapOf<Long, Subcategory>()
        subcategoryIds.forEach { id -> categories.getSubcategory(id)?.let { subcategoryMap[id] = it } }

        val original = txn.linkedTransactionId?.let { transactions.get(it) }
        val refunds = txn.linkedTransactionId?.let { transactions.refundsOf(it) }.orEmpty()

        return TransactionValidator(
            accounts = accountMap::get,
            categories = categoryMap::get,
            subcategories = subcategoryMap::get,
            transactions = { id -> if (id == original?.id) original else null },
            refundsOf = { refunds },
        )
    }
}

class DeleteTransactionUseCase @Inject constructor(private val transactions: TransactionRepository) {
    /** Deletes a transaction with its splits and sources. Refunds that pointed at it are unlinked. */
    suspend operator fun invoke(id: Long) = transactions.delete(id)
}
