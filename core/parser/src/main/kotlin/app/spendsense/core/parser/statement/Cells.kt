package app.spendsense.core.parser.statement

import app.spendsense.core.domain.model.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** Reading individual cells: amounts and dates in the many ways banks write them. */
internal object Cells {

    data class Amount(val minor: Long, val negative: Boolean, val marker: Marker?)

    enum class Marker { DR, CR }

    private val number = Regex("""\d[\d,]*(?:\.\d+)?""")
    private val markerDr = Regex("""(?i)(?:^|[\s\d.(])(dr|debit|d)\.?\s*$""")
    private val markerCr = Regex("""(?i)(?:^|[\s\d.(])(cr|credit|c)\.?\s*$""")
    private val currency = Regex("""(?i)₹|\binr\b|\brs\.?""")

    /** "1,23,456.78", "(123.45)", "-500", "123.45 Dr", "INR 249", "Rs.50". Null for empty, "-" or text. */
    fun amount(text: String): Amount? {
        val t = text.replace(currency, " ").replace(' ', ' ').trim()
        if (t.isEmpty() || t == "-" || t == "--") return null
        val core = t.replace(Regex("""(?i)\s*(dr|cr|debit|credit|d|c)\.?\s*$"""), "").replace(" ", "")
        if (!Regex("""^[(\-+]?\d[\d,]*(?:\.\d+)?\)?-?$""").matches(core)) return null
        val digits = number.find(core)?.value ?: return null
        // Indian and Western grouping both use commas; a lone comma with 1-2 digits after is a decimal comma.
        val normalised = if (Regex("""^\d+,\d{1,2}$""").matches(digits)) digits.replace(',', '.') else digits
        val minor = Money.parseMajor(roundTo2(normalised))?.minorUnits ?: return null
        val negative = core.startsWith("-") || core.endsWith("-") || (core.startsWith("(") && core.endsWith(")"))
        val marker = when {
            markerDr.containsMatchIn(t) -> Marker.DR
            markerCr.containsMatchIn(t) -> Marker.CR
            else -> null
        }
        return Amount(minor, negative, marker)
    }

    private fun roundTo2(text: String): String {
        val plain = text.replace(",", "")
        val dot = plain.indexOf('.')
        if (dot < 0 || plain.length - dot - 1 <= 2) return plain
        return java.math.BigDecimal(plain).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
    }

    fun isDebitCreditWord(text: String): Boolean = text.trim().lowercase().trimEnd('.') in drCrWords

    fun debitCreditMarker(text: String): Marker? = when (text.trim().lowercase().trimEnd('.')) {
        "dr", "d", "debit", "withdrawal", "wdl", "w" -> Marker.DR
        "cr", "c", "credit", "deposit", "dep" -> Marker.CR
        else -> null
    }

    private val drCrWords = setOf("dr", "cr", "d", "c", "debit", "credit", "withdrawal", "deposit", "wdl", "dep", "w")

    // --- Dates ---

    private val numeric = Regex("""^(\d{1,4})[/.\-](\d{1,2})[/.\-](\d{1,4})""")

