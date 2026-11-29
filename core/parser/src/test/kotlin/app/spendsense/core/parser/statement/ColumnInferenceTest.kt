package app.spendsense.core.parser.statement

import app.spendsense.core.domain.model.Direction
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Layouts the header-name rules alone could not read: renamed, reordered, extra or missing
 * columns, no header, no sign on amounts. The running balance is what proves a reading right.
 */
class ColumnInferenceTest {

    private val parser = StatementParser(ZoneId.of("Asia/Kolkata"))

    private fun read(csv: String) = assertIs<StatementReadResult.Read>(parser.read(csv.trimIndent()))

    private fun StatementReadResult.Read.directions() = rows.map { it.direction }
    private fun StatementReadResult.Read.amounts() = rows.map { it.amountMinor }

    @Test
    fun columnNamesNobodyPlannedFor() {
        val r = read(
            """
            When,What happened,Out (₹),In (₹),Running total
            01/11/2026,Swiggy order,249.00,,9751.00
            02/11/2026,Salary for October,,50000.00,59751.00
            03/11/2026,Electricity bill,1840.50,,57910.50
            """,
        )
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.directions())
        assertEquals("Salary for October", r.rows[1].description)
        assertTrue(r.report.balanceVerified, "Balance confirms the reading")
        assertEquals(2, r.report.balanceMatches)
        assertTrue(r.report.warnings.isEmpty(), r.report.warnings.toString())
    }

    @Test
    fun noHeaderRowAtAll() {
        val r = read(
            """
            01-11-2026,UPI/SWIGGY/612345678901,249.00,,9751.00
            02-11-2026,NEFT SALARY ACME,,50000.00,59751.00
            03-11-2026,UPI/RAMESH KUMAR/612345678902,500.00,,59251.00
            """,
        )
        assertEquals(3, r.rows.size)
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.directions())
        assertEquals("NEFT SALARY ACME", r.rows[1].description)
        assertEquals(2, r.mapping.debit)
        assertEquals(4, r.mapping.balance)
        assertEquals("", r.layoutSignature, "No header, nothing to remember it by")
        assertEquals("Column C", r.columns[2].label)
    }

    @Test
    fun reorderedColumnsWithExtrasAndSerialNumbers() {
        val r = read(
            """
            Sr,Branch,Balance,Deposits,Withdrawals,Particulars,Txn Date,Category,Value Date
            1,0123,9751.00,,249.00,UPI-ZOMATO-zomato@hdfcbank,01/11/2026,Food,02/11/2026
            2,0123,59751.00,50000.00,,SALARY NOV ACME,02/11/2026,Income,02/11/2026
            3,0123,59251.00,,500.00,UPI-RAMESH-9812345678@ybl,03/11/2026,Transfer,04/11/2026
            """,
        )
        assertEquals(6, r.mapping.date, "Transaction date, not value date")
        assertEquals(4, r.mapping.debit)
        assertEquals(3, r.mapping.credit)
        assertEquals(2, r.mapping.balance)
        assertEquals(5, r.mapping.description)
        assertEquals(LocalDate.of(2026, 11, 1), r.rows[0].date)
        assertTrue(r.report.balanceVerified)
    }

    @Test
    fun columnsNamedOppositeToTheirContentAreCaughtByTheBalance() {
        // Vague names; the balance shows the first column is money in.
        val r = read(
            """
            Date,Details,Amount 1,Amount 2,Balance
            01/11/2026,Opening transfer,10000.00,,10000.00
            02/11/2026,Groceries,,1500.00,8500.00
            03/11/2026,Refund,200.00,,8700.00
            """,
        )
        assertEquals(listOf(Direction.CREDIT, Direction.DEBIT, Direction.CREDIT), r.directions())
        assertEquals(2, r.mapping.credit)
        assertEquals(3, r.mapping.debit)
    }

    @Test
    fun oneAmountColumnWithNoSignDirectionFromTheBalance() {
        val r = read(
            """
            Date,Narration,Amount,Balance
            01/11/2026,Opening deposit,10000.00,10000.00
            02/11/2026,Groceries,1500.00,8500.00
            03/11/2026,Refund from store,200.00,8700.00
            04/11/2026,Rent,8000.00,700.00
            """,
        )
        assertTrue(r.mapping.directionFromBalance)
        // The first line has no balance before it, so it can't be decided and is reported, not guessed.
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.directions())
        assertEquals(listOf(150_000L, 20_000L, 800_000L), r.amounts())
        assertEquals(1, r.skippedLines)
        assertTrue(r.report.warnings.any { "left out" in it })
    }

    @Test
    fun newestFirstStatements() {
        val r = read(
            """
            Date,Narration,Amount,Balance
            04/11/2026,Rent,8000.00,700.00
            03/11/2026,Refund from store,200.00,8700.00
            02/11/2026,Groceries,1500.00,8500.00
            01/11/2026,Opening deposit,10000.00,10000.00
            """,
        )
        assertTrue(r.mapping.newestFirst)
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.directions())
    }

    @Test
    fun drCrWrittenInsideTheAmount() {
        val r = read(
            """
            Date,Remarks,Amount
            01/11/2026,ATM withdrawal,2000.00 Dr
            02/11/2026,Interest,42.10 Cr
            """,
        )
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), r.directions())
        assertEquals(listOf(200_000L, 4_210L), r.amounts())
    }

    @Test
    fun separateTypeColumnWithWords() {
        val r = read(
            """
            Posting Date,Info,Txn Amount,Type,Closing
            01/11/2026,Coffee,180.00,Debit,9820.00
            02/11/2026,Cashback,20.00,Credit,9840.00
            03/11/2026,Lunch,240.00,Debit,9600.00
            """,
        )
        assertEquals(3, r.mapping.drCr)
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.directions())
        assertTrue(r.report.balanceVerified)
    }

    @Test
    fun monthFirstDatesAreRecognisedByVoting() {
        val r = read(
            """
            Date,Description,Debit,Credit,Balance
            11/25/2026,Coffee,180.00,,9820.00
            11/03/2026,Book,500.00,,9320.00
            """,
        )
        assertEquals(DateOrder.MONTH_FIRST, r.mapping.dateOrder)
        assertEquals(LocalDate.of(2026, 11, 3), r.rows[1].date, "Read as 3 November, not 11 March")
    }

    @Test
    fun wrappedNarrationIsJoinedButTrailingNotesAreNot() {
        val r = read(
            """
            Date,Narration,Withdrawal,Deposit,Balance
            01/11/2026,UPI/612345678901/PAYMENT TO,249.00,,9751.00
            ,SWIGGY BANGALORE,,,
            02/11/2026,NEFT CR SALARY,,50000.00,59751.00
            ,Opening Balance: 10000.00 Closing Balance: 59751.00,,,
            """,
        )
        assertEquals("UPI/612345678901/PAYMENT TO SWIGGY BANGALORE", r.rows[0].description)
        assertEquals("NEFT CR SALARY", r.rows[1].description)
    }

    @Test
    fun twoLineHeader() {
        val r = read(
            """
            ,,Amount,,
            Date,Particulars,Debit,Credit,Balance
            01/11/2026,Groceries,1500.00,,8500.00
            02/11/2026,Refund,,200.00,8700.00
            """,
        )
        assertEquals("Amount Debit", r.headers[2])
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT), r.directions())
    }

    @Test
    fun withoutABalanceNarrationWordsDecideAndTheUserIsAskedToCheck() {
        val r = read(
            """
            Date,Narration,A,B
            01/11/2026,POS AMAZON,1299.00,
            02/11/2026,SALARY NOV,,50000.00
            03/11/2026,ATM NWD,2000.00,
            """,
        )
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.directions())
        assertFalse(r.report.balanceVerified)
    }

    @Test
    fun anAmountThatCannotBeDirectedIsNotGuessed() {
        val result = parser.read(
            """
            Date,Narration,Amount
            01/11/2026,Something,100.00
            02/11/2026,Something else,200.00
            """.trimIndent(),
        )
        val needs = assertIs<StatementReadResult.NeedsMapping>(result, "No sign, no Dr/Cr, no balance: the user must map it")
        assertEquals(listOf("Date", "Narration", "Amount"), needs.columns.map { it.label })
        assertTrue(needs.warnings.isNotEmpty())
    }

    @Test
    fun aRememberedLayoutIsReusedForTheSameColumns() {
        val csv = """
            Date,Narration,Amount,Flag
            01/11/2026,Coffee,180.00,X
            02/11/2026,Cashback,20.00,Y
        """.trimIndent()
        // X/Y means nothing to the reader; the user said X is money out once, and it was remembered.
        assertIs<StatementReadResult.NeedsMapping>(parser.read(csv))
        val table = CsvReader.read(csv)
        val signature = StatementParser.layoutSignature(table[0])
        val userMapping = ColumnMapping(date = 0, description = 1, amount = 2, drCr = null)
        val first = assertIs<StatementReadResult.Read>(parser.read(table, mapping = userMapping))
        assertEquals(signature, first.layoutSignature)

        val again = assertIs<StatementReadResult.Read>(parser.read(table, remembered = { if (it == signature) userMapping else null }))
        assertTrue(again.report.remembered)
        assertEquals(userMapping, again.mapping)
    }

    @Test
    fun theUserCanCorrectTheMapping() {
        val r = read(
            """
            Date,Narration,Withdrawal,Deposit
            01/11/2026,Coffee,180.00,
            02/11/2026,Cashback,,20.00
            """,
        )
        val swapped = r.mapping.copy(debit = r.mapping.credit, credit = r.mapping.debit)
        val corrected = assertIs<StatementReadResult.Read>(parser.read(r.table, mapping = swapped))
        assertEquals(listOf(Direction.CREDIT, Direction.DEBIT), corrected.directions())
    }

    @Test
    fun mappingRoundTripsAsText() {
        val m = ColumnMapping(date = 3, description = 1, amount = 4, drCr = 5, reference = null, balance = 6, dateOrder = DateOrder.MONTH_FIRST, newestFirst = true)
        assertEquals(m, ColumnMapping.decode(m.encode()))
        assertNull(ColumnMapping.decode("garbage"))
        assertNotNull(ColumnMapping.decode(ColumnMapping(0, null, debit = 1, credit = 2).encode()))
    }

    @Test
    fun amountFormats() {
        fun a(t: String) = Cells.amount(t)
        assertEquals(12_345_678L, a("1,23,456.78")!!.minor)
        assertTrue(a("(123.45)")!!.negative)
        assertTrue(a("-500")!!.negative)
        assertTrue(a("500-")!!.negative)
        assertEquals(Cells.Marker.DR, a("123.45 Dr")!!.marker)
        assertEquals(Cells.Marker.CR, a("123.45CR")!!.marker)
        assertEquals(24_900L, a("INR 249")!!.minor)
        assertEquals(5_000L, a("Rs.50")!!.minor)
        assertEquals(184_000L, a("1840,00")!!.minor, "Decimal comma")
        assertEquals(12_346L, a("123.456")!!.minor, "Rounded to paise")
        assertNull(a("-"))
        assertNull(a("Opening balance"))
        assertNull(a("12/11/2026"))
    }
}

