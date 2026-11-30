package app.spendsense.core.parser.statement

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.usecase.ImportDetectionsUseCase
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.parser.ParseResult
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.parser.SmsParser
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeImportRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Statement lines through the real pipeline: duplicates, re-imports and SMS overlap. */
class ImportFlowTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ist)
    private val hdfc = Account(1, "HDFC Savings", AccountType.SAVINGS, institution = "HDFC Bank", lastFourDigits = "1234")
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(hdfc), transactions)
    private val reviews = FakeReviewRepository(transactions)
    private val imports = FakeImportRepository()
    private val process = ProcessDetectionUseCase(transactions, accounts, FakeCategoryRepository(), FakeMerchantRepository(), reviews, clock, ist, FakeUserPreferencesRepository())
    private val importUseCase = ImportDetectionsUseCase(process, imports, clock)
    private val parser = StatementParser(ist)

    private val csv = """
        Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
        20/11/26,UPI-ZOMATO-zomato@hdfcbank-HDFC0000001-612398765430-PAYMENT,0000612398765430,20/11/26,300.00,,9700.00
        21/11/26,UPI-RAMESH KUMAR-9812345678@YBL-YESB0YBLUPI-612398765432-SENT,0000612398765432,21/11/26,500.00,,9200.00
        22/11/26,Opening balance adjustment,,,,,
    """.trimIndent()

    private suspend fun import(name: String) = importUseCase(
        source = SourceType.CSV_IMPORT,
        label = name,
        skippedLines = (parser.read(csv) as StatementReadResult.Read).skippedLines,
        detectionsFor = { id -> parser.detections((parser.read(csv) as StatementReadResult.Read).rows, hdfc.id, id, name) },
    )

    @Test
    fun importAddsConfidentLinesAndQueuesTheRest() = runBlocking<Unit> {
        val summary = import("nov.csv")
        assertEquals(1, summary.added, "Zomato is a known merchant")
        assertEquals(1, summary.needsReview, "A payment to a person waits for the user")
        assertEquals(1, summary.skipped)
        val history = imports.items.value.values.single()
        assertEquals(3, history.rowCount)
        assertEquals(1, history.addedCount)
        assertEquals(1, history.reviewCount)
        assertEquals(transactions.items.value.values.map { hdfc.id }, transactions.items.value.values.map { it.accountId })
    }

    @Test
    fun importingTheSameStatementAgainAddsNothing() = runBlocking<Unit> {
        import("nov.csv")
        val again = import("nov (1).csv")
        assertEquals(0, again.added)
        assertEquals(0, again.needsReview)
        assertEquals(2, again.alreadyRecorded)
        assertEquals(2, transactions.items.value.size)
    }

    @Test
    fun aLineAlreadySeenAsAnSmsIsMergedNotDoubled() = runBlocking<Unit> {
        val sms = SmsParser(ist).parse(
            SmsMessage(
                "AX-HDFCBK",
                "Sent Rs.500.00 From HDFC Bank A/C *1234 To RAMESH KUMAR On 21/11/26 Ref 612398765432 Not You? Call 18000000000",
                Instant.parse("2026-11-21T08:15:00Z"),
            ),
        )
        process(assertIs<ParseResult.Parsed>(sms).detection)
        assertEquals(1, transactions.items.value.size)

        val summary = import("nov.csv")
        assertEquals(1, summary.alreadyRecorded, "Same amount, day, account and reference as the SMS")
        assertEquals(2, transactions.items.value.size)
        val ramesh = transactions.items.value.values.single { it.amount.minorUnits == 50_000L }
        assertEquals(setOf(SourceType.SMS, SourceType.CSV_IMPORT), transactions.sources[ramesh.id]!!.map { it.type }.toSet())
    }
}
