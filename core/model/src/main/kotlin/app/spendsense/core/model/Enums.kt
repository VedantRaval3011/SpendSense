package app.spendsense.core.model

/** The rail a payment travelled on. Independent of [TransactionType]: a UPI payment can be an expense or a transfer. */
enum class PaymentChannel {
    UPI,
    DEBIT_CARD,
    CREDIT_CARD,
    NET_BANKING,
    IMPS,
    NEFT,
    RTGS,
    ATM,
    AUTO_DEBIT,
    WALLET,
    CHEQUE,
    CASH,
    OTHER,
    UNKNOWN,
}

/** Where an observation of a transaction came from. One transaction can have several. */
enum class TransactionSource(val isAutomatic: Boolean) {
    SMS(isAutomatic = true),
    NOTIFICATION(isAutomatic = true),
    CSV_IMPORT(isAutomatic = true),
    PDF_IMPORT(isAutomatic = true),
    MANUAL(isAutomatic = false),
}

enum class ReviewStatus {
    /** Accepted automatically with high confidence, or confirmed by the user. Counted in totals. */
    CONFIRMED,

    /** Uncertain detection waiting for the user. Not counted in totals. */
    NEEDS_REVIEW,

    /** The user said this is not a real transaction (or a duplicate). Kept so it is not re-imported. */
    REJECTED,
}

/** Why a transaction was sent to the review queue. A transaction can have several reasons. */
enum class ReviewReason {
    LOW_CONFIDENCE,
    UNKNOWN_TYPE,
    POSSIBLE_DUPLICATE,
    UNKNOWN_MERCHANT,
    UNKNOWN_ACCOUNT,
    CONFLICTING_SOURCES,
}

/** How the current category was chosen. A user's choice is never overwritten automatically. */
enum class CategorySource { SYSTEM_DEFAULT, MERCHANT_RULE, USER }

enum class AccountType { BANK_ACCOUNT, CREDIT_CARD, WALLET, CASH, UNKNOWN }

enum class CategoryKind { EXPENSE, INCOME, TRANSFER }
