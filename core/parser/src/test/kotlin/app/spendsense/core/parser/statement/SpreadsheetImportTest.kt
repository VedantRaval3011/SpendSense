package app.spendsense.core.parser.statement

import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.Direction
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Excel and disguised statement files. The fixtures were written by independent tools
 * (openpyxl, xlwt, LibreOffice's Excel 97 export; see tools/gen_statement_fixtures.py) with
 * made-up data, so the readers are tested against real file layouts rather than our own writer.
 */
class SpreadsheetImportTest {

    private val parser = StatementParser(ZoneId.of("Asia/Kolkata"))

    private fun bytes(name: String): ByteArray =
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("statements/$name")) { "missing fixture $name" }.use { it.readBytes() }

    private fun read(name: String) = assertIs<StatementReadResult.Read>(parser.readFile(bytes(name)), name)

    @Test
    fun formatsAreRecognisedFromContentNotName() {
        assertEquals(StatementFormat.XLS, SpreadsheetReader.detect(bytes("hdfc.xls")))
        assertEquals(StatementFormat.XLSX, SpreadsheetReader.detect(bytes("hdfc.xlsx")))
        assertEquals(StatementFormat.HTML, SpreadsheetReader.detect(bytes("sbi-html.xls")))
        assertEquals(StatementFormat.CSV, SpreadsheetReader.detect(bytes("tsv-named.xls")))
    }

    /** The HDFC layout saved by LibreOffice as Excel 97 (.xls): real date cells, numbers, title rows. */
    @Test
    fun hdfcXls() = checkHdfc(read("hdfc.xls"))

    @Test
    fun hdfcXlsx() = checkHdfc(read("hdfc.xlsx"))

    private fun checkHdfc(result: StatementReadResult.Read) {
        assertEquals(5, result.rows.size)
        assertEquals(1, result.skippedLines, "Summary footer")
        val first = result.rows[0]
        assertEquals(LocalDate.of(2026, 11, 1), first.date, "Excel date cell")
        assertEquals(24_900, first.amountMinor)
        assertEquals(Direction.DEBIT, first.direction)
        assertEquals(129_950, result.rows[4].amountMinor, "₹1,299.50 keeps its paise")
        assertEquals(Direction.CREDIT, result.rows[2].direction)

        val d = parser.detections(result.rows, 1, null, "hdfc")
        assertEquals(listOf(DetectionKind.PURCHASE, DetectionKind.TRANSFER_OUT, DetectionKind.SALARY, DetectionKind.ATM_WITHDRAWAL, DetectionKind.PURCHASE), d.map { it.kind })
        assertEquals("612345678901", d[0].referenceNumber)
    }

    @Test
    fun xlsAndXlsxGiveTheSameFingerprints() {
        val fromXls = parser.detections(read("hdfc.xls").rows, 1, null, "a").map { it.fingerprint }
        val fromXlsx = parser.detections(read("hdfc.xlsx").rows, 1, null, "b").map { it.fingerprint }
        assertEquals(fromXls, fromXlsx, "Downloading the same statement in the other format adds nothing twice")
    }

    /** 700 distinct narrations with Hindi and ₹: the .xls string table is split across CONTINUE records. */
    @Test
    fun largeXlsWithSplitStringTable() {
        val result = read("large.xls")
        assertEquals(700, result.rows.size)
        result.rows.forEachIndexed { i, row ->
            assertTrue(row.description.contains("MERCHANT NUMBER ${"%04d".format(i)} लेनदेन ₹"), "row $i: ${row.description}")
            assertEquals(Math.round((10 + i * 1.25) * 100), row.amountMinor, "row $i")
        }
        assertEquals(LocalDate.of(2026, 1, 1), result.rows[0].date)
        assertEquals(read("large.xlsx").rows, result.rows)
    }

    /** Small file from xlwt: the workbook lives in the OLE2 mini stream. */
    @Test
    fun smallXlsInMiniStream() {
        val result = read("axis-xlwt.xls")
        assertEquals(3, result.rows.size)
        assertEquals(42_550, result.rows[1].amountMinor)
        assertEquals(Direction.CREDIT, result.rows[2].direction)
        assertEquals(LocalDate.of(2026, 11, 9), result.rows[0].date)
    }

    /** Statement on sheet 2 after a cover page; its first amount and narration are formulas. */
    @Test
    fun statementOnTheSecondSheetWithFormulas() {
        listOf("icici-two-sheets.xls", "icici-two-sheets.xlsx").forEach { name ->
            val result = read(name)
            assertEquals(2, result.rows.size, name)
            assertEquals(LocalDate.of(2026, 11, 4), result.rows[0].date, name)
            assertEquals(64_900, result.rows[0].amountMinor, "$name: numeric formula result =600+49")
            assertEquals("UPI/612345678903/Payment/netflix@icici/ICICI Bank", result.rows[0].description, "$name: text formula result")
            assertEquals(DetectionKind.PURCHASE, parser.detections(result.rows, 1, null, name)[0].kind, name)
        }
    }

    @Test
    fun htmlSavedAsXls() {
        val result = read("sbi-html.xls")
        assertEquals(2, result.rows.size)
        assertEquals(15_000, result.rows[0].amountMinor)
        assertEquals("CREDIT INTEREST & BONUS", result.rows[1].description)
        assertEquals(Direction.CREDIT, result.rows[1].direction)
    }

    @Test
    fun tabSeparatedTextSavedAsXls() {
        val result = read("tsv-named.xls")
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), result.rows.map { it.direction })
    }

    /** Saved through a work-managed app (Intune app protection): only managed apps can decrypt it. */
    @Test
    fun workAppEncryptedFileIsExplainedNotCalledEmpty() {
        assertEquals(StatementFormat.WORK_ENCRYPTED, SpreadsheetReader.detect(bytes("work-app-encrypted.xlsx")))
        assertEquals(StatementReadResult.Protected(Protection.WORK_APP), parser.readFile(bytes("work-app-encrypted.xlsx")))
    }

    @Test
    fun passwordProtectedWorkbook() {
        assertEquals(StatementReadResult.Protected(Protection.PASSWORD), parser.readFile(bytes("password.xlsx")))
    }

    @Test
    fun unknownBinaryIsUnreadableNotEmpty() {
        val junk = ByteArray(3000) { (it * 37 % 256).toByte() }
        assertEquals(StatementReadResult.Unreadable, parser.readFile(junk))
    }

    @Test
    fun damagedFilesFailCleanly() {
        val xls = bytes("hdfc.xls")
        assertEquals(StatementReadResult.Unreadable, parser.readFile(xls.copyOf(700)), "Truncated .xls")
        val zip = bytes("hdfc.xlsx")
        val result = parser.readFile(zip.copyOf(zip.size / 2))
        assertTrue(result is StatementReadResult.Unreadable || result is StatementReadResult.NotAStatement, "Truncated .xlsx: $result")
        assertEquals(StatementReadResult.NotAStatement, parser.readFile(ByteArray(0)))
    }

    /** Corrupted copies of every fixture must end in a result, never a crash or a hang. */
    @Test
    fun corruptedFilesNeverCrashOrHang() {
        val random = java.util.Random(42)
        listOf("hdfc.xls", "axis-xlwt.xls", "large.xls", "hdfc.xlsx", "sbi-html.xls").forEach { name ->
            val original = bytes(name)
            repeat(150) {
                val copy = original.copyOf()
                repeat(1 + random.nextInt(20)) { copy[random.nextInt(copy.size)] = random.nextInt(256).toByte() }
                val started = System.nanoTime()
                parser.readFile(copy) // must return, whatever it returns
                assertTrue(System.nanoTime() - started < 5_000_000_000L, "$name took too long")
            }
        }
    }

    @Test
    fun excelDateFormatsDecideWhatIsADate() {
        assertTrue(ExcelDates.isDateFormat(14, null))
        assertTrue(ExcelDates.isDateFormat(170, "DD/MM/YY"))
        assertTrue(ExcelDates.isDateFormat(171, "[\$-409]d-mmm-yyyy;@"))
        assertTrue(!ExcelDates.isDateFormat(172, "#,##0.00"))
        assertTrue(!ExcelDates.isDateFormat(173, "\"Day\" 0"), "Quoted text doesn't count")
        assertEquals("2026-11-01", ExcelDates.text(46327.0))
        assertEquals("2026-11-01 12:00", ExcelDates.text(46327.5))
        // A plain number in the date range stays a number: 50,000.00 is an amount, not a date in 2036.
        assertEquals(null, StatementParser.parseDate("50000.00"))
        assertEquals(null, StatementParser.parseDate("46327"))
    }
}
