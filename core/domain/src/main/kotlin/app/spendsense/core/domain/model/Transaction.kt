package app.spendsense.core.domain.model

import java.time.Instant

data class Transaction(
    val id: Long,
    val type: TransactionType,
    val direction: Direction,
    val amount: Money,
    val occurredAt: Instant,
    /** The account money left (debit) or entered (credit). Null only for undetermined detections. */
    val accountId: Long?,
    /** For TRANSFER, CREDIT_CARD_PAYMENT and LOAN_REPAYMENT: the own account money went into. */
    val counterAccountId: Long? = null,
    val merchantId: Long? = null,
    /** Merchant or payee as entered or detected, e.g. "Swiggy". */
    val merchantName: String? = null,
    val description: String? = null,
    val note: String? = null,
    val categoryId: Long? = null,
    val subcategoryId: Long? = null,
    val categorySource: CategorySource = CategorySource.NONE,
    val categoryConfidence: Confidence = Confidence.CERTAIN,
    val paymentMethod: PaymentMethod? = null,
    /** Bank or UPI reference (UTR/RRN); used for duplicate detection. */
    val referenceNumber: String? = null,
    /** For REFUND: the expense being refunded. */
    val linkedTransactionId: Long? = null,
    val recurringRuleId: Long? = null,
    val status: TransactionStatus = TransactionStatus.CONFIRMED,
    /** How the transaction first entered the app. All sightings are [TransactionSourceRecord]s. */
    val primarySource: SourceType = SourceType.MANUAL,
    /** If non-empty, the amount is divided across categories; amounts must add up to [amount]. */
    val splits: List<TransactionSplit> = emptyList(),
    val isUserEdited: Boolean = false,
) {
    init {
        require(type.supports(direction)) { "$type cannot be a $direction" }
        when (type.counterAccount) {
            CounterAccountRule.REQUIRED -> require(counterAccountId != null) { "$type needs a destination account" }
            CounterAccountRule.NONE -> require(counterAccountId == null) { "$type has no destination account" }
            CounterAccountRule.OPTIONAL -> Unit
        }
        if (type.counterAccount != CounterAccountRule.NONE) {
            require(accountId != null) { "$type needs a source account" }
            require(counterAccountId == null || counterAccountId != accountId) {
                "Source and destination accounts must differ"
            }
        }
        require(linkedTransactionId == null || type == TransactionType.REFUND) {
            "Only refunds link to an original transaction"
        }
        require(type != TransactionType.UNKNOWN || status != TransactionStatus.CONFIRMED) {
            "An UNKNOWN transaction must be classified before it can be confirmed"
        }
        require(subcategoryId == null || categoryId != null) { "A subcategory needs its category" }
        if (splits.isNotEmpty()) {
            require(type.isCategorised) { "$type cannot be split across categories" }
            require(splits.size >= 2) { "A split needs at least two parts" }
            require(splits.all { it.amount.currencyCode == amount.currencyCode }) { "Split currency mismatch" }
            require(splits.sumOf { it.amount.minorUnits } == amount.minorUnits) {
                "Split parts must add up to the transaction amount"
            }
        }
    }

    /** Only confirmed transactions affect balances, totals and reports. */
    val isCounted: Boolean get() = status == TransactionStatus.CONFIRMED
}

/** One part of a split transaction, e.g. ₹800 groceries + ₹200 household out of ₹1,000. */
data class TransactionSplit(
    val id: Long = 0,
    val amount: Money,
    val categoryId: Long?,
    val subcategoryId: Long? = null,
    val note: String? = null,
) {
    init {
        require(amount.minorUnits > 0) { "A split part must be more than zero" }
        require(subcategoryId == null || categoryId != null) { "A subcategory needs its category" }
    }
}
