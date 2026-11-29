package app.spendsense.core.parser.statement

import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.SourceType
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Statement layouts as each bank exports them. All names, numbers and amounts are made up. */
class StatementParserTest {

    private val parser = StatementParser(ZoneId.of("Asia/Kolkata"))

    private fun read(csv: String) = assertIs<StatementReadResult.Read>(parser.read(csv.trimIndent()))

    private val hdfc = """
        HDFC BANK Ltd.,,,,,,
        Statement of account,,,,,,
        Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
        01/11/26,UPI-SWIGGY-SWIGGY@ICICI-ICIC0DC0099-612345678901-PAYMENT,0000612345678901,01/11/26,249.00,,"50,000.00"
        02/11/26,UPI-RAMESH KUMAR-9812345678@YBL-YESB0YBLUPI-612345678902-SENT,0000612345678902,02/11/26,500.00,,"49,500.00"
        03/11/26,"NEFT CR-ACME0000001-ACME TECHNOLOGIES PVT LTD-SALARY NOV",N307260001234,03/11/26,,"85,000.00","1,34,500.00"
        04/11/26,NWD-412345XXXXXX1234-S1AW0123-MUMBAI,000000412345,04/11/26,"2,000.00",,"1,32,500.00"
        ,,,,,,
        STATEMENT SUMMARY :-,,,,,,
    """

    @Test
    fun hdfcLayoutWithTitleRowsAndFooter() {
        val result = read(hdfc)
        assertEquals(4, result.rows.size)
        assertEquals(1, result.skippedLines, "The summary line is skipped, the blank line ignored")

        val swiggy = result.rows[0]
        assertEquals(LocalDate.of(2026, 11, 1), swiggy.date)
        assertEquals(24_900, swiggy.amountMinor)
        assertEquals(Direction.DEBIT, swiggy.direction)

        val salary = result.rows[2]
        assertEquals(Direction.CREDIT, salary.direction)
        assertEquals(8_500_000, salary.amountMinor)
    }

    @Test
    fun hdfcLinesBecomeTheRightKinds() {
        val d = parser.detections(read(hdfc).rows, accountId = 7, importId = 3, label = "hdfc.csv")
        assertEquals(DetectionKind.PURCHASE, d[0].kind)
        assertEquals("SWIGGY", d[0].counterparty)
        assertEquals(PaymentMethod.UPI, d[0].paymentMethod)
        assertEquals(DetectionKind.TRANSFER_OUT, d[1].kind)
        assertEquals("RAMESH KUMAR", d[1].counterparty)
        assertTrue(d[1].confidence.value < 85, "Person or shop? Review")
        assertEquals(DetectionKind.SALARY, d[2].kind)
        assertEquals(DetectionKind.ATM_WITHDRAWAL, d[3].kind)

        d.forEach {
            assertEquals(SourceType.CSV_IMPORT, it.source)
            assertEquals(7L, it.accountId)
            assertEquals(3L, it.importId)
            assertTrue(it.dateOnly)
            assertTrue(!it.description!!.contains("612345678901"), "Long numbers are masked in the stored narration")
        }
    }

    @Test
    fun iciciLayoutUsesTransactionDateNotValueDate() {
        val result = read(
            """
            S No.,Value Date,Transaction Date,Cheque Number,Transaction Remarks,Withdrawal Amount (INR ),Deposit Amount (INR ),Balance (INR )
            1,05/11/2026,04/11/2026,-,UPI/612345678903/Payment/netflix@icici/ICICI Bank,649.00,0.00,"12,000.00"
            2,06/11/2026,06/11/2026,-,UPI/612345678904/Refund/flipkart@axis/Axis Bank,0.00,349.00,"12,349.00"
            """,
        )
        assertEquals(LocalDate.of(2026, 11, 4), result.rows[0].date)
        val d = parser.detections(result.rows, 1, null, "icici.csv")
        assertEquals(DetectionKind.PURCHASE, d[0].kind)
        assertEquals(DetectionKind.REFUND, d[1].kind)
        assertEquals("612345678903", d[0].referenceNumber)
    }