    private fun formatters(patterns: List<String>) =
        patterns.map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH) }

    private val named = formatters(
        listOf(
            "d-MMM-uuuu", "d-MMM-uu", "d MMM uuuu", "d MMM uu", "d/MMM/uuuu", "d/MMM/uu", "d MMMM uuuu", "d-MMMM-uuuu",
            "MMM d, uuuu", "MMM d uuuu", "MMMM d, uuuu", "dMMMuuuu", "dMMMuu", "d.MMM.uuuu", "uuuu-MMM-d", "d MMM, uuuu", "EEE, d MMM uuuu",
        ),
    )
    private val dayFirst = formatters(listOf("d/M/uuuu", "d/M/uu", "d-M-uuuu", "d-M-uu", "d.M.uuuu", "d.M.uu"))
    private val monthFirst = formatters(listOf("M/d/uuuu", "M/d/uu", "M-d-uuuu", "M-d-uu", "M.d.uuuu", "M.d.uu"))
    private val yearFirst = formatters(listOf("uuuu-M-d", "uuuu/M/d", "uuuu.M.d", "uuuuMMdd"))

    /** Cheap shape check before trying formatters: digits plus a separator or a month name. */
    private val dateShape = Regex("""^\d{8}$|\d{1,4}[/.\-]\d{1,2}[/.\-]\d{2,4}|\d{1,2}[\s\-/.]?[A-Za-z]{3,9}[\s\-/.,']*\d{2,4}|[A-Za-z]{3,9}\s+\d{1,2},?\s+\d{4}|\d{4}-[A-Za-z]{3}-\d{1,2}""")
    private const val CACHE_SIZE = 4096
    private val cache = object : LinkedHashMap<String, LocalDate?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LocalDate?>?) = size > CACHE_SIZE
    }
    private val NONE = LocalDate.MIN

    fun date(text: String, order: DateOrder = DateOrder.DAY_FIRST): LocalDate? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 40 || !dateShape.containsMatchIn(t)) return null
        val key = "${order.ordinal}|$t"
        synchronized(cache) { cache[key] }?.let { return it.takeIf { d -> d != NONE } }
        val result = parseDate(t, order)
        synchronized(cache) { cache[key] = result ?: NONE }
        return result
    }

    /** A date in either day-first or month-first order: used before the column's order is known. */
    fun isDate(text: String): Boolean = date(text, DateOrder.DAY_FIRST) != null || date(text, DateOrder.MONTH_FIRST) != null

    private fun parseDate(t: String, order: DateOrder): LocalDate? {
        // Some exports add a time: "29/11/2026 14:05", "2026-11-29T14:05:00".
        val datePart = t.split('T', ' ').first().takeIf { numeric.containsMatchIn(it) && it.none(Char::isLetter) }
        val numericList = when (order) {
            DateOrder.DAY_FIRST -> dayFirst + yearFirst
            DateOrder.MONTH_FIRST -> monthFirst + yearFirst
            DateOrder.YEAR_FIRST -> yearFirst + dayFirst
        }
        for (candidate in listOfNotNull(datePart, t)) {
            for (f in numericList + named) runCatching { return sane(LocalDate.parse(candidate, f)) }
        }
        // "05 Nov 2026 10:31 AM": try the first three words.
        val words = t.split(Regex("""\s+"""))
        if (words.size > 3) for (f in named) runCatching { return sane(LocalDate.parse(words.take(3).joinToString(" "), f)) }
        return null
    }

    private fun sane(d: LocalDate): LocalDate? = d.takeIf { it.year in 1990..2100 }

    /** Votes on day-first vs month-first from the numeric dates in a column. */
    fun dateOrder(values: List<String>): DateOrder {
        var dayFirstVotes = 0
        var monthFirstVotes = 0
        var yearFirstVotes = 0
        values.forEach { v ->
            val m = numeric.find(v.trim()) ?: return@forEach
            val (a, b) = m.groupValues[1] to m.groupValues[2]
            when {
                a.length == 4 -> yearFirstVotes++
                a.toInt() > 12 -> dayFirstVotes++
                b.toInt() > 12 -> monthFirstVotes++
            }
        }
        return when {
            yearFirstVotes > dayFirstVotes + monthFirstVotes -> DateOrder.YEAR_FIRST
            monthFirstVotes > dayFirstVotes -> DateOrder.MONTH_FIRST
            else -> DateOrder.DAY_FIRST // Indian banks; also the answer when nothing decides it
        }
    }

    fun header(text: String): String =
        text.lowercase().replace(Regex("""\(.*?\)"""), "").replace(Regex("""[\s_]+"""), " ").trim().trimEnd('.', ':')
}
