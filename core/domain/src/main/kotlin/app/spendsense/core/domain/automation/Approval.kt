package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.ApprovalMode
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.PayeeMemory
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import java.time.Instant

/** Learning and applying [PayeeMemory]. */
object PayeeMemoryPolicy {

    /** Kinds a payee can be remembered as: the ones that don't involve a second account of the user's. */
    private val rememberable = setOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.REFUND, TransactionType.PERSON_TRANSFER)

    /** The memory after the user settled [txn]; null if there is nothing to remember. */
    fun learn(existing: PayeeMemory?, txn: Transaction, now: Instant): PayeeMemory? {
        val merchantId = txn.merchantId ?: return null
        if (txn.type !in rememberable || txn.direction !in txn.type.allowedDirections) return null
        val sameType = existing?.type == txn.type
        val categorised = txn.type.isCategorised && txn.splits.isEmpty()
        return PayeeMemory(
            id = existing?.id ?: 0,
            merchantId = merchantId,
            direction = txn.direction,
            type = txn.type,
            categoryId = if (categorised) txn.categoryId ?: existing?.categoryId?.takeIf { sameType } else null,
            subcategoryId = if (categorised) (if (txn.categoryId != null) txn.subcategoryId else existing?.subcategoryId?.takeIf { sameType }) else null,
            displayName = txn.merchantName ?: existing?.displayName,
            timesConfirmed = if (sameType) existing!!.timesConfirmed + 1 else 1,
            lastConfirmedAt = now,
        )
    }

    /** Whether [memory] may set the type of a new detection classified as [classified]. */
    fun appliesTo(memory: PayeeMemory, classified: Classification): Boolean =
        memory.direction == classified.direction &&
            memory.type in rememberable &&
            classified.direction in memory.type.allowedDirections &&
            // A recognised move between the user's own accounts is never overridden. (A possible
            // leg with no named account reaches here only if no matching other side was found.)
            classified.counterAccountId == null
}

/** [reasons] are always the original doubts, also for an automatic approval: they say why it was uncertain. */
data class ApprovalDecision(val status: TransactionStatus, val reasons: Set<ReviewReason>, val autoApproved: Boolean)

/**
 * Whether a new detection is confirmed without asking. Never, whatever the setting, when it
 * could double-count (possible duplicate, sources disagree) or can't be placed (unknown account
 * or kind). Anything confirmed this way stays listed as "approved automatically".
 */
object ApprovalPolicy {
    val NEVER_AUTOMATIC = setOf(
        ReviewReason.POSSIBLE_DUPLICATE,
        ReviewReason.CONFLICTING_SOURCES,
        ReviewReason.UNKNOWN_ACCOUNT,
        ReviewReason.UNKNOWN_TYPE,
    )

    /** Doubts a remembered decision answers: what kind it is, whether the parser was sure, who the merchant is. */
    private val answeredByMemory = setOf(ReviewReason.LOW_CONFIDENCE, ReviewReason.UNKNOWN_TYPE, ReviewReason.UNKNOWN_MERCHANT)

    fun decide(base: ReviewOutcome, remembered: Boolean, categoryRemembered: Boolean, mode: ApprovalMode): ApprovalDecision {
        if (base.status == TransactionStatus.CONFIRMED) return ApprovalDecision(base.status, base.reasons, autoApproved = false)
        val remaining = if (remembered && mode != ApprovalMode.OFF) {
            base.reasons - answeredByMemory - (if (categoryRemembered) setOf(ReviewReason.UNCATEGORISED) else emptySet())
        } else {
            base.reasons
        }
        val approve = remaining.none { it in NEVER_AUTOMATIC } && when (mode) {
            ApprovalMode.OFF -> false
            ApprovalMode.REMEMBERED -> remembered
            ApprovalMode.EVERYTHING_SAFE -> true
        }
        return if (approve) ApprovalDecision(TransactionStatus.CONFIRMED, base.reasons, autoApproved = true)
        else ApprovalDecision(TransactionStatus.PENDING_REVIEW, base.reasons, autoApproved = false)
    }
}