    @Test
    fun sbiLayout() {
        val result = read(
            """
            Account Name : MR TEST USER
            Txn Date,Value Date,Description,Ref No./Cheque No.,Debit,Credit,Balance
            7 Nov 2026,7 Nov 2026,TO TRANSFER-UPI/DR/612345678905/ANITA SHARMA/SBIN/anita@oksbi/UPI,TRANSFER TO 4897691162098,150.00,,9850.00
            8 Nov 2026,8 Nov 2026,CREDIT INTEREST,,,42.00,9892.00
            """,
        )
        val d = parser.detections(result.rows, 1, null, "sbi.csv")
        assertEquals(LocalDate.of(2026, 11, 7), result.rows[0].date)
        assertEquals("ANITA SHARMA", d[0].counterparty)
        assertEquals(DetectionKind.TRANSFER_OUT, d[0].kind)
        assertEquals(DetectionKind.INCOME, d[1].kind)
    }

    @Test
    fun axisLayoutWithShortHeaders() {
        val result = read(
            """
            Tran Date,CHQNO,PARTICULARS,DR,CR,BAL,SOL
            09-11-2026,,POS/AMAZON PAY INDIA/BANGALORE/612345678906,"1,299.00",,8593.00,1234
            """,
        )
        val d = parser.detections(result.rows, 1, null, "axis.csv").single()
        assertEquals(129_900, d.amount.minorUnits)
        assertEquals(DetectionKind.PURCHASE, d.kind)
        assertEquals(PaymentMethod.DEBIT_CARD, d.paymentMethod)
    }

    @Test
    fun singleAmountWithDrCrColumn() {
        val result = read(
            """
            Sl. No.,Transaction Date,Value Date,Description,Chq / Ref No.,Amount,Dr / Cr,Balance
            1,10-Nov-2026,10-Nov-2026,UPI/ZOMATO/612345678907,UPI-612345678907,425.50,DR,5000.00
            2,11-Nov-2026,11-Nov-2026,IMPS/RAHUL/612345678908,IMPS-612345678908,"1,000.00",CR,6000.00
            """,
        )
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), result.rows.map { it.direction })
        assertEquals(42_550, result.rows[0].amountMinor)
        val d = parser.detections(result.rows, 1, null, "kotak.csv")
        assertEquals(DetectionKind.PURCHASE, d[0].kind)
        assertEquals(DetectionKind.TRANSFER_IN, d[1].kind)
    }

    @Test
    fun signedAmountColumn() {
        val result = read(
            """
            Date;Description;Amount
            2026-11-12;Electricity bill;-1840,00
            2026-11-13;Cash deposit;5000
            """.replace("-1840,00", "-1840.00"),
        )
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), result.rows.map { it.direction })
        assertEquals(184_000, result.rows[0].amountMinor)
    }

    @Test
    fun identicalLinesOnOneDayAreBothKeptAndReimportsMatch() {
        val csv = """
            Date,Narration,Withdrawal Amt.,Deposit Amt.
            14/11/26,UPI-CHAI POINT-chaipoint@ybl,20.00,
            14/11/26,UPI-CHAI POINT-chaipoint@ybl,20.00,
        """
        val first = parser.detections(read(csv).rows, 1, null, "a.csv")
        assertNotEquals(first[0].fingerprint, first[1].fingerprint)
        val again = parser.detections(read(csv).rows, 1, null, "b.csv")
        assertEquals(first.map { it.fingerprint }, again.map { it.fingerprint }, "Same file, same fingerprints, whatever its name")
        val otherAccount = parser.detections(read(csv).rows, 2, null, "a.csv")
        assertNotEquals(first[0].fingerprint, otherAccount[0].fingerprint)
    }

    @Test
    fun notAStatement() {
        assertEquals(StatementReadResult.NotAStatement, parser.read("name,phone\nRavi,98123"))
        assertEquals(StatementReadResult.NotAStatement, parser.read(""))
    }

    @Test
    fun quotedFieldsWithCommasAndNewlines() {
        val rows = CsvReader.read("a,\"b, c\",\"line1\nline2\",\"say \"\"hi\"\"\"\r\n1,2,3,4\n")
        assertEquals(listOf(listOf("a", "b, c", "line1\nline2", "say \"hi\""), listOf("1", "2", "3", "4")), rows)
    }

    @Test
    fun datesInEveryCommonFormat() {
        val expected = LocalDate.of(2026, 11, 5)
        listOf("05/11/2026", "5/11/26", "05-11-2026", "05.11.2026", "2026-11-05", "05-Nov-2026", "05-NOV-26", "5 Nov 2026", "05/11/2026 14:05")
            .forEach { assertEquals(expected, StatementParser.parseDate(it), it) }
        assertNull(StatementParser.parseDate("Opening balance"))
    }
}
