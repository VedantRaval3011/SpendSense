package app.spendsense.core.parser.statement

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads legacy Excel .xls files (BIFF8 inside an OLE2 compound file), the format most Indian
 * banks still use for statement downloads. Only what a statement needs is decoded: text,
 * numbers, formula results. Dates arrive as Excel day numbers, which the statement parser
 * converts. Every offset is bounds-checked: a damaged file fails cleanly instead of crashing.
 */
internal object XlsReader {

    fun read(bytes: ByteArray): List<Table> {
        val file = CompoundFile(bytes)
        // A password-protected .xlsx is an OLE2 file holding the encrypted package.
        if (file.hasStream("EncryptedPackage")) throw ProtectedFileException(Protection.PASSWORD)
        val workbook = file.stream("Workbook") ?: file.stream("Book")
            ?: throw IllegalArgumentException("No workbook in this file")
        return Biff8(workbook).sheets()
    }
}

/** Minimal OLE2 / Compound File Binary reader: FAT, mini FAT and directory, enough to open a stream. */
internal class CompoundFile(private val data: ByteArray) {
    private val header = le(data, 0, 512)
    private val sectorSize = 1 shl header.getShort(0x1E).toInt()
    private val miniSectorSize = 1 shl header.getShort(0x20).toInt()
    private val miniCutoff = header.getInt(0x38)
    private val fat: IntArray
    private val directory: List<Entry>

    private data class Entry(val name: String, val type: Int, val start: Int, val size: Long)

    init {
        require(sectorSize == 512 || sectorSize == 4096) { "Unsupported sector size" }
        val fatSectors = mutableListOf<Int>()
        for (i in 0 until 109) {
            val s = header.getInt(0x4C + i * 4)
            if (s >= 0) fatSectors += s
        }
        var difat = header.getInt(0x44)
        var guard = 0
        while (difat >= 0 && guard++ < 10_000) {
            val sector = le(data, offset(difat), sectorSize)
            val perSector = sectorSize / 4 - 1
            for (i in 0 until perSector) sector.getInt(i * 4).takeIf { it >= 0 }?.let { fatSectors += it }
            difat = sector.getInt(perSector * 4)
        }
        val entries = sectorSize / 4
        fat = IntArray(fatSectors.size * entries)
        fatSectors.forEachIndexed { i, s ->
            val sector = le(data, offset(s), sectorSize)
            for (j in 0 until entries) fat[i * entries + j] = sector.getInt(j * 4)
        }
        val dirBytes = chain(header.getInt(0x30), fat, sectorSize) { offset(it) }
        directory = (0 until dirBytes.size / 128).map { i ->
            val e = le(dirBytes, i * 128, 128)
            val nameLength = (e.getShort(64).toInt() and 0xFFFF).coerceIn(0, 64)
            val name = String(dirBytes, i * 128, maxOf(0, nameLength - 2), Charsets.UTF_16LE)
            Entry(name, e.get(66).toInt(), e.getInt(116), e.getInt(120).toLong() and 0xFFFFFFFFL)
        }
    }

    fun hasStream(name: String): Boolean = directory.any { it.type == 2 && it.name.equals(name, ignoreCase = true) }

    fun stream(name: String): ByteArray? {
        val entry = directory.firstOrNull { it.type == 2 && it.name.equals(name, ignoreCase = true) } ?: return null
        val bytes = if (entry.size < miniCutoff) {
            val root = directory.first { it.type == 5 }
            val miniStream = chain(root.start, fat, sectorSize) { offset(it) }
            val miniFat = chain(header.getInt(0x3C), fat, sectorSize) { offset(it) }.let { b ->
                val buf = le(b, 0, b.size)
                IntArray(b.size / 4) { buf.getInt(it * 4) }
            }
            chain(entry.start, miniFat, miniSectorSize, miniStream) { it * miniSectorSize }
        } else {
            chain(entry.start, fat, sectorSize) { offset(it) }
        }
        require(entry.size <= bytes.size) { "Truncated stream" }
        return bytes.copyOf(entry.size.toInt())
    }

    private fun offset(sector: Int) = (sector + 1) * sectorSize

    private fun chain(start: Int, table: IntArray, size: Int, source: ByteArray = data, position: (Int) -> Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start
        var guard = 0
        while (s >= 0 && s < table.size) {
            require(guard++ < table.size) { "Sector loop" }
            val at = position(s)
            require(at >= 0 && at + size <= source.size) { "Sector out of range" }
            out.write(source, at, size)
            s = table[s]
        }
        return out.toByteArray()
    }

