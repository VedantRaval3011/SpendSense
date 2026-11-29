package app.spendsense.core.parser.statement

/**
 * Works out a statement's layout from what is in the cells, not just what the columns are called,
 * so renamed, reordered, extra or missing columns (or no header at all) still read correctly.
 *
 * 1. Data lines are the lines with a date and at least one amount.
 * 2. Each column is profiled over those lines: how often it holds a date, an amount, a Dr/Cr
 *    word, long text or reference-like codes.
 * 3. Every plausible reading of the amount columns (money out + money in, a signed amount, an
 *    amount with a Dr/Cr column or suffix, an amount whose direction follows the balance) is
 *    checked against the running balance. A reading the balance confirms on nine lines in ten wins.
 * 4. Without a balance to check against, header names, then narration words ("salary",
 *    "refund"…), decide; the report then asks the user to check the preview.
 */
internal object ColumnInference {

    /** [mapping] is null when the layout was found but money in vs out couldn't be told apart: the user must say. */
    data class Result(val mapping: ColumnMapping?, val headerRow: Int?, val headers: List<String>, val report: InferenceReport)

    private const val MIN_SHARE = 0.6
    private const val MAX_MONEY_COLUMNS = 6

    fun infer(table: Table): Result? {
        if (table.isEmpty()) return null
        val width = table.maxOf { it.size }
        val rows = table.map { r -> List(width) { r.getOrElse(it) { "" }.trim() } }

        // 1. Candidate date columns and data lines.
        val dateHits = IntArray(width)
        val looksLikeData = rows.map { row ->
            val dates = row.indices.filter { Cells.isDate(row[it]) }
            val amounts = row.indices.filter { it !in dates && Cells.amount(row[it]) != null }
            dates.forEach { dateHits[it]++ }
            dates.isNotEmpty() && amounts.isNotEmpty()
        }
        val dataCount = looksLikeData.count { it }
        if (dataCount == 0) return null

        val first = looksLikeData.indexOf(true)
        val headerRow = findHeader(rows, first)
        val headers = headerText(rows, headerRow, width)
        val names = headers.map(Cells::header)

        val dateCandidates = (0 until width).filter { dateHits[it] >= dataCount * MIN_SHARE }
        if (dateCandidates.isEmpty()) return null
        // Transaction date beats value date when both are present; otherwise the leftmost.
        val dateCol = dateCandidates.firstOrNull { c -> Regex("""\b(txn|tran|trans|transaction|posting|post|book(ing)?)\b""").containsMatchIn(names[c]) }
            ?: dateCandidates.firstOrNull { c -> !names[c].contains("value") }
            ?: dateCandidates.first()

        val data = rows.indices.filter { looksLikeData[it] && Cells.isDate(rows[it][dateCol]) }
        val order = Cells.dateOrder(data.map { rows[it][dateCol] })
        fun col(c: Int) = data.map { rows[it][c] }

        // 2. Profiles.
        val others = (0 until width).filter { it != dateCol && it !in dateCandidates.filter { d -> d != dateCol && isMostlyDates(col(d)) } }
        val drCrCol = others.firstOrNull { c ->
            val filled = col(c).filter { it.isNotEmpty() }
            filled.isNotEmpty() && filled.count(Cells::isDebitCreditWord) >= filled.size * 0.9
        }
        // Real statements have at most four money columns; keep the six likeliest so the checks stay quick.
        val amountCols = others.filter { it != drCrCol && isAmountColumn(col(it), names[it]) }
            .sortedByDescending { moneyScore(col(it), names[it]) }
            .take(MAX_MONEY_COLUMNS)
            .sorted()

        // 3. Readings checked against the balance.
        val parsed = amountCols.associateWith { c -> col(c).map(Cells::amount) }
        val readings = mutableListOf<Reading>()
        for (balance in amountCols + listOf<Int?>(null)) {
            val money = amountCols.filter { it != balance }
            for (a in money) for (b in money) if (a != b) readings += Reading.Pair(a, b, balance)
            for (a in money) {
                if (drCrCol != null) readings += Reading.WithDrCr(a, drCrCol, balance, data.map { Cells.debitCreditMarker(rows[it][drCrCol]) })
                readings += Reading.Signed(a, balance)
                if (balance != null) readings += Reading.FromBalance(a, balance)
            }
        }
        val scored = readings.map { it to it.balanceFit(parsed, rows.size) }
        val best = scored.filter { (r, fit) -> r.balance != null && fit.checked >= 2 }
            .maxWithOrNull(compareBy<Pair<Reading, Fit>> { it.second.share }.thenBy { it.second.matches }.thenBy { -it.first.complexity })

        val warnings = mutableListOf<String>()
        val chosen: Reading
        val fit: Fit
        if (best != null && best.second.share >= 0.9) {
            chosen = best.first
            fit = best.second
        } else {
            chosen = withoutBalance(amountCols, drCrCol, parsed, names, rows, data, warnings)
                ?: return Result(null, headerRow, headers, InferenceReport(warnings = warnings))
            fit = Fit(0, 0, false)
            if (amountCols.size > 1 && best != null && best.second.checked >= 2) {
                warnings += "The balance column doesn't add up line by line, so please check money in and money out in the preview."
            }
        }

        // 4. Description and reference among the columns left over.
        val used = setOfNotNull(dateCol, drCrCol, chosen.balance) + chosen.moneyColumns
        val rest = (0 until width).filter { it !in used && it !in dateCandidates }
        val description = rest.maxByOrNull { textScore(col(it), names[it]) }?.takeIf { textScore(col(it), names[it]) > 0 }
        val reference = rest.filter { it != description }.maxByOrNull { referenceScore(col(it), names[it]) }
            ?.takeIf { referenceScore(col(it), names[it]) > 0.5 }
        if (description == null) warnings += "No description column was found; transactions will have no narration."

        val mapping = chosen.toMapping(dateCol, description, reference, order, fit.newestFirst)
        return Result(mapping, headerRow, headers, InferenceReport(fit.matches, fit.checked, warnings))
    }

