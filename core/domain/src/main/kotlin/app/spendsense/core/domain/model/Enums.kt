package app.spendsense.core.domain.model

/** How the payment was made. Payment apps (Google Pay, PhonePe) are UPI channels, not accounts. */
enum class PaymentMethod {
    UPI,
    DEBIT_CARD,
    CREDIT_CARD,
    NET_BANKING,
    IMPS,
    NEFT,
    RTGS,
    CASH,
    CHEQUE,
    AUTO_DEBIT,
    WALLET,
    ATM,
    OTHER,
}

/** Where a sighting of a transaction came from. One transaction can have several. */
enum class SourceType(val isAutomatic: Boolean) {
    MANUAL(isAutomatic = false),
    SMS(isAutomatic = true),
    NOTIFICATION(isAutomatic = true),
    CSV_IMPORT(isAutomatic = true),
    PDF_IMPORT(isAutomatic = true),
    RECURRING_RULE(isAutomatic = true),
}

enum class TransactionStatus {
    /** Counted in balances, totals and reports. Manual entries are confirmed immediately. */
    CONFIRMED,

    /** An uncertain automatic detection waiting in the review queue. Not counted anywhere. */
    PENDING_REVIEW,

    /** The user said this is not a real transaction or is a duplicate. Kept so it is not re-imported. */
    REJECTED,
}

/** Why a detection was sent to review. */
enum class ReviewReason {
    LOW_CONFIDENCE,
    UNKNOWN_TYPE,
    POSSIBLE_DUPLICATE,
    UNKNOWN_MERCHANT,
    UNKNOWN_ACCOUNT,
    UNCATEGORISED,
    CONFLICTING_SOURCES,
}

enum class ReviewResolution {
    CONFIRMED,
    EDITED_AND_CONFIRMED,
    REJECTED,
    MERGED_AS_DUPLICATE,

    /** Confirmed by the app under the user's approval setting; listed so the user can check it. */
    AUTO_APPROVED,
}

/**
 * How the current category was chosen, in priority order (highest first).
 * Automatic processing never replaces a category whose source is [USER].
 */
enum class CategorySource(val priority: Int) {
    /** Picked by the user on this transaction. */
    USER(100),

    /** An explicit rule the user created ("anything containing 'Zomato' is Food"). */
    USER_RULE(90),

    /** The user set a preferred category for this merchant. */
    MERCHANT_PREFERENCE(80),

    /** Learned from the user repeatedly confirming the same merchant → category. */
    LEARNED(70),

    /** Built-in merchant mapping. */
    DEFAULT_MERCHANT(50),

    /** Built-in keyword match. */
    KEYWORD(30),

    /** No category yet. */
    NONE(0),
}

enum class AccountType(val isLiability: Boolean) {
    SAVINGS(isLiability = false),
    CURRENT(isLiability = false),
    CASH(isLiability = false),
    CREDIT_CARD(isLiability = true),
    LOAN(isLiability = true),
    OTHER(isLiability = false),
}

enum class CategoryKind { EXPENSE, INCOME }

/** Origin of a categorisation rule; maps to [CategorySource] priority. */
enum class MerchantRuleOrigin(val categorySource: CategorySource) {
    USER_EXPLICIT(CategorySource.USER_RULE),
    MERCHANT_PREFERENCE(CategorySource.MERCHANT_PREFERENCE),
    LEARNED(CategorySource.LEARNED),
    DEFAULT_MERCHANT(CategorySource.DEFAULT_MERCHANT),
    DEFAULT_KEYWORD(CategorySource.KEYWORD),
}

enum class RuleMatchType {
    /** Normalised merchant key equals the pattern. */
    MERCHANT_EQUALS,

    /** Normalised merchant name or description contains the pattern as a whole word. */
    CONTAINS_KEYWORD,
}

enum class BudgetPeriod { WEEKLY, MONTHLY, CUSTOM }

enum class RecurrenceFrequency { DAILY, WEEKLY, MONTHLY, YEARLY }
