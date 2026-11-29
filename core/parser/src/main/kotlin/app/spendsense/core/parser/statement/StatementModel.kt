package app.spendsense.core.parser.statement

import app.spendsense.core.domain.model.Direction
import java.time.LocalDate

/** Why a statement file can't be opened. */
enum class Protection {
    /** Password-protected workbook (some banks email statements this way). */
    PASSWORD,

    /**
     * Encrypted by a work app-protection policy (Microsoft Intune): the file was saved through a
     * work-managed app, and only managed apps can open it.
     */
    WORK_APP,
}

internal class ProtectedFileException(val protection: Protection) : IllegalArgumentException("Protected file: $protection")

/** How numeric dates are written: 05/11/2026 is 5 November in India, 11 May in the US. */
enum class DateOrder { DAY_FIRST, MONTH_FIRST, YEAR_FIRST }

/** What a column holds. Used to describe and to correct the mapping. */
enum class ColumnRole { DATE, DESCRIPTION, MONEY_OUT, MONEY_IN, AMOUNT, DEBIT_CREDIT, REFERENCE, BALANCE }

/** Which column holds what. Indexes into the row; null when the statement has no such column. */
data class ColumnMapping(
    val date: Int,
    val description: Int?,
    val debit: Int? = null,
    val credit: Int? = null,
    /** A single amount column: signed, with a [drCr] column, with "Dr"/"Cr" in the value, or read from [balance]. */
    val amount: Int? = null,
    val drCr: Int? = null,
    val reference: Int? = null,
    val balance: Int? = null,
    val dateOrder: DateOrder = DateOrder.DAY_FIRST,
    /** Single amount column with no sign or Dr/Cr: the direction comes from how the balance moved. */
    val directionFromBalance: Boolean = false,
    /** Lines are newest first (matters only for [directionFromBalance]). */
    val newestFirst: Boolean = false,
) {
    init {
        require(debit != null || credit != null || amount != null) { "A statement needs money out/in or an amount column" }
        require(!directionFromBalance || (amount != null && balance != null)) { "Reading direction from the balance needs both columns" }
    }

    fun column(role: ColumnRole): Int? = when (role) {
        ColumnRole.DATE -> date
        ColumnRole.DESCRIPTION -> description
        ColumnRole.MONEY_OUT -> debit
        ColumnRole.MONEY_IN -> credit
        ColumnRole.AMOUNT -> amount
        ColumnRole.DEBIT_CREDIT -> drCr
        ColumnRole.REFERENCE -> reference
        ColumnRole.BALANCE -> balance
    }

    /** Compact text form, for remembering a corrected layout. Holds column positions only. */
    fun encode(): String = listOf(
        "v1", date, description ?: "", debit ?: "", credit ?: "", amount ?: "", drCr ?: "", reference ?: "", balance ?: "",
        dateOrder.name, directionFromBalance, newestFirst,
    ).joinToString(";")

    companion object {
        fun decode(text: String): ColumnMapping? = runCatching {
            val p = text.split(';')
            require(p.size == 12 && p[0] == "v1")
            fun i(k: Int) = p[k].ifEmpty { null }?.toInt()
            ColumnMapping(
                date = p[1].toInt(), description = i(2), debit = i(3), credit = i(4), amount = i(5), drCr = i(6),
                reference = i(7), balance = i(8), dateOrder = DateOrder.valueOf(p[9]),
                directionFromBalance = p[10].toBoolean(), newestFirst = p[11].toBoolean(),
            )
        }.getOrNull()
    }
}

/** One statement line, before it becomes a detection. */
data class StatementRow(
    val lineNumber: Int,
    val date: LocalDate,
    val description: String,
    val amountMinor: Long,
    val direction: Direction,
    val reference: String?,
)

/** A column as the user sees it when correcting the mapping. */
data class ColumnInfo(val index: Int, val header: String, val samples: List<String>) {
    /** Header text, or "Column C" when the file has none. */
    val label: String get() = header.ifBlank { "Column ${columnLetter(index)}" }
}

/** How sure the reader is, and why. Shown in the preview. */
data class InferenceReport(
    /** Lines whose balance equals the previous balance plus or minus the amount. */
    val balanceMatches: Int = 0,
    val balanceChecked: Int = 0,
    /** Things the user should check, in plain words. */
    val warnings: List<String> = emptyList(),
    /** True when the layout came from one the user confirmed before. */
    val remembered: Boolean = false,
) {
    val balanceVerified: Boolean get() = balanceChecked >= 2 && balanceMatches * 10 >= balanceChecked * 9
}

sealed interface StatementReadResult {
    data class Read(
        val mapping: ColumnMapping,
        val headers: List<String>,
        val rows: List<StatementRow>,
        /** Lines after the header that were not transactions (totals, notes, broken lines). */
        val skippedLines: Int,
        val columns: List<ColumnInfo> = emptyList(),
        val report: InferenceReport = InferenceReport(),
        /** Identifies this bank's layout, to remember a corrected mapping. */
        val layoutSignature: String = "",
        /** The table that was read, so a corrected mapping can be applied without reopening the file. */
        val table: Table = emptyList(),
    ) : StatementReadResult

    /**
     * Dates and amounts were found, but not which way the money went (or which column is which).
     * The user chooses the columns in the preview.
     */
    data class NeedsMapping(
        val headers: List<String>,
        val columns: List<ColumnInfo>,
        val table: Table,
        val layoutSignature: String,
        val warnings: List<String>,
    ) : StatementReadResult

    /** No dates with amounts were found. */
    data object NotAStatement : StatementReadResult

    /** The file is encrypted; it has to be downloaded again without the protection. */
    data class Protected(val protection: Protection) : StatementReadResult

    /** The file is damaged or not really the spreadsheet it claims to be. */
    data object Unreadable : StatementReadResult
}

internal fun columnLetter(index: Int): String {
    var n = index + 1
    val sb = StringBuilder()
    while (n > 0) {
        val r = (n - 1) % 26
        sb.append('A' + r)
        n = (n - 1) / 26
    }
    return sb.reverse().toString()
}
