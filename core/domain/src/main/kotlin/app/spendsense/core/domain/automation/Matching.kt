package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** An existing transaction considered for matching, with the kinds of source that have seen it. */
data class Candidate(val transaction: Transaction, val sourceTypes: Set<SourceType>)

sealed interface DedupDecision {
    /** No earlier record of this transaction. */
    data object New : DedupDecision

    /** Certainly the same transaction: attach this sighting to it. */
    data class Duplicate(val transactionId: Long) : DedupDecision

    /** Probably the same; save it pending review so the user decides. */
    data class Possible(val transactionId: Long) : DedupDecision
}

/**
 * Decides whether a detection is a transaction already recorded, using (in order) the reference
 * number, then amount + direction + time window + account + merchant.
 *
 * - The same reference number and amount is always the same transaction; different reference
 *   numbers are always different transactions.
 * - A bank SMS and a payment-app notification for the same payment arrive minutes apart from
 *   different sources: within [CROSS_SOURCE_WINDOW] that is a duplicate.
 * - Two sightings from the same kind of source, or a match against a manual entry, are only
 *   *possible* duplicates: two identical coffees a few minutes apart are both real.
 * - Statement rows carry only a date, so they match within a day.
 */
class DedupEngine(private val zone: ZoneId) {

    fun evaluate(detection: Detection, classification: Classification, candidates: List<Candidate>): DedupDecision {
        val ref = normaliseReference(detection.referenceNumber)
        val merchantKey = detection.counterparty?.let(MerchantNormalizer::key)?.takeIf { it.isNotBlank() }

        var best: Pair<Candidate, Boolean>? = null // candidate, certain?
        for (candidate in candidates) {
            val txn = candidate.transaction
            if (txn.amount != detection.amount) continue
            val candidateRef = normaliseReference(txn.referenceNumber)
            if (ref != null && candidateRef != null) {
                if (ref == candidateRef) return DedupDecision.Duplicate(txn.id)
                continue
            }
            if (!sameSide(classification, txn)) continue
            if (!withinWindow(detection, txn, candidate.sourceTypes)) continue

            val merchantsAgree = merchantKey == null || txn.merchantName == null ||
                sharesWord(merchantKey, MerchantNormalizer.key(txn.merchantName))
            val crossSource = detection.source !in candidate.sourceTypes
            val manualOnly = candidate.sourceTypes == setOf(SourceType.MANUAL)
            val certain = crossSource && !manualOnly && merchantsAgree

            val current = best
            if (current == null || (certain && !current.second) ||
                (certain == current.second && distance(detection, txn) < distance(detection, current.first.transaction))
            ) {
                best = candidate to certain
            }
        }
        val chosen = best ?: return DedupDecision.New
        return if (chosen.second) DedupDecision.Duplicate(chosen.first.transaction.id) else DedupDecision.Possible(chosen.first.transaction.id)
    }

    /** Both refer to the same account (or one doesn't know) and money moved the same way for it. */
    private fun sameSide(classification: Classification, txn: Transaction): Boolean {
        val a = classification.accountId
        val b = txn.accountId
        if (a != null && b != null && a != b) return false
        return classification.direction == txn.direction
    }

    private fun withinWindow(detection: Detection, txn: Transaction, sourceTypes: Set<SourceType>): Boolean {
        val byDay = detection.dateOnly || SourceType.CSV_IMPORT in sourceTypes || SourceType.PDF_IMPORT in sourceTypes ||
            detection.source == SourceType.CSV_IMPORT || detection.source == SourceType.PDF_IMPORT ||
            sourceTypes == setOf(SourceType.MANUAL)
        return if (byDay) {
            val days = abs(detection.occurredAt.atZone(zone).toLocalDate().toEpochDay() - txn.occurredAt.atZone(zone).toLocalDate().toEpochDay())
            days <= 1
        } else {
            distance(detection, txn) <= CROSS_SOURCE_WINDOW
        }
    }

    private fun distance(detection: Detection, txn: Transaction): Duration =
        Duration.between(detection.occurredAt, txn.occurredAt).abs()

    companion object {
        val CROSS_SOURCE_WINDOW: Duration = Duration.ofMinutes(10)

        private val referenceLabels = Regex("""\b(UPI|IMPS|NEFT|RTGS|REF|REFNO|UTR|RRN|TXN|TXNID|NO|ID|NUMBER)\b""")

        /** "UPI Ref No 4321-1234-5678" and "432112345678" compare equal; short values are ignored. */
        fun normaliseReference(raw: String?): String? =
            raw?.uppercase()?.replace(Regex("""[^A-Z0-9]+"""), " ")?.replace(referenceLabels, " ")
                ?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 6 }

        private fun sharesWord(a: String, b: String): Boolean {
            val wordsA = a.split(' ').filter { it.length >= 3 }.toSet()
            val wordsB = b.split(' ').filter { it.length >= 3 }.toSet()
            return wordsA.isEmpty() || wordsB.isEmpty() || wordsA.intersect(wordsB).isNotEmpty()
        }
    }
}

