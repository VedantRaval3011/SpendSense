package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.automation.CategorisationEngine
import app.spendsense.core.domain.automation.CategoryDecision
import app.spendsense.core.domain.automation.CategoryIndex
import app.spendsense.core.domain.automation.Classification
import app.spendsense.core.domain.automation.DedupDecision
import app.spendsense.core.domain.automation.DedupEngine
import app.spendsense.core.domain.automation.LearningPolicy
import app.spendsense.core.domain.automation.RuleChange
import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.automation.MerchantNormalizer
import app.spendsense.core.domain.automation.RefundLinker
import app.spendsense.core.domain.automation.ReviewPolicy
import app.spendsense.core.domain.automation.TransferMatcher
import app.spendsense.core.domain.automation.TransferPairing
import app.spendsense.core.domain.automation.TypeClassifier
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.CounterAccountRule
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.MerchantRepository
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.repository.ReviewRepository
import app.spendsense.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import app.spendsense.core.domain.automation.ApprovalPolicy
import app.spendsense.core.domain.automation.PayeeMemoryPolicy
import app.spendsense.core.domain.repository.UserPreferencesRepository
import javax.inject.Inject

sealed interface ProcessOutcome {
    /** This exact message was processed before. Nothing changed. */
    data object AlreadySeen : ProcessOutcome

    data class Created(val transactionId: Long, val status: TransactionStatus, val reasons: Set<ReviewReason>) : ProcessOutcome

    /** Same transaction as an existing one; recorded as an extra source. */
    data class Merged(val transactionId: Long) : ProcessOutcome

    /** Completed a move between own accounts that was already half-recorded. */
    data class Paired(val transactionId: Long) : ProcessOutcome
}

/**
 * The single processing pipeline every automatic source goes through (SMS, notifications,
 * statement rows): skip already-seen messages → match accounts and type → pair transfers →
 * detect duplicates → clean the merchant → categorise → link refunds → decide whether it needs
 * review → save. All rules live in the `automation` package and are tested there.
 */