    // --- Readings of the amount columns ---

    data class Fit(val matches: Int, val checked: Int, val newestFirst: Boolean) {
        val share: Double get() = if (checked == 0) 0.0 else matches.toDouble() / checked
    }

    private sealed class Reading(val balance: Int?) {
        abstract val moneyColumns: Set<Int>
        abstract val complexity: Int

        /** Signed change per line, or null if the line has no usable amount. */
        abstract fun signed(i: Int, p: Map<Int, List<Cells.Amount?>>, rows: Int): Long?

        abstract fun toMapping(date: Int, description: Int?, reference: Int?, order: DateOrder, newestFirst: Boolean): ColumnMapping

        class Pair(val out: Int, val inn: Int, balance: Int?) : Reading(balance) {
            override val moneyColumns = setOf(out, inn)
            override val complexity = 1
            override fun signed(i: Int, p: Map<Int, List<Cells.Amount?>>, rows: Int): Long? {
                val o = p.getValue(out)[i]?.minor ?: 0
                val n = p.getValue(inn)[i]?.minor ?: 0
                return if (o == 0L && n == 0L) null else n - o
            }
            override fun toMapping(date: Int, description: Int?, reference: Int?, order: DateOrder, newestFirst: Boolean) =
                ColumnMapping(date, description, debit = out, credit = inn, reference = reference, balance = balance, dateOrder = order)
        }

        class Signed(val amount: Int, balance: Int?) : Reading(balance) {
            override val moneyColumns = setOf(amount)
            override val complexity = 2
            override fun signed(i: Int, p: Map<Int, List<Cells.Amount?>>, rows: Int): Long? {
                val a = p.getValue(amount)[i] ?: return null
                val negative = a.negative || a.marker == Cells.Marker.DR
                return if (negative) -a.minor else a.minor
            }
            override fun toMapping(date: Int, description: Int?, reference: Int?, order: DateOrder, newestFirst: Boolean) =
                ColumnMapping(date, description, amount = amount, reference = reference, balance = balance, dateOrder = order)
        }

        class WithDrCr(val amount: Int, val drCr: Int, balance: Int?, val markers: List<Cells.Marker?>) : Reading(balance) {
            override val moneyColumns = setOf(amount)
            override val complexity = 2
            override fun signed(i: Int, p: Map<Int, List<Cells.Amount?>>, rows: Int): Long? {
                val a = p.getValue(amount)[i] ?: return null
                return when (markers.getOrNull(i)) {
                    Cells.Marker.DR -> -a.minor
                    Cells.Marker.CR -> a.minor
                    null -> null
                }
            }
            override fun toMapping(date: Int, description: Int?, reference: Int?, order: DateOrder, newestFirst: Boolean) =
                ColumnMapping(date, description, amount = amount, drCr = drCr, reference = reference, balance = balance, dateOrder = order)
        }

        /** No sign anywhere: |change in balance| must equal the amount; the sign of the change is the direction. */
        class FromBalance(val amount: Int, balance: Int) : Reading(balance) {
            override val moneyColumns = setOf(amount)
            override val complexity = 3
            override fun signed(i: Int, p: Map<Int, List<Cells.Amount?>>, rows: Int): Long? = p.getValue(amount)[i]?.minor
            override fun toMapping(date: Int, description: Int?, reference: Int?, order: DateOrder, newestFirst: Boolean) =
                ColumnMapping(date, description, amount = amount, reference = reference, balance = balance, dateOrder = order, directionFromBalance = true, newestFirst = newestFirst)
        }

