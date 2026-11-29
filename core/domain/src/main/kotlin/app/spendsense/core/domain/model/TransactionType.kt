package app.spendsense.core.domain.model

/** Which way money moved for the transaction's own account ([Transaction.accountId]). */
enum class Direction { DEBIT, CREDIT }

/** Whether a type moves money into a second account the user owns. */
enum class CounterAccountRule {
    /** No second account (expenses, income, refunds, payments to other people). */
    NONE,

    /** A second own account is required: money leaves [Transaction.accountId] and enters it. */
    REQUIRED,

    /** A second own account may be given (for example the loan account being repaid). */
    OPTIONAL,
}

/**
 * The kind of money movement. Each has fixed accounting rules (see
 * [app.spendsense.core.domain.accounting.Ledger]):
 *
 * | Type | Direction | Spending | Income | Balances |
 * |---|---|---|---|---|
 * | EXPENSE | debit | + amount | – | account – |
 * | REFUND | credit | – amount | – | account + |
 * | INCOME | credit | – | + amount | account + |
 * | TRANSFER | debit | – | – | from –, to + |
 * | CREDIT_CARD_PAYMENT | debit | – | – | bank –, card + (debt falls) |
 * | LOAN_REPAYMENT | debit | – | – | account –, loan account + if given |
 * | PERSON_TRANSFER | either | – | – | account – or + |
 * | UNKNOWN | either | – | – | none until classified |
 *
 * Card purchases are EXPENSEs on the card account, so paying the card bill is not counted again.
 */
enum class TransactionType(
    val allowedDirections: Set<Direction>,
    val counterAccount: CounterAccountRule,
    /** Account type the counter account must have, if restricted. */
    val counterAccountType: AccountType? = null,
) {
    /** Money spent on goods or services, including purchases on a credit card. */
    EXPENSE(setOf(Direction.DEBIT), CounterAccountRule.NONE),

    /** Money earned or received that is not a refund: salary, interest, rent received. */
    INCOME(setOf(Direction.CREDIT), CounterAccountRule.NONE),

    /** Money returned for an earlier expense. Reduces spending; never counted as income. */
    REFUND(setOf(Direction.CREDIT), CounterAccountRule.NONE),

    /** Money moved between two of the user's own accounts (bank to bank, bank to cash wallet). */
    TRANSFER(setOf(Direction.DEBIT), CounterAccountRule.REQUIRED),

    /** Paying a credit card bill from another own account. Not spending: the purchases already were. */
    CREDIT_CARD_PAYMENT(setOf(Direction.DEBIT), CounterAccountRule.REQUIRED, AccountType.CREDIT_CARD),

    /** Paying a loan or EMI. Not spending by default; split out the interest as an expense if wanted. */
    LOAN_REPAYMENT(setOf(Direction.DEBIT), CounterAccountRule.OPTIONAL, AccountType.LOAN),

    /** Money sent to or received from another person (for example a UPI transfer to a friend). */
    PERSON_TRANSFER(setOf(Direction.DEBIT, Direction.CREDIT), CounterAccountRule.NONE),

    /** Detected movement whose kind is not known yet. Always in review; never counted. */
    UNKNOWN(setOf(Direction.DEBIT, Direction.CREDIT), CounterAccountRule.NONE),
    ;

    fun supports(direction: Direction): Boolean = direction in allowedDirections

    /** Types that can carry a category (and splits). */
    val isCategorised: Boolean
        get() = this == EXPENSE || this == INCOME || this == REFUND || this == PERSON_TRANSFER

    /** The category kind this type must use, or null if any kind (or none) is allowed. */
    val categoryKind: CategoryKind?
        get() = when (this) {
            EXPENSE, REFUND -> CategoryKind.EXPENSE
            INCOME -> CategoryKind.INCOME
            else -> null
        }

    /** UNKNOWN only comes from automatic detection; users always choose a real type. */
    val isUserSelectable: Boolean get() = this != UNKNOWN
}
