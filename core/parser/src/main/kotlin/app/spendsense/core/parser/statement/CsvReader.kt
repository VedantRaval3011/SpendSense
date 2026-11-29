package app.spendsense.core.parser.statement

/**
 * A small RFC 4180 reader: quoted fields, doubled quotes, line breaks inside quotes, and the
 * delimiter (comma, semicolon or tab) guessed from the file. Banks' "CSV" exports vary a lot,
 * so it is forgiving rather than strict.
 */
object CsvReader {

    fun read(text: String): List<List<String>> {
        val clean = text.removePrefix("﻿")
        val delimiter = guessDelimiter(clean)
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        fun endField() { row.add(field.toString().trim()); field.setLength(0) }
        fun endRow() {
            endField()
            if (row.any { it.isNotEmpty() }) rows.add(row.toList())
            row.clear()
        }
        while (i < clean.length) {
            val c = clean[i]
            when {
                inQuotes && c == '"' && i + 1 < clean.length && clean[i + 1] == '"' -> { field.append('"'); i++ }
                c == '"' && (inQuotes || field.isBlank()) -> inQuotes = !inQuotes
                !inQuotes && c == delimiter -> endField()
                !inQuotes && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < clean.length && clean[i + 1] == '\n') i++
                    endRow()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /** The candidate that splits the first lines most often outside quotes. */
    private fun guessDelimiter(text: String): Char {
        val sample = text.lineSequence().take(40).joinToString("\n")
        return listOf(',', ';', '\t', '|').maxBy { d ->
            var count = 0
            var quoted = false
            sample.forEach { if (it == '"') quoted = !quoted else if (!quoted && it == d) count++ }
            count
        }
    }
}