        /** How many lines the balance confirms, trying oldest-first and newest-first order. */
        fun balanceFit(p: Map<Int, List<Cells.Amount?>>, rows: Int): Fit {
            val b = balance ?: return Fit(0, 0, false)
            val balances = p.getValue(b).map { a -> a?.let { if (it.negative || it.marker == Cells.Marker.DR) -it.minor else it.minor } }
            val n = balances.size
            fun fit(newestFirst: Boolean): Fit {
                var matches = 0
                var checked = 0
                for (i in 0 until n) {
                    val previous = if (newestFirst) i + 1 else i - 1
                    if (previous !in 0 until n) continue
                    val now = balances[i] ?: continue
                    val before = balances[previous] ?: continue
                    val change = signed(i, p, rows) ?: continue
                    checked++
                    val delta = now - before
                    if (if (this is FromBalance) kotlin.math.abs(delta) == change else delta == change) matches++
                }
                return Fit(matches, checked, newestFirst)
            }
            val asc = fit(false)
            val desc = fit(true)
            return if (desc.matches > asc.matches) desc else asc
        }
    }

    private fun withoutBalance(
        amountCols: List<Int>,
        drCrCol: Int?,
        parsed: Map<Int, List<Cells.Amount?>>,
        names: List<String>,
        rows: List<List<String>>,
        data: List<Int>,
        warnings: MutableList<String>,
    ): Reading? {
        val byName = { patterns: List<String> -> amountCols.firstOrNull { c -> patterns.any { Regex("""\b$it\b""").containsMatchIn(names[c]) } } }
        val balanceByName = amountCols.firstOrNull { Regex("""bal|closing|running|available""").containsMatchIn(names[it]) }
        val money = amountCols.filter { it != balanceByName }
        val outByName = byName(listOf("withdraw\\w*", "debits?", "dr", "paid out", "money out", "out"))?.takeIf { it in money }
        val inByName = byName(listOf("deposits?", "credits?", "cr", "paid in", "money in", "in"))?.takeIf { it in money && it != outByName }
        if (outByName != null && inByName != null) return Reading.Pair(outByName, inByName, balanceByName)

        // Two columns that are never both filled: money out and money in, orientation from the narration.
        val pairs = money.flatMap { a -> money.filter { it > a }.map { a to it } }.filter { (a, b) ->
            val both = parsed.getValue(a).indices.count { parsed.getValue(a)[it] != null && parsed.getValue(b)[it] != null && parsed.getValue(a)[it]!!.minor > 0 && parsed.getValue(b)[it]!!.minor > 0 }
            val either = parsed.getValue(a).indices.count { (parsed.getValue(a)[it]?.minor ?: 0) > 0 || (parsed.getValue(b)[it]?.minor ?: 0) > 0 }
            either > 0 && both <= either * 0.05
        }
        pairs.firstOrNull()?.let { (a, b) ->
            val vote = creditVote(a, parsed, rows, data) - creditVote(b, parsed, rows, data)
            if (vote == 0) warnings += "Couldn't tell for sure which column is money out; please check the preview."
            return if (vote > 0) Reading.Pair(b, a, balanceByName) else Reading.Pair(a, b, balanceByName)
        }

        val single = money.firstOrNull { names[it].contains("amount") || names[it].contains("amt") } ?: money.firstOrNull() ?: return null
        if (drCrCol != null) return Reading.WithDrCr(single, drCrCol, balanceByName, data.map { i -> Cells.debitCreditMarker(rows[i][drCrCol]) })
        val values = parsed.getValue(single).filterNotNull()
        if (values.any { it.negative || it.marker != null }) return Reading.Signed(single, balanceByName)
        warnings += "This statement doesn't say which lines are money out. Choose a Debit/Credit or Balance column in the preview."
        return null
    }

    /** How strongly the narrations on lines where [column] is filled sound like money coming in. */
    private fun creditVote(column: Int, parsed: Map<Int, List<Cells.Amount?>>, rows: List<List<String>>, data: List<Int>): Int {
        val credit = Regex("""(?i)\b(salary|sal|refund|reversal|interest|int\.?\s?pd|cashback|dividend|deposit|received|by transfer|neft cr|imps cr|cr)\b""")
        val debit = Regex("""(?i)\b(pos|atm|nwd|purchase|paid|bill|emi|to transfer|withdrawal|dr)\b""")
        var score = 0
        parsed.getValue(column).forEachIndexed { i, a ->
            if ((a?.minor ?: 0) <= 0) return@forEachIndexed
            val text = rows[data[i]].joinToString(" ")
            if (credit.containsMatchIn(text)) score++
            if (debit.containsMatchIn(text)) score--
        }
        return score
    }

    // --- Column profiles ---

    private fun isMostlyDates(values: List<String>) = values.count(Cells::isDate) >= values.size * MIN_SHARE

