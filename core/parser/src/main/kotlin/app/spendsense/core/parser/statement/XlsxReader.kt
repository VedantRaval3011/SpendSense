package app.spendsense.core.parser.statement

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads .xlsx (Office Open XML): a zip of XML parts. Uses the platform XML parser with DTDs
 * disabled, and caps how much each part may expand to, so a hostile file can't exhaust memory.
 */
internal object XlsxReader {

    private const val MAX_PART_BYTES = 50L * 1024 * 1024
    private const val MAX_PARTS = 2_000

    fun read(bytes: ByteArray): List<Table> {
        val parts = unzip(bytes)
        val shared = parts["xl/sharedStrings.xml"]?.let(::sharedStrings).orEmpty()
        val dateStyles = parts["xl/styles.xml"]?.let { runCatching { dateStyles(it) }.getOrNull() }.orEmpty()
        val sheetNames = parts.keys.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { it.removePrefix("xl/worksheets/sheet").removeSuffix(".xml").toIntOrNull() ?: Int.MAX_VALUE }
        return sheetNames.map { sheet(parts.getValue(it), shared, dateStyles) }
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val wanted = { name: String -> name == "xl/sharedStrings.xml" || name == "xl/styles.xml" || (name.startsWith("xl/worksheets/") && name.endsWith(".xml")) }
        val out = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= MAX_PARTS) { "Too many parts in this file" }
                if (entry.isDirectory || !wanted(entry.name)) continue
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = zip.read(chunk)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_PART_BYTES) { "This file expands to more than a statement could" }
                    buffer.write(chunk, 0, n)
                }
                out[entry.name] = buffer.toByteArray()
            }
        }
        return out
    }

    private fun parse(xml: ByteArray): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isExpandEntityReferences = false
        listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        ).forEach { (feature, value) -> runCatching { factory.setFeature(feature, value) } }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(xml)).documentElement
    }

    private fun sharedStrings(xml: ByteArray): List<String> =
        parse(xml).children("si").map { si -> si.descendants("t").joinToString("") { it.textContent } }

    /** Indexes of cell styles (cellXfs) whose number format is a date. */
    private fun dateStyles(xml: ByteArray): Set<Int> {
        val root = parse(xml)
        val custom = root.descendants("numFmt").associate { it.getAttribute("numFmtId").toIntOrNull() to it.getAttribute("formatCode") }
        val xfs = root.children("cellXfs").firstOrNull()?.children("xf").orEmpty()
        return xfs.withIndex().filter { (_, xf) ->
            val id = xf.getAttribute("numFmtId").toIntOrNull() ?: 0
            ExcelDates.isDateFormat(id, custom[id])
        }.map { it.index }.toSet()
    }

    private fun sheet(xml: ByteArray, shared: List<String>, dateStyles: Set<Int>): Table {
        val root = parse(xml)
        val rows = sortedMapOf<Int, MutableMap<Int, String>>()
        var nextRow = 0
        root.descendants("row").forEach { rowEl ->
            val rowIndex = rowEl.getAttribute("r").toIntOrNull()?.minus(1) ?: nextRow
            nextRow = rowIndex + 1
            val cells = rows.getOrPut(rowIndex) { mutableMapOf() }
            var nextCol = 0
            rowEl.children("c").forEach { c ->
                val col = column(c.getAttribute("r")) ?: nextCol
                nextCol = col + 1
                if (col >= Limits.MAX_COLUMNS || rowIndex >= Limits.MAX_ROWS) return@forEach
                val raw = c.children("v").firstOrNull()?.textContent
                val text = when (c.getAttribute("t")) {
                    "s" -> raw?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> c.descendants("t").joinToString("") { it.textContent }
                    "str", "e" -> raw
                    "b" -> if (raw == "1") "TRUE" else "FALSE"
                    else -> raw?.trim()?.toDoubleOrNull()?.let { n ->
                        if (c.getAttribute("s").toIntOrNull() in dateStyles) ExcelDates.text(n) else excelNumber(n)
                    } ?: raw
                }
                if (!text.isNullOrBlank()) cells[col] = text.trim()
            }
        }
        if (rows.isEmpty()) return emptyList()
        return rows.values.map { cells ->
            val width = (cells.keys.maxOrNull() ?: -1) + 1
            List(width) { cells[it].orEmpty() }
        }.filter { r -> r.any { it.isNotEmpty() } }
    }

    /** "C12" → 2. */
    private fun column(ref: String): Int? {
        val letters = ref.takeWhile(Char::isLetter).uppercase()
        if (letters.isEmpty()) return null
        if (letters.length > 3) return Int.MAX_VALUE
        return letters.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
    }

    private fun Element.children(name: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName.substringAfter(':') == name }

    private fun Element.descendants(name: String): List<Element> {
        val list = getElementsByTagName("*")
        return (0 until list.length).map { list.item(it) }.filter { it.nodeType == Node.ELEMENT_NODE }
            .map { it as Element }.filter { it.tagName.substringAfter(':') == name }
    }
}
