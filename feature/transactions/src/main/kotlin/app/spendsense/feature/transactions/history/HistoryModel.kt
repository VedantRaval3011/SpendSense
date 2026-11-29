package app.spendsense.feature.transactions.history

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import java.time.LocalDate
import java.time.ZoneId

/** Filter chips above the history list. */
enum class TypeFilter(val label: String, val types: Set<TransactionType>) {
    ALL("All", TransactionType.entries.toSet()),
    EXPENSES("Expenses", setOf(TransactionType.EXPENSE)),
    INCOME("Income", setOf(TransactionType.INCOME)),
    TRANSFERS(
        "Transfers",
        setOf(TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT, TransactionType.LOAN_REPAYMENT, TransactionType.PERSON_TRANSFER),
    ),
    REFUNDS("Refunds", setOf(TransactionType.REFUND)),
}

/** How an amount is shown in the list. */
enum class AmountStyle {
    /** Money out of the user's pocket: shown with a minus, in the expense colour. */
    OUT,

    /** Money in: shown with a plus, in the income colour. */
    IN,

    /** Money moved between the user's own accounts: no sign, neutral colour. */
    MOVED,
}

data class TransactionRow(
    val id: Long,
    val date: LocalDate,
    val title: String,
    val subtitle: String,
    val amountMinor: Long,
    val amountStyle: AmountStyle,
    val isPending: Boolean,
    val categoryColor: Long?,
)

data class DayGroup(val date: LocalDate, val rows: List<TransactionRow>)

fun typeLabel(type: TransactionType, direction: Direction): String = when (type) {
    TransactionType.EXPENSE -> "Expense"
    TransactionType.INCOME -> "Income"
    TransactionType.REFUND -> "Refund"
    TransactionType.TRANSFER -> "Transfer"
    TransactionType.CREDIT_CARD_PAYMENT -> "Card bill payment"
    TransactionType.LOAN_REPAYMENT -> "Loan repayment"
    TransactionType.PERSON_TRANSFER -> if (direction == Direction.DEBIT) "Sent to a person" else "Received from a person"
    TransactionType.UNKNOWN -> "Needs review"
}

/** Builds list rows from transactions plus lookups for account and category names. */
class RowBuilder(
    accounts: List<Account>,
    categories: List<Category>,
    subcategories: List<Subcategory>,
    private val zone: ZoneId,
) {
    private val accountById = accounts.associateBy { it.id }
    private val categoryById = categories.associateBy { it.id }
    private val subcategoryById = subcategories.associateBy { it.id }

    fun build(txn: Transaction): TransactionRow {
        val category = txn.categoryId?.let(categoryById::get)
        val subcategory = txn.subcategoryId?.let(subcategoryById::get)
        val categoryText = when {
            txn.splits.isNotEmpty() -> "Split · ${txn.splits.size} categories"
            category != null && subcategory != null -> "${category.name} · ${subcategory.name}"
            category != null -> category.name
            else -> null
        }
        val accountName = txn.accountId?.let(accountById::get)?.name
        val counterName = txn.counterAccountId?.let(accountById::get)?.name
        val title = txn.merchantName ?: txn.description ?: categoryText ?: typeLabel(txn.type, txn.direction)
        val subtitle = when {
            counterName != null -> "${accountName ?: "?"} → $counterName"
            categoryText != null && categoryText != title -> listOfNotNull(categoryText, accountName).joinToString(" · ")
            else -> listOfNotNull(typeLabel(txn.type, txn.direction), accountName).joinToString(" · ")
        }
        return TransactionRow(
            id = txn.id,
            date = txn.occurredAt.atZone(zone).toLocalDate(),
            title = title,
            subtitle = subtitle,
            amountMinor = txn.amount.minorUnits,
            amountStyle = styleOf(txn),
            isPending = txn.status == TransactionStatus.PENDING_REVIEW,
            categoryColor = category?.colorArgb,
        )
    }

    private fun styleOf(txn: Transaction): AmountStyle = when (txn.type) {
        TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT -> AmountStyle.MOVED
        TransactionType.LOAN_REPAYMENT -> if (txn.counterAccountId != null) AmountStyle.MOVED else AmountStyle.OUT
        else -> if (txn.direction == Direction.DEBIT) AmountStyle.OUT else AmountStyle.IN
    }
}

/** Newest day first; within a day, the order given (already newest first). */
fun groupByDay(rows: List<TransactionRow>): List<DayGroup> =
    rows.groupBy { it.date }.toSortedMap(compareByDescending { it }).map { (date, list) -> DayGroup(date, list) }
