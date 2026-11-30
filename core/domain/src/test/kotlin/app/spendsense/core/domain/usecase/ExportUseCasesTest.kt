package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.Fixtures.FOOD
import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.cash
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportUseCasesTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val food = Category(FOOD, "Food & dining", CategoryKind.EXPENSE, "restaurant", 0xFF000000)
    private val groceries = Subcategory(501, FOOD, "Groceries")

    private fun lines(csv: String) = csv.removePrefix("﻿").split("\r\n").filter { it.isNotEmpty() }

    @Test
    fun headerAndOneRowPerTransactionWithSignedAmounts() {
        val out = txn(TransactionType.EXPENSE, 249, categoryId = FOOD).copy(id = 1, merchantName = "Swiggy", occurredAt = Instant.parse("2026-11-01T07:30:00Z"))
        val inn = txn(TransactionType.INCOME, 50_000).copy(id = 2, occurredAt = Instant.parse("2026-11-02T04:00:00Z"))
        val csv = TransactionCsv.write(listOf(inn, out), mapOf(savings.id to savings), mapOf(FOOD to food), emptyMap(), ist)
        assertTrue(csv.startsWith("﻿"), "BOM so Excel reads UTF-8")
        val rows = lines(csv)
        assertEquals(TransactionCsv.HEADER.joinToString(","), rows[0])
        assertEquals(3, rows.size)
        assertTrue(rows[1].startsWith("2026-11-01 13:00,Expense,Out,249.00,-249.00,INR,${savings.name},,Food & dining,,Swiggy"), rows[1])
        assertTrue(rows[2].contains(",In,50000.00,50000.00,"), "Oldest first; income positive")
    }

    @Test
    fun formulasInTextAreNeutralisedButAmountsStayNumbers() {
        val evil = txn(TransactionType.EXPENSE, 10).copy(id = 3, merchantName = "=HYPERLINK(\"http://x\")", note = "+1 call me", description = "-ok, \"quoted\"")
        val row = lines(TransactionCsv.write(listOf(evil), emptyMap(), emptyMap(), emptyMap(), ist))[1]
        assertTrue(row.contains("\"'=HYPERLINK(\"\"http://x\"\")\""), row)
        assertTrue(row.contains(",'+1 call me,"), row)
        assertTrue(row.contains("\"'-ok, \"\"quoted\"\"\""), row)
        assertTrue(row.contains(",-10.00,"), "Signed amount is not prefixed")
    }

    @Test
    fun splitsBecomeOneRowEach() {
        val split = txn(TransactionType.EXPENSE, 1000, categoryId = FOOD).copy(
            id = 4,
            splits = listOf(TransactionSplit(amount = Money(60_000), categoryId = FOOD, subcategoryId = groceries.id), TransactionSplit(amount = Money(40_000), categoryId = FOOD)),
        )
        val rows = lines(TransactionCsv.write(listOf(split), emptyMap(), mapOf(FOOD to food), mapOf(groceries.id to groceries), ist))
        assertEquals(3, rows.size)
        assertTrue(rows[1].contains(",600.00,-600.00,") && rows[1].contains(",Groceries,"), rows[1])
        assertTrue(rows[2].contains(",400.00,-400.00,"), rows[2])
    }

    @Test
    fun exportByDateLeavesOutRejectedAndMarksPending() = runBlocking<Unit> {
        val transactions = FakeTransactionRepository()
        val accounts = FakeAccountRepository(listOf(savings, cash, card), transactions)
        val categories = FakeCategoryRepository(listOf(food))
        fun at(day: Int) = LocalDate.of(2026, 11, day).atTime(12, 0).atZone(ist).toInstant()
        transactions.insert(txn(TransactionType.EXPENSE, 100).copy(id = 0, occurredAt = at(1)), NewSource(type = SourceType.MANUAL, fingerprint = "m1"))
        transactions.insert(txn(TransactionType.EXPENSE, 200).copy(id = 0, occurredAt = at(15), status = TransactionStatus.PENDING_REVIEW), NewSource(type = SourceType.SMS, fingerprint = "a"))
        transactions.insert(txn(TransactionType.EXPENSE, 300).copy(id = 0, occurredAt = at(16), status = TransactionStatus.REJECTED), NewSource(type = SourceType.SMS, fingerprint = "b"))
        transactions.insert(txn(TransactionType.EXPENSE, 400).copy(id = 0, occurredAt = at(30)), NewSource(type = SourceType.MANUAL, fingerprint = "m2"))
        val export = ExportTransactionsUseCase(transactions, accounts, categories, ist)

        val all = export()
        assertEquals(3, all.count, "Rejected detections are not exported")
        assertTrue(all.csv.contains("Waiting for review"))
        assertEquals(LocalDate.of(2026, 11, 1), all.from)

        val mid = export(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 30))
        assertEquals(2, mid.count, "Both ends inclusive")
        assertFalse(mid.csv.contains(",100.00,"))
    }
}
