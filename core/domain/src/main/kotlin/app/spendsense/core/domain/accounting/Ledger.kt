package app.spendsense.core.domain.accounting

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionType

/**
 * The single place where money is added up. Every screen, report and test goes through these
 * functions, so the accounting rules are defined once:
 *
 * - Only CONFIRMED transactions count.
 * - Spending = expenses − refunds. Income = income. Nothing else is spending or income.
 * - Transfers, credit card payments and loan repayments move money between accounts and
 *   change balances, but never spending or income. That is what prevents double counting
 *   when a card purchase (an expense) is later paid off.
 * - Amounts are absolute; direction and type carry the sign.
 */
object Ledger {

    /**
     * Balance of [account]: opening balance, plus credits into it, minus debits from it, plus
     * money received from transfers out of other accounts. Liabilities (cards, loans) go
     * negative as debt grows.
     */
    fun balanceMinor(account: Account, transactions: Iterable<Transaction>): Long {
        var balance = account.openingBalanceMinor
        transactions.counted(account.currencyCode).forEach { txn ->
            if (txn.accountId == account.id) {
                balance += when (txn.direction) {
                    Direction.CREDIT -> txn.amount.minorUnits
                    Direction.DEBIT -> -txn.amount.minorUnits
                }
            }
            if (txn.counterAccountId == account.id) {
                balance += txn.amount.minorUnits
            }
        }
        return balance
    }

    fun balances(accounts: Iterable<Account>, transactions: Iterable<Transaction>): Map<Long, Long> {
        val list = transactions.toList()
        return accounts.associate { it.id to balanceMinor(it, list) }
    }

    /** Sum of all account balances (assets minus card and loan debt). */
    fun netWorthMinor(accounts: Iterable<Account>, transactions: Iterable<Transaction>): Long =
        balances(accounts.filterNot { it.isArchived }, transactions).values.sum()

    fun totals(transactions: Iterable<Transaction>, currencyCode: String = Money.DEFAULT_CURRENCY): PeriodTotals {
        var income = 0L
        var expenses = 0L
        var refunds = 0L
        var transfers = 0L
        var cardPayments = 0L
        var loanRepayments = 0L
        var sentToPeople = 0L
        var receivedFromPeople = 0L
        transactions.counted(currencyCode).forEach { txn ->
            val amount = txn.amount.minorUnits
            when (txn.type) {
                TransactionType.INCOME -> income += amount
                TransactionType.EXPENSE -> expenses += amount
                TransactionType.REFUND -> refunds += amount
                TransactionType.TRANSFER -> transfers += amount
                TransactionType.CREDIT_CARD_PAYMENT -> cardPayments += amount
                TransactionType.LOAN_REPAYMENT -> loanRepayments += amount
                TransactionType.PERSON_TRANSFER -> when (txn.direction) {
                    Direction.DEBIT -> sentToPeople += amount
                    Direction.CREDIT -> receivedFromPeople += amount
                }
                TransactionType.UNKNOWN -> Unit // never confirmed; defensive
            }
        }
        return PeriodTotals(
            incomeMinor = income,
            expensesMinor = expenses,
            refundsMinor = refunds,
            transfersMinor = transfers,
            creditCardPaymentsMinor = cardPayments,
            loanRepaymentsMinor = loanRepayments,
            sentToPeopleMinor = sentToPeople,
            receivedFromPeopleMinor = receivedFromPeople,
        )
    }

    /**
     * Net spending per category. Split transactions are counted per part. A refund reduces the
     * category of its own category, or of the expense it refunds when it has none.
     * Uncategorised spending is reported under [CategoryKey.UNCATEGORISED].
     *
     * [allTransactions] lets refunds find their original expense even if it falls outside the
     * period being reported; it defaults to [transactions].
     */
    fun spendingByCategory(
        transactions: Iterable<Transaction>,
        allTransactions: Iterable<Transaction> = transactions,
        currencyCode: String = Money.DEFAULT_CURRENCY,
    ): Map<CategoryKey, Long> {
        val byId = allTransactions.associateBy { it.id }
        val result = mutableMapOf<CategoryKey, Long>()
        fun add(key: CategoryKey, delta: Long) {
            result[key] = (result[key] ?: 0L) + delta
        }
        transactions.counted(currencyCode).forEach { txn ->
            when (txn.type) {
                TransactionType.EXPENSE -> txn.categoryParts().forEach { (key, amount) -> add(key, amount) }
                TransactionType.REFUND -> {
                    val parts = if (txn.categoryId == null && txn.splits.isEmpty()) {
                        val original = txn.linkedTransactionId?.let(byId::get)
                        original?.let { proportionalParts(it, txn.amount.minorUnits) }
                            ?: listOf(CategoryKey.UNCATEGORISED to txn.amount.minorUnits)
                    } else {
                        txn.categoryParts()
                    }
                    parts.forEach { (key, amount) -> add(key, -amount) }
                }
                else -> Unit
            }
        }
        return result
    }

    fun incomeByCategory(
        transactions: Iterable<Transaction>,
        currencyCode: String = Money.DEFAULT_CURRENCY,
    ): Map<CategoryKey, Long> {
        val result = mutableMapOf<CategoryKey, Long>()
        transactions.counted(currencyCode)
            .filter { it.type == TransactionType.INCOME }
            .forEach { txn -> txn.categoryParts().forEach { (key, amount) -> result[key] = (result[key] ?: 0L) + amount } }
        return result
    }

    private fun Iterable<Transaction>.counted(currencyCode: String) =
        asSequence().filter { it.isCounted && it.amount.currencyCode == currencyCode }

    private fun Transaction.categoryParts(): List<Pair<CategoryKey, Long>> =
        if (splits.isEmpty()) {
            listOf(CategoryKey.of(categoryId, subcategoryId) to amount.minorUnits)
        } else {
            splits.map { CategoryKey.of(it.categoryId, it.subcategoryId) to it.amount.minorUnits }
        }

    /** Spreads a refund across the original expense's categories in proportion to its parts. */
    private fun proportionalParts(original: Transaction, refundMinor: Long): List<Pair<CategoryKey, Long>> {
        val parts = original.categoryParts()
        val total = parts.sumOf { it.second }
        if (total == 0L) return listOf(CategoryKey.UNCATEGORISED to refundMinor)
        var allocated = 0L
        return parts.mapIndexed { index, (key, amount) ->
            val share = if (index == parts.lastIndex) refundMinor - allocated else refundMinor * amount / total
            allocated += share
            key to share
        }
    }
}

data class CategoryKey(val categoryId: Long?, val subcategoryId: Long?) {
    companion object {
        val UNCATEGORISED = CategoryKey(null, null)
        fun of(categoryId: Long?, subcategoryId: Long?) =
            if (categoryId == null) UNCATEGORISED else CategoryKey(categoryId, subcategoryId)
    }
}

data class PeriodTotals(
    val incomeMinor: Long,
    val expensesMinor: Long,
    val refundsMinor: Long,
    val transfersMinor: Long,
    val creditCardPaymentsMinor: Long,
    val loanRepaymentsMinor: Long,
    val sentToPeopleMinor: Long,
    val receivedFromPeopleMinor: Long,
) {
    /** Expenses minus refunds. */
    val netSpendingMinor: Long get() = expensesMinor - refundsMinor

    /** Income minus net spending. */
    val savedMinor: Long get() = incomeMinor - netSpendingMinor

    /** Saved as a share of income in basis points (2550 = 25.50%), or null with no income. */
    val savingsRateBasisPoints: Long?
        get() = if (incomeMinor <= 0) null else savedMinor * 10_000 / incomeMinor
}