class ProcessDetectionUseCase @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val merchants: MerchantRepository,
    private val reviews: ReviewRepository,
    private val clock: Clock,
    private val zone: ZoneId,
    private val preferences: UserPreferencesRepository,
) {

    suspend operator fun invoke(detection: Detection): ProcessOutcome {
        if (transactions.sourceExists(detection.fingerprint)) return ProcessOutcome.AlreadySeen

        val accountList = accounts.observeAccounts(includeArchived = true).first()
        val classification = TypeClassifier.classify(detection, accountList)
        val source = NewSource(
            type = detection.source,
            fingerprint = detection.fingerprint,
            origin = detection.origin,
            confidence = detection.confidence,
            parserVersion = detection.parserVersion,
            importId = detection.importId,
        )
        val candidates = transactions.candidatesNear(
            amountMinor = detection.amount.minorUnits,
            currencyCode = detection.amount.currencyCode,
            from = detection.occurredAt.minus(SEARCH_WINDOW),
            to = detection.occurredAt.plus(SEARCH_WINDOW),
        )

        TransferMatcher.find(detection, classification, candidates, accountList)?.let { pairing ->
            completeTransfer(pairing)
            transactions.addSource(pairing.existingId, source)
            return ProcessOutcome.Paired(pairing.existingId)
        }

        val dedup = DedupEngine(zone).evaluate(detection, classification, candidates)
        if (dedup is DedupDecision.Duplicate) {
            enrich(dedup.transactionId, detection, classification)
            transactions.addSource(dedup.transactionId, source)
            return ProcessOutcome.Merged(dedup.transactionId)
        }

        val merchantKey = detection.counterparty?.let(MerchantNormalizer::key)?.takeIf { it.isNotBlank() }
        val merchantId = merchantKey?.let { key -> merchants.findByKey(key)?.id ?: merchants.create(MerchantNormalizer.displayName(detection.counterparty!!), key) }
        // What the user decided for this payee last time: kind, category, name.
        val memory = merchantId?.let { merchants.payeeMemory(it, classification.direction) }
            ?.takeIf { PayeeMemoryPolicy.appliesTo(it, classification) }
        val effective = if (memory != null) {
            classification.copy(type = memory.type, reasons = classification.reasons - ReviewReason.UNKNOWN_TYPE)
        } else {
            classification
        }
        val merchantName = memory?.displayName
            ?: detection.counterparty?.let(MerchantNormalizer::displayName)?.takeIf { it.isNotBlank() }

        val kind = categoryKindFor(effective.type)
        val rememberedCategory = memory?.categoryId?.takeIf { kind != null && categoryKindOf(it) == kind }?.let {
            CategoryDecision(it, memory.subcategoryId, CategorySource.MERCHANT_PREFERENCE, Confidence(95))
        }
        val category = rememberedCategory ?: kind?.let { categorise(merchantKey, detection.description, it) }

        val linked = if (effective.type == TransactionType.REFUND) {
            val since = detection.occurredAt.minus(Duration.ofDays(RefundLinker.LOOKBACK_DAYS))
            val expenses = transactions.expensesBetween(since, detection.occurredAt)
            val refunded = expenses.associate { it.id to transactionsRefundedSoFar(it.id) }
            RefundLinker.find(detection.amount.minorUnits, merchantKey, detection.occurredAt, expenses) { id -> refunded[id] ?: 0L }
        } else {
            null
        }

        val base = ReviewPolicy.decide(
            parserConfidence = detection.confidence.value,
            classification = effective,
            categoryDecision = category,
            needsCategory = kind != null,
            possibleDuplicate = dedup is DedupDecision.Possible,
        )
        val outcome = ApprovalPolicy.decide(
            base = base,
            remembered = memory != null,
            categoryRemembered = rememberedCategory != null,
            mode = preferences.preferences.first().approvalMode,
        )

        val transaction = Transaction(
            id = 0,
            type = effective.type,
            direction = effective.direction,
            amount = detection.amount,
            occurredAt = detection.occurredAt,
            accountId = classification.accountId,
            counterAccountId = classification.counterAccountId,
            merchantId = merchantId,
            merchantName = merchantName,
            description = detection.description,
            categoryId = category?.categoryId,
            subcategoryId = category?.subcategoryId,
            categorySource = category?.source ?: CategorySource.NONE,
            categoryConfidence = category?.confidence ?: Confidence(0),
            paymentMethod = detection.paymentMethod,
            referenceNumber = detection.referenceNumber,
            linkedTransactionId = linked,
            status = outcome.status,
            primarySource = detection.source,
        )
        val id = transactions.insert(transaction, source)
        if (outcome.reasons.isNotEmpty() || outcome.autoApproved) {
            val reviewId = reviews.create(
                DetectionReview(
                    id = 0,
                    transactionId = id,
                    reasons = outcome.reasons,
                    confidence = detection.confidence,
                    maskedExcerpt = detection.maskedExcerpt,
                    createdAt = clock.instant(),
                ),
            )
            // Kept, closed, so the user can see what was approved for them and why it was uncertain.
            if (outcome.autoApproved) reviews.resolve(reviewId, ReviewResolution.AUTO_APPROVED, TransactionStatus.CONFIRMED)
        }
        return ProcessOutcome.Created(id, outcome.status, outcome.reasons)
    }

    private suspend fun transactionsRefundedSoFar(expenseId: Long): Long =
        transactions.refundsOf(expenseId).filter { it.status == TransactionStatus.CONFIRMED }.sumOf { it.amount.minorUnits }

    private suspend fun categorise(merchantKey: String?, description: String?, kind: CategoryKind): CategoryDecision? {
        val index = CategoryIndex(categories.observeAllCategories().first(), categories.observeAllSubcategories().first())
        return CategorisationEngine(merchants.enabledRules(), index).categorise(merchantKey, description, kind)
    }

    /** Turns the half-recorded side into one move between own accounts and confirms it if that was all it lacked. */
    private suspend fun completeTransfer(pairing: TransferPairing) {
        val existing = transactions.get(pairing.existingId) ?: return
        val review = reviews.forTransaction(existing.id)
        val onlyMissingAccountOrType = review == null || review.reasons.all { it == ReviewReason.UNKNOWN_ACCOUNT || it == ReviewReason.UNKNOWN_TYPE }
        val confirm = existing.status == TransactionStatus.CONFIRMED || onlyMissingAccountOrType
        transactions.update(
            existing.copy(
                type = pairing.type,
                direction = Direction.DEBIT,
                accountId = pairing.fromAccountId,
                counterAccountId = pairing.toAccountId,
                categoryId = null,
                subcategoryId = null,
                categorySource = CategorySource.NONE,
                splits = emptyList(),
                status = if (confirm) TransactionStatus.CONFIRMED else existing.status,
            ),
        )
        if (confirm && review != null && review.isOpen) {
            reviews.resolve(review.id, ReviewResolution.CONFIRMED, TransactionStatus.CONFIRMED)
        }
    }

    /** Fills gaps in an existing transaction from a second sighting, without touching the user's edits. */
    private suspend fun enrich(transactionId: Long, detection: Detection, classification: Classification) {
        val existing = transactions.get(transactionId) ?: return
        if (existing.isUserEdited) return
        val merchantName = existing.merchantName ?: detection.counterparty?.let(MerchantNormalizer::displayName)?.takeIf { it.isNotBlank() }
        var updated = existing.copy(
            referenceNumber = existing.referenceNumber ?: detection.referenceNumber,
            merchantName = merchantName,
            paymentMethod = existing.paymentMethod ?: detection.paymentMethod,
            accountId = existing.accountId ?: classification.accountId?.takeIf { existing.type.counterAccount == CounterAccountRule.NONE },
        )
        val kind = categoryKindFor(updated.type)
        if (kind != null && existing.splits.isEmpty()) {
            val key = merchantName?.let(MerchantNormalizer::key)
            categorise(key, detection.description ?: existing.description, kind)?.let { decision ->
                if (CategorisationEngine.mayReplace(existing.categorySource, decision.source)) {
                    updated = updated.copy(
                        categoryId = decision.categoryId,
                        subcategoryId = decision.subcategoryId,
                        categorySource = decision.source,
                        categoryConfidence = decision.confidence,
                    )
                }
            }
        }
        if (updated != existing) transactions.update(updated)
    }

    private suspend fun categoryKindOf(categoryId: Long): CategoryKind? =
        categories.observeAllCategories().first().firstOrNull { it.id == categoryId && !it.isArchived }?.kind

    private fun categoryKindFor(type: TransactionType): CategoryKind? = when (type) {
        TransactionType.EXPENSE, TransactionType.REFUND -> CategoryKind.EXPENSE
        TransactionType.INCOME -> CategoryKind.INCOME
        else -> null
    }

    private companion object {
        /** Wide enough for statement rows (date only); the engines apply the precise windows. */
        val SEARCH_WINDOW: Duration = Duration.ofDays(2)
    }
}

