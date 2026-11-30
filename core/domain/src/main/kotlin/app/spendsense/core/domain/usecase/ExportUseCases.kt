package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * Writes transactions as CSV that opens cleanly in Excel, Google Sheets and Numbers: UTF-8 with a
 * byte-order mark (so ₹ and Hindi survive Excel), quoted fields, and one row per transaction.
 * A split transaction gets one row per split, with the split's category and amount.
 *
 * Cells that a spreadsheet would run as a formula (starting with =, +, -, @, tab or CR) are
 * prefixed with an apostrophe, so a merchant name from an SMS can't become a formula.
 * Amounts are plain numbers (signed: money out is negative), so they can be summed.
 */
object TransactionCsv {

    val HEADER = listOf(
        "Date", "Type", "Money in/out", "Amount", "Signed amount", "Currency", "Account", "To/from account",
        "Category", "Subcategory", "Merchant / payee", "Description", "Note", "Payment method",
        "Reference", "Status", "Source", "ID",
    )

    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun write(
        transactions: List<Transaction>,
        accounts: Map<Long, Account>,
        categories: Map<Long, Category>,
        subcategories: Map<Long, Subcategory>,
        zone: ZoneId,
    ): String {
        val out = StringBuilder("﻿")
        out.appendRow(HEADER)
        transactions.sortedWith(compareBy({ it.occurredAt }, { it.id })).forEach { t ->
            val parts = if (t.splits.isEmpty()) listOf(Triple(t.amount.minorUnits, t.categoryId, t.subcategoryId))
            else t.splits.map { Triple(it.amount.minorUnits, it.categoryId, it.subcategoryId) }
            parts.forEach { (minor, categoryId, subcategoryId) ->
                out.appendRow(
                    listOf(
                        DATE.format(t.occurredAt.atZone(zone)),
                        typeName(t.type),
                        if (t.direction == Direction.DEBIT) "Out" else "In",
                        major(minor),
                        major(if (t.direction == Direction.DEBIT) -minor else minor),
                        t.amount.currencyCode,
                        t.accountId?.let { accounts[it]?.name }.orEmpty(),
                        t.counterAccountId?.let { accounts[it]?.name }.orEmpty(),
                        categoryId?.let { categories[it]?.name }.orEmpty(),
                        subcategoryId?.let { subcategories[it]?.name }.orEmpty(),
                        t.merchantName.orEmpty(),
                        t.description.orEmpty(),
                        t.note.orEmpty(),
                        t.paymentMethod?.name?.replace('_', ' ')?.lowercase()?.replaceFirstChar(Char::titlecase).orEmpty(),
                        t.referenceNumber.orEmpty(),
                        if (t.status == TransactionStatus.PENDING_REVIEW) "Waiting for review" else "Confirmed",
                        t.primarySource.name.replace('_', ' ').lowercase().replaceFirstChar(Char::titlecase),
                        t.id.toString(),
                    ),
                )
            }
        }
        return out.toString()
    }

    private fun StringBuilder.appendRow(cells: List<String>) {
        cells.joinTo(this, ",") { cell(it) }
        append("\r\n")
    }

    private fun cell(raw: String): String {
        val safe = if (raw.isNotEmpty() && raw[0] in "=+-@\t\r" && !isNumber(raw)) "'$raw" else raw
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || safe != safe.trim()) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }

    /** Our own signed amounts ("-249.00") stay numbers; only text is neutralised. */
    private fun isNumber(text: String) = Regex("""^-?\d+(\.\d+)?$""").matches(text)

    private fun major(minor: Long): String = BigDecimal.valueOf(minor, 2).toPlainString()

    private fun typeName(type: TransactionType): String = when (type) {
        TransactionType.EXPENSE -> "Expense"
        TransactionType.INCOME -> "Income"
        TransactionType.REFUND -> "Refund"
        TransactionType.TRANSFER -> "Transfer between own accounts"
        TransactionType.CREDIT_CARD_PAYMENT -> "Credit card bill payment"
        TransactionType.LOAN_REPAYMENT -> "Loan repayment"
        TransactionType.PERSON_TRANSFER -> "Person transfer"
        TransactionType.UNKNOWN -> "Unknown"
    }
}

data class ExportResult(val csv: String, val count: Int, val from: LocalDate?, val to: LocalDate?)

/**
 * Exports transactions between two dates (inclusive), or everything. Rejected detections are
 * left out; transactions still waiting for review are included and marked as such.
 */
class ExportTransactionsUseCase @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val zone: ZoneId,
) {
    suspend operator fun invoke(from: LocalDate? = null, to: LocalDate? = null): ExportResult {
        val start = from?.atStartOfDay(zone)?.toInstant() ?: Instant.EPOCH
        val end = to?.plusDays(1)?.atStartOfDay(zone)?.toInstant() ?: FAR_FUTURE
        val rows = transactions.observeBetween(start, end).first()
        val csv = TransactionCsv.write(
            rows,
            accounts.observeAccounts(includeArchived = true).first().associateBy { it.id },
            categories.observeAllCategories().first().associateBy { it.id },
            categories.observeAllSubcategories().first().associateBy { it.id },
            zone,
        )
        val dates = rows.map { it.occurredAt.atZone(zone).toLocalDate() }
        return ExportResult(csv, rows.size, dates.minOrNull(), dates.maxOrNull())
    }

    private companion object {
        val FAR_FUTURE: Instant = Instant.parse("2200-01-01T00:00:00Z")
    }
}