    private fun isAmountColumn(values: List<String>, name: String): Boolean {
        val filled = values.filter { it.isNotEmpty() && it != "-" }
        // A money column can be empty in a given file (no deposits that month); its name still says what it is.
        if (filled.isEmpty()) return Regex("""\b(withdraw\w*|deposits?|debits?|credits?|amount|amt|dr|cr|paid|received|money)\b""").containsMatchIn(name)
        val amounts = filled.mapNotNull(Cells::amount)
        if (amounts.size < filled.size * 0.9) return false
        // Serial numbers (1, 2, 3…) and long codes (account or reference numbers) are not money.
        val ints = filled.mapNotNull { it.replace(",", "").toLongOrNull() }
        if (ints.size == filled.size && ints.size >= 3 && ints.zipWithNext().all { (a, b) -> b == a + 1 || b == a - 1 }) return false
        if (filled.all { it.replace(",", "").length >= 9 && '.' !in it && it.all { ch -> ch.isDigit() } }) return false
        if (Regex("""\b(s\.?\s?no|sl|serial|sr|chq|cheque|ref|utr|sol|branch|code|id)\b""").containsMatchIn(name) && amounts.none { a -> a.minor % 100 != 0L }) return false
        return true
    }

    private fun moneyScore(values: List<String>, name: String): Double {
        val filled = values.filter { it.isNotEmpty() && it != "-" }
        val withPaise = filled.count { Regex("""\.\d{2}\b""").containsMatchIn(it) }.toDouble() / filled.size.coerceAtLeast(1)
        val named = if (Regex("""\b(withdraw\w*|deposits?|debits?|credits?|amount|amt|dr|cr|bal\w*|paid|received)\b""").containsMatchIn(name)) 2.0 else 0.0
        return named + withPaise + filled.size.toDouble() / values.size.coerceAtLeast(1)
    }

    private fun textScore(values: List<String>, name: String): Double {
        val filled = values.filter { it.isNotEmpty() }
        if (filled.isEmpty()) return 0.0
        val letters = filled.sumOf { v -> v.count(Char::isLetter) }.toDouble() / filled.sumOf { it.length }.coerceAtLeast(1)
        val avg = filled.sumOf { it.length }.toDouble() / filled.size
        val distinct = filled.toSet().size.toDouble() / filled.size
        val bonus = if (Regex("""narration|description|particular|remark|detail|transaction|info""").containsMatchIn(name)) 2.0 else 1.0
        return if (letters < 0.3) 0.0 else avg * letters * (0.5 + distinct) * bonus * filled.size / values.size
    }

    private fun referenceScore(values: List<String>, name: String): Double {
        val filled = values.filter { it.isNotEmpty() && it != "-" }
        if (filled.isEmpty()) return 0.0
        val codeLike = filled.count { v -> v.count(Char::isDigit) >= 6 && v.length <= 30 }.toDouble() / filled.size
        val distinct = filled.toSet().size.toDouble() / filled.size
        val bonus = if (Regex("""ref|chq|cheque|utr|rrn|txn id|transaction id""").containsMatchIn(name)) 0.4 else 0.0
        return codeLike * distinct + bonus
    }

    // --- Header ---

    /** The nearest mostly-text line above the first data line, if any. */
    private fun findHeader(rows: List<List<String>>, firstData: Int): Int? {
        for (i in firstData - 1 downTo maxOf(0, firstData - 8)) {
            val filled = rows[i].filter { it.isNotEmpty() }
            if (filled.size >= 2 && filled.count { v -> v.any(Char::isLetter) && Cells.amount(v) == null && !Cells.isDate(v) } >= filled.size * 0.7) return i
        }
        return null
    }

    /** Header text per column; a two-line header ("Amount" above "Debit | Credit") is combined. */
    private fun headerText(rows: List<List<String>>, headerRow: Int?, width: Int): List<String> {
        if (headerRow == null) return List(width) { "" }
        val main = rows[headerRow]
        val above = rows.getOrNull(headerRow - 1)
        // A group label over some columns ("Amount" over Debit | Credit), not a bank's title line in the first cell.
        val aboveFilled = above?.withIndex()?.filter { it.value.isNotEmpty() }.orEmpty()
        val aboveIsHeader = above != null && aboveFilled.size in 1 until main.count { it.isNotEmpty() } &&
            !(aboveFilled.size == 1 && aboveFilled[0].index == 0) &&
            aboveFilled.all { (_, v) -> v.length <= 20 && v.any(Char::isLetter) && Cells.amount(v) == null }
        return List(width) { c ->
            val top = if (aboveIsHeader) generateSequence(c) { it - 1 }.take(c + 1).map { above!![it] }.firstOrNull { it.isNotEmpty() }.orEmpty() else ""
            listOf(top, main[c]).filter { it.isNotEmpty() }.distinct().joinToString(" ").trim()
        }
    }
}