/**
 * Records a category the user chose so the categorisation engine can learn it. Called whenever
 * the user sets a category on a transaction with a merchant.
 */
class LearnFromUserCategoryUseCase @Inject constructor(
    private val merchants: MerchantRepository,
    private val clock: Clock = Clock.systemUTC(),
) {
    /**
     * Remembers how the user settled a detected transaction (kind, category, name) for its payee,
     * so the next payment to or from them is filled in the same way.
     */
    suspend fun rememberPayee(txn: Transaction) {
        val merchantId = txn.merchantId ?: return
        val existing = merchants.payeeMemory(merchantId, txn.direction)
        PayeeMemoryPolicy.learn(existing, txn, clock.instant())?.let { merchants.savePayeeMemory(it) }
    }

    suspend operator fun invoke(merchantName: String?, categoryId: Long, subcategoryId: Long?) {
        val key = merchantName?.let(MerchantNormalizer::key)?.takeIf { it.isNotBlank() } ?: return
        val existing = merchants.observeRules().first()
        LearningPolicy.onUserCategorised(key, categoryId, subcategoryId, existing).forEach { change ->
            when (change) {
                is RuleChange.Create -> merchants.insertRule(change.rule)
                is RuleChange.Update -> merchants.updateRule(change.rule)
            }
        }
    }
}
