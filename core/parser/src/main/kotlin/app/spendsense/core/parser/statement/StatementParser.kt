package app.spendsense.core.parser.statement

import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads bank statements in whatever layout the bank chose. The layout is inferred from the cells
 * ([ColumnInference]) and checked against the running balance; a layout the user corrected or
 * confirmed before is reused for files with the same columns. Each line becomes a [Detection]
 * for the same pipeline SMS uses, for the account the user picked.
 */
class StatementParser(private val zone: ZoneId = ZoneId.systemDefault()) {

    fun read(text: String): StatementReadResult = read(CsvReader.read(text))

    /**
     * Reads a statement file in any supported format (CSV, .xls, .xlsx, HTML saved as .xls).
     * The first sheet that reads as a statement is used. [remembered] looks up a layout the user
     * confirmed before, by [layoutSignature].
     */
    fun readFile(bytes: ByteArray, remembered: (signature: String) -> ColumnMapping? = { null }): StatementReadResult {
        val tables = runCatching { SpreadsheetReader.read(bytes) }.getOrElse { e ->
            return if (e is ProtectedFileException) StatementReadResult.Protected(e.protection) else StatementReadResult.Unreadable
        }
        // Last line of defence: whatever a damaged file does to the reader, the app gets an answer.
        return runCatching {
            val results = tables.asSequence().map { read(it, remembered = remembered) }
            results.firstOrNull { it is StatementReadResult.Read }
                ?: results.firstOrNull { it is StatementReadResult.NeedsMapping }
                ?: StatementReadResult.NotAStatement
        }.getOrElse { StatementReadResult.Unreadable }
    }

    /** Reads [table] with an explicit [mapping] (the user's correction), or works the layout out. */
    fun read(table: Table, mapping: ColumnMapping? = null, remembered: (signature: String) -> ColumnMapping? = { null }): StatementReadResult {
        val inferred = ColumnInference.infer(table)
        val headerRow = inferred?.headerRow ?: mapping?.let { guessHeaderRow(table, it) }
        val headers = inferred?.headers ?: headerRow?.let { r -> table[r] }.orEmpty()
        if (inferred == null && mapping == null) return StatementReadResult.NotAStatement
        val signature = layoutSignature(headers)
        val saved = if (mapping == null && signature.isNotEmpty()) remembered(signature) else null
        val useSaved = saved != null && saved.fits(table)
        val chosen = mapping ?: saved?.takeIf { useSaved } ?: inferred?.mapping
            ?: return StatementReadResult.NeedsMapping(headers, columns(table, headers, headerRow), table, signature, inferred?.report?.warnings.orEmpty())
        val (rows, skipped, unresolved) = extract(table, chosen, headerRow)
        if (rows.isEmpty()) return if (mapping != null) StatementReadResult.NeedsMapping(headers, columns(table, headers, headerRow), table, signature, listOf("No transactions were found with these columns.")) else StatementReadResult.NotAStatement
        val warnings = buildList {
            if (mapping == null && !useSaved) addAll(inferred?.report?.warnings.orEmpty())
            if (unresolved > 0) add("$unresolved line(s) had no balance to tell money in from money out and were left out.")
        }
        val check = if (chosen.balance != null) balanceCheck(rows, table, chosen) else null
        return StatementReadResult.Read(
            mapping = chosen,
            headers = headers,
            rows = rows,
            skippedLines = skipped + unresolved,
            columns = columns(table, headers, headerRow),
            report = InferenceReport(
                balanceMatches = check?.first ?: 0,
                balanceChecked = check?.second ?: 0,
                warnings = warnings,
                remembered = useSaved && mapping == null,
            ),
            layoutSignature = signature,
            table = table,
        )
    }

