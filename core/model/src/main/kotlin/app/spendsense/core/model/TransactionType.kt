package app.spendsense.core.model

/** Which way money moved for the account the transaction belongs to. */
enum class Direction { DEBIT, CREDIT }

/**
 * What kind of money movement a transaction is. These are deliberately distinct:
 * a refund is not income, a transfer to a friend is not an expense, and moving money
 * between your own accounts is neither.
 */
enum class TransactionType(val allowedDirections: Set<Direction>) {
    /** Money spent on goods or services (merchant UPI, card, bill payment). */
    EXPENSE(setOf(Direction.DEBIT)),

    /** Money returned for an earlier expense. Reduces spending; is not income. */
    REFUND(setOf(Direction.CREDIT)),

    /** Earned or received money that is not a refund or transfer: salary, interest, cashback. */
    INCOME(setOf(Direction.CREDIT)),

    /** Money sent to or received from another person (for example a UPI P2P transfer). */
    TRANSFER(setOf(Direction.DEBIT, Direction.CREDIT)),

    /** Money moved between the user's own accounts, including credit card bill payments. */
    SELF_TRANSFER(setOf(Direction.DEBIT, Direction.CREDIT)),

    /** Cash taken out at an ATM or branch. */
    CASH_WITHDRAWAL(setOf(Direction.DEBIT)),

    /** Direction is known but the kind is not. Always goes to review; never counted in totals. */
    UNKNOWN(setOf(Direction.DEBIT, Direction.CREDIT)),
    ;

    fun supports(direction: Direction): Boolean = direction in allowedDirections
}

/**
 * How a transaction affects the user's spending total: expenses add, refunds subtract,
 * everything else (income, transfers, self transfers, unknown) has no effect.
 */
fun spendingEffectMinor(type: TransactionType, amount: Money): Long = when (type) {
    TransactionType.EXPENSE -> amount.minorUnits
    TransactionType.REFUND -> -amount.minorUnits
    else -> 0L
}

/** How a transaction affects the user's income total. Only [TransactionType.INCOME] counts. */
fun incomeEffectMinor(type: TransactionType, amount: Money): Long =
    if (type == TransactionType.INCOME) amount.minorUnits else 0L