    private companion object {
        fun le(bytes: ByteArray, offset: Int, length: Int): ByteBuffer {
            require(offset >= 0 && offset + length <= bytes.size) { "File is truncated" }
            return ByteBuffer.wrap(bytes, offset, length).slice().order(ByteOrder.LITTLE_ENDIAN)
        }
    }
}

/** BIFF8 record reader for the workbook stream. */
internal class Biff8(private val stream: ByteArray) {

    private class Record(val type: Int, val start: Int, val length: Int)

    private val records: List<Record> = buildList {
        var pos = 0
        while (pos + 4 <= stream.size) {
            val type = u16(pos)
            val length = u16(pos + 2)
            if (pos + 4 + length > stream.size) break
            add(Record(type, pos + 4, length))
            pos += 4 + length
        }
    }

    /** Which XF (cell format) indexes show their number as a date. */
    private val dateXfs: Set<Int> by lazy {
        val codes = mutableMapOf<Int, String>()
        val xfFormats = mutableListOf<Int>()
        for (r in records) {
            if (r.type == EOF) break // globals end at the first EOF
            when (r.type) {
                FORMAT -> if (r.length >= 5) codes[u16(r.start)] = shortString(r.start + 2, r.start + r.length)
                XF -> if (r.length >= 4) xfFormats += u16(r.start + 2)
            }
        }
        xfFormats.withIndex().filter { (_, id) -> ExcelDates.isDateFormat(id, codes[id]) }.map { it.index }.toSet()
    }

    private fun number(value: Double, xf: Int): String = if (xf in dateXfs) ExcelDates.text(value) else excelNumber(value)

    fun sheets(): List<Table> {
        // FILEPASS: the workbook is encrypted (password-protected download). Nothing is readable.
        if (records.any { it.type == FILEPASS }) throw ProtectedFileException(Protection.PASSWORD)
        val strings = sharedStrings()
        val sheetOffsets = records.filter { it.type == BOUNDSHEET && it.length >= 6 && stream[it.start + 5].toInt() == 0 }
            .map { i32(it.start) }
        return sheetOffsets.mapNotNull { offset -> records.indexOfFirst { it.start - 4 == offset }.takeIf { it >= 0 } }
            .map { first -> sheet(first, strings) }
    }

    private fun sheet(bofIndex: Int, sst: List<String>): Table {
        val cells = sortedMapOf<Int, MutableMap<Int, String>>()
        fun put(row: Int, col: Int, text: String) {
            // BIFF8 has 256 columns; anything beyond is damage. The row cap bounds memory.
            if (col >= Limits.MAX_COLUMNS || row >= Limits.MAX_ROWS) return
            if (text.isNotBlank()) cells.getOrPut(row) { mutableMapOf() }[col] = text.trim()
        }
        var pendingFormula: Pair<Int, Int>? = null
        for (i in bofIndex + 1 until records.size) {
            val r = records[i]
            val p = r.start
            when (r.type) {
                EOF -> break
                LABELSST -> if (r.length >= 10) put(u16(p), u16(p + 2), sst.getOrElse(i32(p + 6)) { "" })
                NUMBER -> if (r.length >= 14) put(u16(p), u16(p + 2), number(f64(p + 6), u16(p + 4)))
                RK -> if (r.length >= 10) put(u16(p), u16(p + 2), number(rk(i32(p + 6)), u16(p + 4)))
                MULRK -> if (r.length >= 6) {
                    val row = u16(p)
                    val first = u16(p + 2)
                    val count = (r.length - 6) / 6
                    for (k in 0 until count) put(row, first + k, number(rk(i32(p + 4 + k * 6 + 2)), u16(p + 4 + k * 6)))
                }
                LABEL -> if (r.length >= 9) put(u16(p), u16(p + 2), shortString(p + 6, r.start + r.length))
                FORMULA -> if (r.length >= 20) {
                    val row = u16(p)
                    val col = u16(p + 2)
                    val special = u16(p + 12) == 0xFFFF
                    when {
                        !special -> put(row, col, number(f64(p + 6), u16(p + 4)))
                        stream[p + 6].toInt() == 0 -> pendingFormula = row to col // text result follows in STRING
                        stream[p + 6].toInt() == 1 -> put(row, col, if (stream[p + 8].toInt() != 0) "TRUE" else "FALSE")
                    }
                }
                STRING -> pendingFormula?.let { (row, col) ->
                    put(row, col, shortString(p, r.start + r.length))
                    pendingFormula = null
                }
            }
        }
        if (cells.isEmpty()) return emptyList()
        return cells.values.map { row ->
            val width = (row.keys.maxOrNull() ?: -1) + 1
            List(width) { row[it].orEmpty() }
        }.filter { r -> r.any { it.isNotEmpty() } }
    }

