package app.spendsense.core.parser.statement

/** One sheet of cells as text, row by row. */
typealias Table = List<List<String>>

/** The file formats a statement can arrive in, recognised from the bytes rather than the name. */
enum class StatementFormat { CSV, XLS, XLSX, HTML, WORK_ENCRYPTED }

/**
 * Turns any supported statement file into tables. Banks often name files wrongly (an HTML page
 * or tab-separated text saved as ".xls"), so the format comes from the content.
 */
object SpreadsheetReader {

    fun detect(bytes: ByteArray): StatementFormat = when {
        // Microsoft Intune app protection wraps files saved by managed apps: "\0MSMAMARPCRYPT…AES/CBC".
        String(bytes.copyOf(minOf(bytes.size, 64)), Charsets.ISO_8859_1).contains("MSMAMARPCRYPT") -> StatementFormat.WORK_ENCRYPTED
        bytes.startsWith(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) -> StatementFormat.XLS
        bytes.startsWith(0x50, 0x4B, 0x03, 0x04) -> StatementFormat.XLSX
        looksLikeHtml(bytes) -> StatementFormat.HTML
        else -> StatementFormat.CSV
    }

    /** Every sheet in the file; a CSV or HTML file has one (HTML: one per table). */
    fun read(bytes: ByteArray): List<Table> = when (detect(bytes)) {
        StatementFormat.XLS -> XlsReader.read(bytes)
        StatementFormat.XLSX -> XlsxReader.read(bytes)
        StatementFormat.HTML -> HtmlTableReader.read(decode(bytes))
        StatementFormat.CSV -> {
            val text = decode(bytes)
            require(!looksBinary(text)) { "Not a spreadsheet or text file" }
            listOf(CsvReader.read(text))
        }
        StatementFormat.WORK_ENCRYPTED -> throw ProtectedFileException(Protection.WORK_APP)
    }.map { table -> table.take(Limits.MAX_ROWS).map { row -> if (row.size > Limits.MAX_COLUMNS) row.take(Limits.MAX_COLUMNS) else row } }

    /** UTF-8 (with or without BOM) or UTF-16 with BOM; anything else falls back to Windows-1252. */
    fun decode(bytes: ByteArray): String = when {
        bytes.startsWith(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.startsWith(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> {
            val utf8 = String(bytes, Charsets.UTF_8)
            if ('�' in utf8) String(bytes, charset("windows-1252")) else utf8.removePrefix("﻿")
        }
    }

    /** Control characters in text mean an unknown binary format, not a CSV. */
    private fun looksBinary(text: String): Boolean {
        val head = text.take(4096)
        if (head.isEmpty()) return false
        val control = head.count { it < ' ' && it != '\n' && it != '\r' && it != '\t' || it == '\uFFFD' }
        return control * 20 > head.length
    }

    private fun looksLikeHtml(bytes: ByteArray): Boolean {
        val head = decode(bytes.copyOf(minOf(bytes.size, 4096))).lowercase()
        return "<table" in head || "<html" in head || "<!doctype html" in head
    }

    private fun ByteArray.startsWith(vararg prefix: Int) =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it].toByte() }
}

/** HTML tables (some banks' ".xls" downloads): rows from <tr>, cells from <td>/<th>. */
internal object HtmlTableReader {
    private val table = Regex("""(?is)<table\b.*?</table>""")
    private val row = Regex("""(?is)<tr\b.*?(?:</tr>|(?=<tr\b)|$)""")
    private val cell = Regex("""(?is)<t[dh]\b[^>]*>(.*?)(?:</t[dh]>|(?=<t[dh]\b)|(?=</tr>)|$)""")
    private val tag = Regex("""(?s)<[^>]*>""")

    fun read(html: String): List<Table> {
        val tables = table.findAll(html).map { it.value }.toList().ifEmpty { listOf(html) }
        return tables.map { t ->
            row.findAll(t).map { r -> cell.findAll(r.value).map { clean(it.groupValues[1]) }.toList() }
                .filter { cells -> cells.any { it.isNotEmpty() } }
                .toList()
        }.filter { it.isNotEmpty() }
    }

    private fun clean(fragment: String): String = decodeEntities(fragment.replace(Regex("""(?i)<br\s*/?>"""), " ").replace(tag, ""))
        .replace(' ', ' ')
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun decodeEntities(text: String): String = text.replace(Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> when (e.lowercase()) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "; "rupee", "inr" -> "₹"
                else -> m.value
            }
        }
    }
}

/** Bounds on what a statement can be, so a damaged or hostile file can't exhaust memory. */
internal object Limits {
    const val MAX_COLUMNS = 256
    const val MAX_ROWS = 100_000
}

/**
 * Spreadsheets store dates as day numbers; only the cell's number format says a number is a date.
 * Date cells are written out as ISO text ("2026-11-05", with a time if there is one), so an
 * amount like 46,327.00 can never be mistaken for a date.
 */
internal object ExcelDates {
    private val builtInDateFormats = (14..22).toSet() + (27..36) + (45..47) + (50..58)
    private val epoch: java.time.LocalDateTime = java.time.LocalDate.of(1899, 12, 30).atStartOfDay()

    fun isDateFormat(id: Int, code: String?): Boolean {
        if (id in builtInDateFormats) return true
        if (code == null) return false
        // Ignore quoted text, escapes and [colour]/[locale] sections, then look for date/time letters.
        val bare = code.replace(Regex(""""[^"]*"|\\.|\[[^\]]*]"""), "").lowercase()
        if (bare.contains("general") || bare.isBlank()) return false
        return bare.any { it == 'd' || it == 'y' } || (bare.contains('m') && bare.contains('h'))
    }

    fun text(serial: Double): String {
        if (serial < 1 || serial > 2_958_465) return excelNumber(serial)
        val millis = Math.round(serial * 86_400_000.0)
        val dt = epoch.plusNanos(millis * 1_000_000)
        return if (dt.toLocalTime() == java.time.LocalTime.MIDNIGHT) dt.toLocalDate().toString()
        else "${dt.toLocalDate()} ${dt.toLocalTime().withNano(0)}"
    }
}

/** Formats a spreadsheet number as text the statement parser understands. */
internal fun excelNumber(value: Double): String {
    if (value.isNaN() || value.isInfinite()) return ""
    val rounded = Math.round(value * 100) / 100.0
    return if (rounded == Math.floor(rounded) && kotlin.math.abs(rounded) < 1e15) rounded.toLong().toString()
    else java.math.BigDecimal.valueOf(rounded).stripTrailingZeros().toPlainString()
}