/** How to turn two one-sided sightings into a single move between the user's own accounts. */
data class TransferPairing(
    val existingId: Long,
    val fromAccountId: Long,
    val toAccountId: Long,
    val type: TransactionType,
)

/**
 * Pairs the two sides of a move between own accounts: a debit on A and a credit on B for the same
 * amount within [WINDOW]. The result is one TRANSFER (or card/loan payment) record, never an
 * expense plus an income. Transactions the user has edited are left alone.
 */
object TransferMatcher {
    val WINDOW: Duration = Duration.ofMinutes(30)

    private val pairableTypes = setOf(
        TransactionType.PERSON_TRANSFER,
        TransactionType.UNKNOWN,
        TransactionType.TRANSFER,
        TransactionType.CREDIT_CARD_PAYMENT,
        TransactionType.LOAN_REPAYMENT,
    )

    fun find(detection: Detection, classification: Classification, candidates: List<Candidate>, accounts: List<Account>): TransferPairing? {
        val here = classification.accountId ?: return null
        if (!classification.isIncomingLeg && !classification.isOutgoingLeg) return null
        val byId = accounts.associateBy { it.id }

        val match = candidates.map { it.transaction }.filter { txn ->
            txn.amount == detection.amount &&
                txn.status != TransactionStatus.REJECTED &&
                !txn.isUserEdited &&
                txn.type in pairableTypes &&
                txn.accountId != null && txn.accountId != here &&
                Duration.between(detection.occurredAt, txn.occurredAt).abs() <= WINDOW &&
                if (classification.isIncomingLeg) {
                    txn.direction == Direction.DEBIT && (txn.counterAccountId == null || txn.counterAccountId == here)
                } else {
                    txn.direction == Direction.CREDIT && txn.counterAccountId == null
                }
        }.singleOrNull() ?: return null // none, or ambiguous

        val from = if (classification.isIncomingLeg) match.accountId!! else here
        val to = if (classification.isIncomingLeg) here else match.accountId!!
        val destination = byId[to] ?: return null
        return TransferPairing(match.id, from, to, TypeClassifier.typeForDestination(destination))
    }
}

/**
 * Links a refund to the expense it returns: same merchant, within [LOOKBACK_DAYS], with enough
 * left to refund. Links only when exactly one expense fits (preferring an exact amount match).
 */
object RefundLinker {
    const val LOOKBACK_DAYS = 120L

    fun find(refundAmountMinor: Long, merchantKey: String?, occurredAt: Instant, expenses: List<Transaction>, refundedSoFar: (Long) -> Long): Long? {
        if (merchantKey.isNullOrBlank()) return null
        val earliest = occurredAt.minus(Duration.ofDays(LOOKBACK_DAYS))
        val fits = expenses.filter { e ->
            e.type == TransactionType.EXPENSE &&
                e.status == TransactionStatus.CONFIRMED &&
                e.occurredAt <= occurredAt && e.occurredAt >= earliest &&
                e.merchantName?.let { MerchantNormalizer.key(it) == merchantKey } == true &&
                e.amount.minorUnits - refundedSoFar(e.id) >= refundAmountMinor
        }
        val exact = fits.filter { it.amount.minorUnits == refundAmountMinor }
        return (exact.singleOrNull() ?: fits.singleOrNull())?.id
    }
}

data class ReviewOutcome(val status: TransactionStatus, val reasons: Set<ReviewReason>)

/**
 * Whether a detection can be confirmed automatically.
 *
 * Money facts must be certain to count in totals: a confident parse, a known type and account,
 * and no possible duplicate. A missing or guessed category does not stop the money from counting,
 * but the transaction still gets a review entry so it is never silently categorised.
 */
object ReviewPolicy {
    const val PARSER_AUTO_ACCEPT = 85

    private val blocking = setOf(
        ReviewReason.LOW_CONFIDENCE,
        ReviewReason.UNKNOWN_TYPE,
        ReviewReason.UNKNOWN_ACCOUNT,
        ReviewReason.POSSIBLE_DUPLICATE,
        ReviewReason.CONFLICTING_SOURCES,
    )

    fun decide(
        parserConfidence: Int,
        classification: Classification,
        categoryDecision: CategoryDecision?,
        needsCategory: Boolean,
        possibleDuplicate: Boolean,
    ): ReviewOutcome {
        val reasons = buildSet {
            addAll(classification.reasons)
            if (classification.type == TransactionType.UNKNOWN) add(ReviewReason.UNKNOWN_TYPE)
            if (parserConfidence < PARSER_AUTO_ACCEPT) add(ReviewReason.LOW_CONFIDENCE)
            if (possibleDuplicate) add(ReviewReason.POSSIBLE_DUPLICATE)
            if (needsCategory && (categoryDecision == null || categoryDecision.confidence < CategorisationEngine.CERTAIN_ENOUGH)) {
                add(ReviewReason.UNCATEGORISED)
            }
        }
        val status = if (reasons.any { it in blocking }) TransactionStatus.PENDING_REVIEW else TransactionStatus.CONFIRMED
        return ReviewOutcome(status, reasons)
    }
}