class MappingChoicesTest {
    private val parser = StatementParser(ZoneId.of("Asia/Kolkata"))

    private val table = CsvReader.read(
        """
        Date,Narration,Amount,Balance
        04/11/2026,Rent,8000.00,700.00
        03/11/2026,Refund from store,200.00,8700.00
        02/11/2026,Groceries,1500.00,8500.00
        01/11/2026,Opening deposit,10000.00,10000.00
        """.trimIndent(),
    )

    @Test
    fun unsignedAmountWithBalanceWorksOutTheOrder() {
        val m = parser.mappingFromChoices(table, mapOf(ColumnRole.DATE to 0, ColumnRole.DESCRIPTION to 1, ColumnRole.AMOUNT to 2, ColumnRole.BALANCE to 3))!!
        assertTrue(m.directionFromBalance)
        assertTrue(m.newestFirst)
        val r = assertIs<StatementReadResult.Read>(parser.read(table, mapping = m))
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), r.rows.map { it.direction })
    }

    @Test
    fun unsignedAmountWithoutBalanceOrDrCrIsRefused() {
        assertNull(parser.mappingFromChoices(table, mapOf(ColumnRole.DATE to 0, ColumnRole.AMOUNT to 2)))
        assertNull(parser.mappingFromChoices(table, mapOf(ColumnRole.DESCRIPTION to 1, ColumnRole.AMOUNT to 2)), "A date column is required")
        assertNull(parser.mappingFromChoices(table, mapOf(ColumnRole.DATE to 0)), "Only a date so far: not enough, and no crash")
    }

    @Test
    fun separateMoneyColumnsTakePriorityOverAnAmount() {
        val m = parser.mappingFromChoices(table, mapOf(ColumnRole.DATE to 0, ColumnRole.MONEY_OUT to 2, ColumnRole.AMOUNT to 3))!!
        assertEquals(2, m.debit)
        assertNull(m.amount)
    }
}
