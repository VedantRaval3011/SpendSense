package app.spendsense.core.model

import java.time.Instant

data class Account(
    val id: Long,
    val displayName: String,
    val institution: String?,
    val type: AccountType,
    /** Last four digits only. Full account or card numbers are never stored. */
    val lastFourDigits: String?,
) {
    init {
        require(lastFourDigits == null || lastFourDigits.matches(Regex("""\d{4}"""))) {
            "Only the last four digits may be stored"
        }
    }
}

data class Category(
    val id: Long,
    /** Stable key for built-in categories (null for user-created ones). */
    val systemKey: String?,
    val name: String,
    val kind: CategoryKind,
)

data class Merchant(
    val id: Long,
    /** Clean display name, e.g. "Swiggy" for "SWIGGY*BANGALORE IN". */
    val canonicalName: String,
    /** Category applied to new transactions from this merchant, set by rules or the user. */
    val defaultCategoryId: Long?,
    val categorySource: CategorySource?,
)

data class Transaction(
    val id: Long,
    val amount: Money,
    val direction: Direction,
    val type: TransactionType,
    val channel: PaymentChannel,
    val occurredAt: Instant,
    val accountId: Long?,
    val merchantId: Long?,
    /** Counterparty as detected (already cleaned of reference numbers); not the original message. */
    val counterpartyLabel: String?,
    val categoryId: Long?,
    val categorySource: CategorySource,
    /** Bank / UPI reference (RRN, UTR), used for deduplication. */
    val referenceNumber: String?,
    val note: String?,
    val reviewStatus: ReviewStatus,
    val reviewReasons: Set<ReviewReason>,
    val confidence: Confidence,
    /** Where this transaction was first seen. All observations are in [TransactionObservation]. */
    val primarySource: TransactionSource,
) {
    init {
        require(type.supports(direction)) { "$type cannot be a $direction" }
        require(reviewStatus != ReviewStatus.NEEDS_REVIEW || reviewReasons.isNotEmpty()) {
            "A transaction in review must say why"
        }
        require(type != TransactionType.UNKNOWN || reviewStatus != ReviewStatus.CONFIRMED) {
            "UNKNOWN transactions cannot be confirmed; the user must pick a type"
        }
    }

    /** Only confirmed transactions count towards totals. */
    val countsInTotals: Boolean get() = reviewStatus == ReviewStatus.CONFIRMED
}

/**
 * One sighting of a transaction by one source. Several observations (bank SMS, UPI app
 * notification, statement row) can point at the same [Transaction] after deduplication.
 *
 * The original message text is not stored. [fingerprint] is a one-way hash used only to
 * recognise the same message if it is read again.
 */
data class TransactionObservation(
    val id: Long,
    val transactionId: Long,
    val source: TransactionSource,
    /** SMS sender ID (e.g. "AX-HDFCBK"), app package, or import file label. */
    val origin: String?,
    val observedAt: Instant,
    val fingerprint: String,
    val confidence: Confidence,
    val parserVersion: Int?,
    val importBatchId: Long?,
)