    /** The shared string table, which may continue across CONTINUE records mid-string. */
    private fun sharedStrings(): List<String> {
        val index = records.indexOfFirst { it.type == SST }
        if (index < 0) return emptyList()
        val segments = mutableListOf(records[index])
        var next = index + 1
        while (next < records.size && records[next].type == CONTINUE) segments += records[next++]
        val reader = SegmentReader(segments)
        reader.skip(4)
        val unique = reader.int()
        val out = ArrayList<String>(minOf(unique.coerceAtLeast(0), 200_000))
        repeat(unique.coerceAtLeast(0)) {
            if (reader.atEnd()) return out
            out += reader.unicodeString()
        }
        return out
    }

    /** Reads across SST + CONTINUE records; a string's characters resume after a new option byte. */
    private inner class SegmentReader(private val segments: List<Record>) {
        private var seg = 0
        private var pos = segments[0].start
        private fun end() = segments[seg].start + segments[seg].length

        fun atEnd() = seg >= segments.size || (seg == segments.size - 1 && pos >= end())

        private fun ensure() {
            while (seg < segments.size && pos >= end()) {
                seg++
                if (seg < segments.size) pos = segments[seg].start
            }
            require(seg < segments.size) { "String table is truncated" }
        }

        fun byte(): Int { ensure(); return stream[pos++].toInt() and 0xFF }
        fun short(): Int = byte() or (byte() shl 8)
        fun int(): Int = short() or (short() shl 16)
        fun skip(n: Int) { repeat(n) { byte() } }

        fun unicodeString(): String {
            val count = short()
            val flags = byte()
            var wide = flags and 0x01 != 0
            val runs = if (flags and 0x08 != 0) short() else 0
            val ext = if (flags and 0x04 != 0) int() else 0
            val sb = StringBuilder(count)
            var remaining = count
            while (remaining > 0) {
                if (pos >= end()) {
                    // Characters continue in the next record, which starts with its own option byte.
                    seg++
                    require(seg < segments.size) { "String table is truncated" }
                    pos = segments[seg].start
                    wide = stream[pos++].toInt() and 0x01 != 0
                }
                val available = if (wide) (end() - pos) / 2 else end() - pos
                val take = minOf(remaining, available)
                if (take <= 0) { pos = end(); continue }
                if (wide) {
                    for (k in 0 until take) sb.append(((stream[pos + 2 * k].toInt() and 0xFF) or ((stream[pos + 2 * k + 1].toInt() and 0xFF) shl 8)).toChar())
                    pos += take * 2
                } else {
                    for (k in 0 until take) sb.append((stream[pos + k].toInt() and 0xFF).toChar())
                    pos += take
                }
                remaining -= take
            }
            skip(runs * 4 + ext)
            return sb.toString()
        }
    }

    /** XLUnicodeString inside one record (LABEL, STRING). */
    private fun shortString(at: Int, limit: Int): String {
        if (at + 3 > limit) return ""
        val count = u16(at)
        val wide = stream[at + 2].toInt() and 0x01 != 0
        val start = at + 3
        val bytes = if (wide) count * 2 else count
        val end = minOf(limit, start + bytes)
        return if (wide) String(stream, start, (end - start) / 2 * 2, Charsets.UTF_16LE) else String(stream, start, end - start, Charsets.ISO_8859_1)
    }

    private fun rk(value: Int): Double {
        val scaled = value and 0x01 != 0
        val number = if (value and 0x02 != 0) (value shr 2).toDouble()
        else java.lang.Double.longBitsToDouble((value.toLong() and 0xFFFFFFFCL) shl 32)
        return if (scaled) number / 100 else number
    }

    private fun u16(at: Int) = (stream[at].toInt() and 0xFF) or ((stream[at + 1].toInt() and 0xFF) shl 8)
    private fun i32(at: Int) = u16(at) or (u16(at + 2) shl 16)
    private fun f64(at: Int) = ByteBuffer.wrap(stream, at, 8).order(ByteOrder.LITTLE_ENDIAN).double

    private companion object {
        const val EOF = 0x000A
        const val FILEPASS = 0x002F
        const val FORMAT = 0x041E
        const val XF = 0x00E0
        const val BOUNDSHEET = 0x0085
        const val SST = 0x00FC
        const val CONTINUE = 0x003C
        const val LABELSST = 0x00FD
        const val LABEL = 0x0204
        const val NUMBER = 0x0203
        const val RK = 0x027E
        const val MULRK = 0x00BD
        const val FORMULA = 0x0006
        const val STRING = 0x0207
    }
}
