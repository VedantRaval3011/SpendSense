package app.spendsense.core.parser.statement

import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** Which column holds what. Indexes into the row; null when the statement has no such column. */
data class ColumnMapping(
    val date: Int,
    val description: Int?,
    val debit: Int? = null,
    val credit: Int? = null,
    /** A single signed amount column, or one paired with [drCr]. */
    val amount: Int? = null,
    val drCr: Int? = null,
    val reference: Int? = null,
) {
    init {
        require((debit != null || credit != null) || amount != null) { "A statement needs debit/credit or amount columns" }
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

sealed interface StatementReadResult {
    data class Read(
        val mapping: ColumnMapping,
        val headers: List<String>,
        val rows: List<StatementRow>,
        /** Lines after the header that were not transactions (totals, notes, broken lines). */
        val skippedLines: Int,
    ) : StatementReadResult

    /** No header row with a date and amounts was found. */
    data object NotAStatement : StatementReadResult

    /** The file is damaged or not really the spreadsheet it claims to be. */
    data object Unreadable : StatementReadResult
}

/**
 * Reads bank statement CSV exports (HDFC, ICICI, SBI, Axis, Kotak and similar layouts) by finding
 * the header row and recognising its column names, then turns each line into a [Detection] for
 * the same pipeline SMS uses. The user picks which account the statement belongs to.
 */
class StatementParser(private val zone: ZoneId = ZoneId.systemDefault()) {

    fun read(text: String): StatementReadResult = read(CsvReader.read(text))

    /**
     * Reads a statement file in any supported format (CSV, .xls, .xlsx, HTML saved as .xls).
     * The first sheet that has a statement header is used.
     */
    fun readFile(bytes: ByteArray): StatementReadResult {
        val tables = runCatching { SpreadsheetReader.read(bytes) }.getOrElse { return StatementReadResult.Unreadable }
        return tables.asSequence().map { read(it) }.firstOrNull { it is StatementReadResult.Read } ?: StatementReadResult.NotAStatement
    }

    fun read(table: Table): StatementReadResult {
        val headerIndex = table.take(HEADER_SEARCH_ROWS).indexOfFirst { detectColumns(it) != null }
        if (headerIndex < 0) return StatementReadResult.NotAStatement
        val headers = table[headerIndex]
        val mapping = detectColumns(headers)!!
        val rows = mutableListOf<StatementRow>()
        var skipped = 0
        table.drop(headerIndex + 1).forEachIndexed { offset, cells ->
            val row = parseRow(cells, mapping, headerIndex + offset + 2)
            if (row == null) skipped++ else rows.add(row)
        }
        return StatementReadResult.Read(mapping, headers, rows, skipped)
    }

    /** Turns statement rows into detections for one of the user's accounts. */
    fun detections(rows: List<StatementRow>, accountId: Long, importId: Long?, label: String): List<Detection> {
        val seen = mutableMapOf<String, Int>()
        return rows.map { row ->
            val base = listOf(accountId, row.date, row.direction, row.amountMinor, normalise(row.description), row.reference.orEmpty()).joinToString("|")
            // Two identical lines on one day (two ₹20 teas) are two transactions; the same line in
            // an overlapping statement imported later gets the same number, so it is recognised.
            val occurrence = seen.merge(base, 1, Int::plus)!!
            val narration = NarrationReader.read(row.description, row.direction)
            Detection(
                source = SourceType.CSV_IMPORT,
                fingerprint = sha256("csv|$base|$occurrence"),
                occurredAt = row.date.atTime(12, 0).atZone(zone).toInstant(),
                dateOnly = true,
                amount = Money(row.amountMinor),
                direction = row.direction,
                kind = narration.kind,
                confidence = Confidence(narration.confidence),
                origin = label.take(MAX_LABEL),
                accountId = accountId,
                counterparty = narration.counterparty,
                // The narration's 12-digit UPI/IMPS reference matches what SMS alerts show; the
                // reference column is often the same number zero-padded ("0000612345678901").
                referenceNumber = narration.reference
                    ?: row.reference?.trimStart('0')?.takeIf { it.any(Char::isDigit) && it.length >= 6 },
                paymentMethod = narration.method,
                description = maskDigits(row.description),
                parserVersion = VERSION,
                maskedExcerpt = maskDigits(row.description).take(MAX_EXCERPT),
                importId = importId,
            )
        }
    }

    private fun parseRow(cells: List<String>, m: ColumnMapping, lineNumber: Int): StatementRow? {
        fun cell(i: Int?) = i?.let { cells.getOrNull(it) }.orEmpty().trim()
        val date = parseDate(cell(m.date)) ?: return null
        val description = cell(m.description).replace(Regex("""\s+"""), " ")
        val (amount, direction) = when {
            m.amount != null -> {
                val signed = parseAmount(cell(m.amount)) ?: return null
                val marker = (cell(m.drCr) + " " + cell(m.amount)).lowercase()
                val dir = when {
                    Regex("""\b(dr|debit|d|withdrawal)\b""").containsMatchIn(marker) -> Direction.DEBIT
                    Regex("""\b(cr|credit|c|deposit)\b""").containsMatchIn(marker) -> Direction.CREDIT
                    signed.negative -> Direction.DEBIT
                    m.drCr != null -> return null
                    else -> Direction.CREDIT
                }
                signed.minor to dir
            }
            else -> {
                val debit = parseAmount(cell(m.debit))?.minor ?: 0L
                val credit = parseAmount(cell(m.credit))?.minor ?: 0L
                when {
                    debit > 0 && credit == 0L -> debit to Direction.DEBIT
                    credit > 0 && debit == 0L -> credit to Direction.CREDIT
                    else -> return null
                }
            }
        }
        if (amount <= 0) return null
        return StatementRow(lineNumber, date, description, amount, direction, cell(m.reference).ifBlank { null }?.takeUnless { it.all { c -> c == '0' || c == '-' } })
    }

    private data class Signed(val minor: Long, val negative: Boolean)

    private fun parseAmount(text: String): Signed? {
        val t = text.replace("₹", "").replace(Regex("""(?i)\b(inr|rs\.?)"""), "").trim()
        if (t.isEmpty()) return null
        val negative = t.startsWith("-") || (t.startsWith("(") && t.endsWith(")"))
        val number = Regex("""\d[\d,]*(?:\.\d{1,2})?""").find(t)?.value ?: return null
        val minor = Money.parseMajor(number)?.minorUnits ?: return null
        return Signed(minor, negative)
    }

    private fun normalise(text: String) = text.lowercase().replace(Regex("""\s+"""), " ").trim()

    private fun maskDigits(text: String) = text.replace(Regex("""\d{6,}""")) { "•".repeat(4) + it.value.takeLast(2) }

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val VERSION = 1
        private const val HEADER_SEARCH_ROWS = 40
        private const val MAX_LABEL = 60
        private const val MAX_EXCERPT = 160

        private val dateNames = listOf("txn date", "transaction date", "tran date", "trans date", "date", "posting date", "value date", "value dt")
        private val descriptionNames = listOf("narration", "description", "particulars", "transaction remarks", "remarks", "details", "transaction details")
        private val debitNames = listOf("withdrawal amt", "withdrawal amount", "withdrawals", "withdrawal", "debit amount", "debit", "dr amount", "dr")
        private val creditNames = listOf("deposit amt", "deposit amount", "deposits", "deposit", "credit amount", "credit", "cr amount", "cr")
        private val amountNames = listOf("transaction amount", "amount", "amt")
        private val drCrNames = listOf("dr/cr", "cr/dr", "dr / cr", "debit/credit", "type", "transaction type", "txn type")
        private val referenceNames = listOf("chq./ref.no.", "chq/ref no", "ref no./cheque no.", "ref no", "reference no", "reference", "cheque number", "cheque no", "chq no", "chq. no.", "chqno", "chq / ref no", "utr", "ref no./cheque no")

        /** Finds the columns by name; null if this row is not a statement header. */
        fun detectColumns(headers: List<String>): ColumnMapping? {
            val names = headers.map { h -> h.lowercase().replace(Regex("""\(.*?\)"""), "").replace(Regex("""\s+"""), " ").trim().trimEnd('.') }
            fun find(rawCandidates: List<String>, exclude: Set<Int> = emptySet()): Int? {
                val candidates = rawCandidates.map { it.trimEnd('.') }
                for (c in candidates) {
                    val exact = names.indices.firstOrNull { it !in exclude && names[it] == c }
                    if (exact != null) return exact
                }
                for (c in candidates.filter { it.length > 3 }) {
                    val partial = names.indices.firstOrNull { it !in exclude && names[it].contains(c) && !names[it].contains("balance") && ('/' in c || '/' !in names[it]) }
                    if (partial != null) return partial
                }
                return null
            }
            // "Transaction date" beats "Value date" when both exist.
            val date = find(dateNames) ?: return null
            val used = mutableSetOf(date)
            val debit = find(debitNames, used)?.also { used += it }
            val credit = find(creditNames, used)?.also { used += it }
            val description = find(descriptionNames, used)?.also { used += it }
            val reference = find(referenceNames, used)?.also { used += it }
            if (debit != null && credit != null) return ColumnMapping(date, description, debit = debit, credit = credit, reference = reference)
            val amount = find(amountNames, used)?.also { used += it } ?: return null
            val drCr = find(drCrNames, used)
            return ColumnMapping(date, description, amount = amount, drCr = drCr, reference = reference)
        }

        private val dateFormats: List<DateTimeFormatter> = listOf(
            "d/M/uuuu", "d/M/uu", "d-M-uuuu", "d-M-uu", "d.M.uuuu", "d.M.uu", "uuuu-M-d", "uuuu/M/d",
            "d-MMM-uuuu", "d-MMM-uu", "d MMM uuuu", "d MMM uu", "d/MMM/uuuu", "d/MMM/uu", "d MMMM uuuu", "MMM d, uuuu",
        ).map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH) }

        /** Excel stores dates as days since 30 Dec 1899; statements fall well inside this range. */
        private val excelSerial = Regex("""^\d{5}(?:\.\d+)?$""")
        private val excelEpoch: LocalDate = LocalDate.of(1899, 12, 30)

        fun parseDate(text: String): LocalDate? {
            if (excelSerial.matches(text.trim())) {
                val days = text.trim().substringBefore('.').toLong()
                return if (days in 20_000..80_000) excelEpoch.plusDays(days) else null
            }
            val t = text.trim().substringBefore(' ').takeIf { Regex("""\d""").containsMatchIn(it) && !it.contains(Regex("[A-Za-z]")) } ?: text.trim()
            // Some exports add a time: "29/11/2026 14:05". Try the date part first, then the whole text.
            for (candidate in listOf(t, text.trim())) {
                for (format in dateFormats) {
                    runCatching { return LocalDate.parse(candidate, format) }
                }
            }
            return null
        }
    }
}
