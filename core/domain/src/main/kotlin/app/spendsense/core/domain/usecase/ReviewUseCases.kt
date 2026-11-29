package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.ReviewRepository
import app.spendsense.core.domain.repository.TransactionRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** An open review with the transaction it is about. */
data class ReviewItem(val review: DetectionReview, val transaction: Transaction)

/** The review queue, newest transaction first. */
class ObserveReviewQueueUseCase @Inject constructor(
    private val reviews: ReviewRepository,
    private val transactions: TransactionRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(): Flow<List<ReviewItem>> = reviews.observeOpen().flatMapLatest { open ->
        if (open.isEmpty()) {
            flowOf(emptyList())
        } else {
            combine(open.map { review -> transactions.observe(review.transactionId).map { txn -> txn?.let { ReviewItem(review, it) } } }) { items ->
                items.filterNotNull().sortedByDescending { it.transaction.occurredAt }
            }
        }
    }
}

/** Why a review could not be closed as asked. The transaction stays in the queue. */
enum class ReviewBlock {
    NOT_FOUND,

    /** The kind of transaction is unknown: pick one (or edit) first. */
    CHOOSE_TYPE,

    /** No account matched the message: the user must say which account it was. */
    CHOOSE_ACCOUNT,

    /** The change would break a rule (for example a category of the wrong kind). */
    INVALID,
}

sealed interface ReviewActionResult {
    data object Done : ReviewActionResult
    data class Blocked(val reason: ReviewBlock) : ReviewActionResult
}

/**
 * Closes reviews. Every path goes through [ReviewRepository.resolve], which sets the transaction's
 * status and deletes the masked excerpt in one step. Nothing here confirms a transaction the
 * user has not looked at: each function is one explicit user decision.
 */
class ResolveReviewUseCase @Inject constructor(
    private val reviews: ReviewRepository,
    private val transactions: TransactionRepository,
    private val save: SaveTransactionUseCase,
) {

    /** "Looks right": confirm the detection as it is. */
    suspend fun confirm(reviewId: Long): ReviewActionResult {
        val (review, txn) = load(reviewId) ?: return blocked(ReviewBlock.NOT_FOUND)
        readiness(txn)?.let { return blocked(it) }
        reviews.resolve(review.id, ReviewResolution.CONFIRMED, TransactionStatus.CONFIRMED)
        return ReviewActionResult.Done
    }

    /**
     * One-tap answer to "what was this?" (spent at a shop, sent to a person, income, refund).
     * The type is saved as a user edit even if the review then cannot close for lack of an account.
     */
    suspend fun confirmAs(reviewId: Long, type: TransactionType): ReviewActionResult {
        val (review, txn) = load(reviewId) ?: return blocked(ReviewBlock.NOT_FOUND)
        require(type in quickChoices(txn.direction)) { "$type is not a quick choice for a ${txn.direction}" }
        val keepCategory = type.isCategorised && type.categoryKind == txn.type.categoryKind
        val changed = txn.copy(
            type = type,
            counterAccountId = null,
            categoryId = if (keepCategory) txn.categoryId else null,
            subcategoryId = if (keepCategory) txn.subcategoryId else null,
            splits = if (keepCategory) txn.splits else emptyList(),
            linkedTransactionId = if (type == TransactionType.REFUND) txn.linkedTransactionId else null,
        )
        if (changed != txn) {
            when (save(changed)) {
                is SaveResult.Saved -> Unit
                is SaveResult.Invalid -> return blocked(ReviewBlock.INVALID)
            }
        }
        readiness(changed)?.let { return blocked(it) }
        reviews.resolve(review.id, ReviewResolution.EDITED_AND_CONFIRMED, TransactionStatus.CONFIRMED)
        return ReviewActionResult.Done
    }

    /** "Not a transaction": kept as rejected so the same message is never imported again. */
    suspend fun reject(reviewId: Long): ReviewActionResult {
        val (review, _) = load(reviewId) ?: return blocked(ReviewBlock.NOT_FOUND)
        reviews.resolve(review.id, ReviewResolution.REJECTED, TransactionStatus.REJECTED)
        return ReviewActionResult.Done
    }

    /** "Already recorded": the duplicate is hidden and its message stays known. */
    suspend fun markDuplicate(reviewId: Long): ReviewActionResult {
        val (review, _) = load(reviewId) ?: return blocked(ReviewBlock.NOT_FOUND)
        reviews.resolve(review.id, ReviewResolution.MERGED_AS_DUPLICATE, TransactionStatus.REJECTED)
        return ReviewActionResult.Done
    }

    /** Called after the user saved a pending transaction in the full editor. */
    suspend fun confirmAfterEdit(transactionId: Long): ReviewActionResult {
        val txn = transactions.get(transactionId) ?: return blocked(ReviewBlock.NOT_FOUND)
        if (txn.status != TransactionStatus.PENDING_REVIEW) return ReviewActionResult.Done
        readiness(txn)?.let { return blocked(it) }
        val review = reviews.forTransaction(transactionId)
        if (review != null && review.isOpen) {
            reviews.resolve(review.id, ReviewResolution.EDITED_AND_CONFIRMED, TransactionStatus.CONFIRMED)
        } else {
            transactions.update(txn.copy(status = TransactionStatus.CONFIRMED))
        }
        return ReviewActionResult.Done
    }

    private suspend fun load(reviewId: Long): Pair<DetectionReview, Transaction>? {
        val review = reviews.byId(reviewId)?.takeIf { it.isOpen } ?: return null
        val txn = transactions.get(review.transactionId) ?: return null
        return review to txn
    }

    private fun readiness(txn: Transaction): ReviewBlock? = when {
        txn.type == TransactionType.UNKNOWN -> ReviewBlock.CHOOSE_TYPE
        txn.accountId == null -> ReviewBlock.CHOOSE_ACCOUNT
        else -> null
    }

    private fun blocked(reason: ReviewBlock) = ReviewActionResult.Blocked(reason)

    companion object {
        /**
         * The answers offered as buttons. Moves between the user's own accounts and card bill
         * payments need a second account, so they go through the editor instead.
         */
        fun quickChoices(direction: Direction): List<TransactionType> = when (direction) {
            Direction.DEBIT -> listOf(TransactionType.EXPENSE, TransactionType.PERSON_TRANSFER)
            Direction.CREDIT -> listOf(TransactionType.INCOME, TransactionType.REFUND, TransactionType.PERSON_TRANSFER)
        }
    }
}
