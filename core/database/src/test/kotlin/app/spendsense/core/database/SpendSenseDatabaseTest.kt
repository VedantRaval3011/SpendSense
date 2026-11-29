package app.spendsense.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.spendsense.core.database.entity.TransactionEntity
import app.spendsense.core.database.entity.TransactionObservationEntity
import app.spendsense.core.model.CategorySource
import app.spendsense.core.model.DefaultCategories
import app.spendsense.core.model.Direction
import app.spendsense.core.model.PaymentChannel
import app.spendsense.core.model.ReviewReason
import app.spendsense.core.model.ReviewStatus
import app.spendsense.core.model.TransactionSource
import app.spendsense.core.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Schema and query behaviour, on an unencrypted in-memory copy of the same schema. */
@RunWith(RobolectricTestRunner::class)
class SpendSenseDatabaseTest {

    private lateinit var db: SpendSenseDatabase
    private val dao get() = db.transactionDao()

    private val nov1 = 1_793_491_200_000L // 2026-11-01T00:00:00Z
    private val hour = 3_600_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            SpendSenseDatabase::class.java,
        ).applySpendSenseConfig().allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun txn(
        amountMinor: Long,
        type: TransactionType,
        direction: Direction,
        at: Long = nov1 + hour,
        status: ReviewStatus = ReviewStatus.CONFIRMED,
        reasons: Set<ReviewReason> = emptySet(),
        snippet: String? = null,
        reference: String? = null,
    ) = TransactionEntity(
        amountMinor = amountMinor,
        currency = "INR",
        direction = direction,
        type = type,
        channel = PaymentChannel.UPI,
        occurredAt = at,
        accountId = null,
        merchantId = null,
        counterpartyLabel = null,
        categoryId = null,
        categorySource = CategorySource.SYSTEM_DEFAULT,
        referenceNumber = reference,
        note = null,
        reviewStatus = status,
        reviewReasons = reasons,
        confidence = 90,
        primarySource = TransactionSource.SMS,
        reviewSnippet = snippet,
        createdAt = at,
        updatedAt = at,
    )

    private fun observation(fingerprint: String) = TransactionObservationEntity(
        transactionId = 0,
        source = TransactionSource.SMS,
        origin = "AX-HDFCBK",
        observedAt = nov1,
        fingerprint = fingerprint,
        confidence = 90,
        parserVersion = 1,
        importBatchId = null,
    )

    @Test
    fun seedsBuiltInCategoriesOnCreate() = runTest {
        assertEquals(DefaultCategories.all.size, db.categoryDao().observeCount().first())
        assertEquals("Groceries", db.categoryDao().getBySystemKey("groceries")?.name)
    }

    @Test
    fun repeatedFingerprintRollsBackTheWholeInsert() = runTest {
        dao.insertWithObservation(txn(10_000, TransactionType.EXPENSE, Direction.DEBIT), observation("fp-1"))
        assertTrue(dao.observationExists("fp-1"))

        assertFails {
            dao.insertWithObservation(txn(10_000, TransactionType.EXPENSE, Direction.DEBIT), observation("fp-1"))
        }
        assertEquals(1, dao.count(), "no orphan transaction may be left behind")
    }

    @Test
    fun dedupCandidatesMatchAmountDirectionAndWindow() = runTest {
        dao.insert(txn(50_000, TransactionType.EXPENSE, Direction.DEBIT, at = nov1 + hour))
        dao.insert(txn(50_000, TransactionType.EXPENSE, Direction.DEBIT, at = nov1 + 30 * hour))
        dao.insert(txn(50_000, TransactionType.REFUND, Direction.CREDIT, at = nov1 + hour))
        dao.insert(txn(49_999, TransactionType.EXPENSE, Direction.DEBIT, at = nov1 + hour))
        dao.insert(
            txn(50_000, TransactionType.EXPENSE, Direction.DEBIT, at = nov1 + 2 * hour, status = ReviewStatus.REJECTED),
        )

        val candidates = dao.findDedupCandidates(50_000, "INR", Direction.DEBIT.name, nov1, nov1 + 24 * hour)

        assertEquals(2, candidates.size)
        assertTrue(candidates.any { it.reviewStatus == ReviewStatus.REJECTED }, "rejected rows still block re-imports")
    }

    @Test
    fun spendingCountsExpensesMinusRefundsOnly() = runTest {
        dao.insert(txn(50_000, TransactionType.EXPENSE, Direction.DEBIT))
        dao.insert(txn(20_000, TransactionType.REFUND, Direction.CREDIT))
        dao.insert(txn(100_000, TransactionType.INCOME, Direction.CREDIT))
        dao.insert(txn(30_000, TransactionType.TRANSFER, Direction.DEBIT))
        dao.insert(txn(40_000, TransactionType.SELF_TRANSFER, Direction.DEBIT))
        dao.insert(txn(10_000, TransactionType.CASH_WITHDRAWAL, Direction.DEBIT))
        dao.insert(
            txn(99_900, TransactionType.EXPENSE, Direction.DEBIT, status = ReviewStatus.NEEDS_REVIEW, reasons = setOf(ReviewReason.LOW_CONFIDENCE)),
        )

        val end = nov1 + 30 * 24 * hour
        assertEquals(30_000L, dao.observeNetSpending("INR", nov1, end).first())
        assertEquals(100_000L, dao.observeIncome("INR", nov1, end).first())
    }

    @Test
    fun resolvingAReviewClearsSnippetAndReasons() = runTest {
        val id = dao.insert(
            txn(
                12_300,
                TransactionType.UNKNOWN,
                Direction.DEBIT,
                status = ReviewStatus.NEEDS_REVIEW,
                reasons = setOf(ReviewReason.UNKNOWN_TYPE),
                snippet = "Rs 123.00 debited from a/c XX**** to ****",
            ),
        )
        assertEquals(1, dao.observeReviewCount().first())

        dao.resolveReview(id, ReviewStatus.REJECTED.name, nowMillis = nov1 + 5 * hour)

        val resolved = dao.getById(id)!!
        assertEquals(ReviewStatus.REJECTED, resolved.reviewStatus)
        assertNull(resolved.reviewSnippet)
        assertTrue(resolved.reviewReasons.isEmpty())
        assertEquals(0, dao.observeReviewCount().first())
        assertFalse(dao.observeRecent(10).first().any { it.id == id }, "rejected rows are hidden from lists")
    }

    @Test
    fun deletingATransactionDeletesItsObservations() = runTest {
        val id = dao.insertWithObservation(txn(5_000, TransactionType.EXPENSE, Direction.DEBIT), observation("fp-2"))
        dao.delete(id)
        assertFalse(dao.observationExists("fp-2"))
    }

    @Test
    fun categoryChangeIsRecordedWithItsSource() = runTest {
        val id = dao.insert(txn(5_000, TransactionType.EXPENSE, Direction.DEBIT))
        val groceries = db.categoryDao().getBySystemKey("groceries")!!
        dao.updateCategory(id, groceries.id, CategorySource.USER.name, nowMillis = nov1 + hour)

        val updated = dao.getById(id)!!
        assertEquals(groceries.id, updated.categoryId)
        assertEquals(CategorySource.USER, updated.categorySource)
    }
}