    /**
     * Builds a mapping from the columns the user picked in the preview. Works out the rest itself:
     * date order, whether amounts carry a sign, and (for unsigned amounts with a balance) whether
     * the lines run oldest or newest first. Null when the choices can't tell money in from out.
     */
    fun mappingFromChoices(table: Table, choices: Map<ColumnRole, Int>): ColumnMapping? {
        val date = choices[ColumnRole.DATE] ?: return null
        val body = table.filter { Cells.isDate(it.getOrElse(date) { "" }) }
        val order = Cells.dateOrder(body.map { it.getOrElse(date) { "" } })
        val out = choices[ColumnRole.MONEY_OUT]
        val inn = choices[ColumnRole.MONEY_IN]
        if (out == null && inn == null && choices[ColumnRole.AMOUNT] == null) return null
        val base = ColumnMapping(
            date = date,
            description = choices[ColumnRole.DESCRIPTION],
            debit = out, credit = inn,
            amount = if (out == null && inn == null) choices[ColumnRole.AMOUNT] else null,
            drCr = if (out == null && inn == null) choices[ColumnRole.DEBIT_CREDIT] else null,
            reference = choices[ColumnRole.REFERENCE],
            balance = choices[ColumnRole.BALANCE],
            dateOrder = order,
        )
        val amount = base.amount ?: return base
        if (base.drCr != null) return base
        val signed = body.mapNotNull { Cells.amount(it.getOrElse(amount) { "" }) }.any { it.negative || it.marker != null }
        if (signed) return base
        if (base.balance == null) return null
        val candidates = listOf(false, true).map { newest -> base.copy(directionFromBalance = true, newestFirst = newest) }
        return candidates.maxBy { m -> (read(table, mapping = m) as? StatementReadResult.Read)?.rows?.size ?: -1 }
            .takeIf { m -> read(table, mapping = m) is StatementReadResult.Read }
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

    private data class Raw(val line: Int, val date: LocalDate, var description: String, val amount: Long, val direction: Direction?, val reference: String?, val balance: Long?)

    /** Lines → rows: continuation lines join the narration above; footer and note lines are skipped. */
    private fun extract(table: Table, m: ColumnMapping, headerRow: Int?): Triple<List<StatementRow>, Int, Int> {
        val raws = mutableListOf<Raw>()
        var skipped = 0
        val pending = mutableListOf<String>()
        for (index in (headerRow ?: -1) + 1 until table.size) {
            val cells = table[index]
            if (cells.joinToString("").none(Char::isLetterOrDigit)) continue
            val date = Cells.date(cells.getOrElse(m.date) { "" }, m.dateOrder)
            val raw = date?.let { parseLine(cells, m, index + 1, it) }
            when {
                raw != null -> {
                    // Wrapped narration lines sit between the line they belong to and the next one.
                    if (pending.isNotEmpty()) raws.last().description += " " + pending.joinToString(" ")
                    pending.clear()
                    raws += raw
                }
                date == null && raws.isNotEmpty() && isContinuation(cells, m) -> pending += cells[m.description!!].trim()
                else -> {
                    skipped += 1 + pending.size
                    pending.clear()
                }
            }
        }
        // Text after the last transaction is a note, not part of it.
        skipped += pending.size
        var unresolved = 0
        val rows = raws.mapIndexedNotNull { i, r ->
            val direction = r.direction ?: directionFromBalance(raws, i, m.newestFirst)
            if (direction == null) { unresolved++; null }
            else StatementRow(r.line, r.date, r.description.replace(Regex("""\s+"""), " ").trim(), r.amount, direction, r.reference)
        }
        return Triple(rows, skipped, unresolved)
    }

    private fun isContinuation(cells: List<String>, m: ColumnMapping): Boolean {
        val desc = m.description ?: return false
        val text = cells.getOrElse(desc) { "" }.trim()
        if (text.isEmpty() || !text.any(Char::isLetterOrDigit)) return false
        if (Regex("""(?i)\b(total|summary|opening|closing|balance|generated|page \d|end of|statement|legend|abbreviation|disclaimer|computer)""").containsMatchIn(text)) return false
        return cells.withIndex().all { (i, v) -> i == desc || v.isBlank() }
    }

    private fun parseLine(cells: List<String>, m: ColumnMapping, line: Int, date: LocalDate): Raw? {
        fun cell(i: Int?) = i?.let { cells.getOrNull(it) }.orEmpty().trim()
        val description = cell(m.description).replace(Regex("""\s+"""), " ")
        val balance = m.balance?.let { Cells.amount(cell(it)) }?.let { if (it.negative || it.marker == Cells.Marker.DR) -it.minor else it.minor }
        val reference = cell(m.reference).ifBlank { null }?.takeUnless { it.all { c -> c == '0' || c == '-' } }
        val (amount, direction) = when {
            m.amount != null -> {
                val a = Cells.amount(cell(m.amount)) ?: return null
                val dir = when {
                    m.drCr != null -> when (Cells.debitCreditMarker(cell(m.drCr))) {
                        Cells.Marker.DR -> Direction.DEBIT
                        Cells.Marker.CR -> Direction.CREDIT
                        null -> return null
                    }
                    a.marker == Cells.Marker.DR -> Direction.DEBIT
                    a.marker == Cells.Marker.CR -> Direction.CREDIT
                    m.directionFromBalance -> null
                    a.negative -> Direction.DEBIT
                    else -> Direction.CREDIT
                }
                a.minor to dir
            }
            else -> {
                val debit = Cells.amount(cell(m.debit))?.minor ?: 0L
                val credit = Cells.amount(cell(m.credit))?.minor ?: 0L
                when {
                    debit > 0 && credit == 0L -> debit to Direction.DEBIT
                    credit > 0 && debit == 0L -> credit to Direction.CREDIT
                    else -> return null
                }
            }
        }
        if (amount <= 0) return null
        return Raw(line, date, description, amount, direction, reference, balance)
    }

    /**
     * Direction of line [i] from how the balance moved since the line before it. The first line
     * has no balance before it, so it stays unresolved and is reported.
     */
    private fun directionFromBalance(raws: List<Raw>, i: Int, newestFirst: Boolean): Direction? {
        val now = raws[i].balance ?: return null
        val before = raws.getOrNull(if (newestFirst) i + 1 else i - 1)?.balance ?: return null
        if (kotlin.math.abs(now - before) != raws[i].amount) return null
        return if (now > before) Direction.CREDIT else Direction.DEBIT
    }

    /** How many lines the balance column confirms with this mapping. */
    private fun balanceCheck(rows: List<StatementRow>, table: Table, m: ColumnMapping): Pair<Int, Int> {
        val balances = rows.map { r -> Cells.amount(table[r.lineNumber - 1].getOrElse(m.balance!!) { "" })?.let { if (it.negative || it.marker == Cells.Marker.DR) -it.minor else it.minor } }
        fun count(newestFirst: Boolean): Pair<Int, Int> {
            var ok = 0
            var checked = 0
            for (i in rows.indices) {
                val prev = if (newestFirst) i + 1 else i - 1
                val b = balances[i] ?: continue
                val p = balances.getOrNull(prev) ?: continue
                checked++
                val signed = if (rows[i].direction == Direction.CREDIT) rows[i].amountMinor else -rows[i].amountMinor
                if (b - p == signed) ok++
            }
            return ok to checked
        }
        return listOf(count(false), count(true)).maxBy { it.first }
    }

    private fun columns(table: Table, headers: List<String>, headerRow: Int?): List<ColumnInfo> {
        val width = maxOf(headers.size, table.maxOfOrNull { it.size } ?: 0)
        val body = table.drop((headerRow ?: -1) + 1)
        return List(width) { c ->
            ColumnInfo(c, headers.getOrElse(c) { "" }, body.map { it.getOrElse(c) { "" }.trim() }.filter { it.isNotEmpty() }.take(3))
        }
    }

    /** With a user's mapping and no inferred layout: the line above the first dated line, if it is text. */
    private fun guessHeaderRow(table: Table, m: ColumnMapping): Int? {
        val first = table.indexOfFirst { Cells.date(it.getOrElse(m.date) { "" }, m.dateOrder) != null }
        if (first <= 0) return null
        return (first - 1 downTo 0).firstOrNull { i -> table[i].count { it.isNotBlank() } >= 2 }
            ?.takeIf { i -> table[i].none { Cells.amount(it) != null } }
    }

    /** Whether a remembered mapping still makes sense for this file. */
    private fun ColumnMapping.fits(table: Table): Boolean {
        val width = table.maxOf { it.size }
        val all = listOfNotNull(date, description, debit, credit, amount, drCr, reference, balance)
        if (all.any { it >= width }) return false
        val dated = table.count { Cells.date(it.getOrElse(date) { "" }, dateOrder) != null }
        return dated >= 1
    }

    private fun normalise(text: String) = text.lowercase().replace(Regex("""\s+"""), " ").trim()

    private fun maskDigits(text: String) = text.replace(Regex("""\d{6,}""")) { "•".repeat(4) + it.value.takeLast(2) }

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val VERSION = 2
        private const val MAX_LABEL = 60
        private const val MAX_EXCERPT = 160

        /** Same column names in the same order = same bank layout. Empty when the file has no header. */
        fun layoutSignature(headers: List<String>): String {
            val names = headers.map(Cells::header)
            if (names.count { it.isNotEmpty() } < 2) return ""
            return MessageDigest.getInstance("SHA-256").digest(names.joinToString("|").toByteArray())
                .take(12).joinToString("") { "%02x".format(it) }
        }

        fun parseDate(text: String, order: DateOrder = DateOrder.DAY_FIRST): LocalDate? = Cells.date(text, order)
    }
}
