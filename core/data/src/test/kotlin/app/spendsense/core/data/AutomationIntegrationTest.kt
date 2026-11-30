package app.spendsense.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.spendsense.core.data.repository.RoomAccountRepository
import app.spendsense.core.data.repository.RoomCategoryRepository
import app.spendsense.core.data.repository.RoomMerchantRepository
import app.spendsense.core.data.repository.RoomReviewRepository
import app.spendsense.core.data.repository.RoomTransactionRepository
import app.spendsense.core.database.SpendSenseDatabase
import app.spendsense.core.database.applySpendSenseConfig
import app.spendsense.core.testing.FakeUserPreferencesRepository
import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.usecase.LearnFromUserCategoryUseCase
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.domain.usecase.ProcessOutcome
import app.spendsense.core.domain.usecase.SaveTransactionUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The automation pipeline on the real (in-memory, unencrypted) database. */
@RunWith(RobolectricTestRunner::class)
class AutomationIntegrationTest {

    private lateinit var db: SpendSenseDatabase
    private val ist = ZoneId.of("Asia/Kolkata")
    private val t0 = Instant.parse("2026-11-20T06:00:00Z")
    private val clock = Clock.fixed(t0, ist)
    private lateinit var accounts: RoomAccountRepository
    private lateinit var categories: RoomCategoryRepository
    private lateinit var transactions: RoomTransactionRepository
    private lateinit var merchants: RoomMerchantRepository
    private lateinit var reviews: RoomReviewRepository
    private lateinit var process: ProcessDetectionUseCase
    private var bankId = 0L
    private var sbiId = 0L

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), SpendSenseDatabase::class.java)
            .applySpendSenseConfig().allowMainThreadQueries().build()
        accounts = RoomAccountRepository(db.accountDao(), clock)
        categories = RoomCategoryRepository(db.categoryDao())
        transactions = RoomTransactionRepository(db.transactionDao(), clock)
        merchants = RoomMerchantRepository(db.merchantDao(), clock)
        reviews = RoomReviewRepository(db.reviewDao(), clock)
        process = ProcessDetectionUseCase(transactions, accounts, categories, merchants, reviews, clock, ist, FakeUserPreferencesRepository())
        bankId = accounts.insert(Account(0, "HDFC Savings", AccountType.SAVINGS, institution = "HDFC Bank", lastFourDigits = "1234"))
        sbiId = accounts.insert(Account(0, "SBI Savings", AccountType.SAVINGS, institution = "SBI", lastFourDigits = "5555"))
    }

    @After
    fun tearDown() = db.close()

    private fun detection(kind: DetectionKind, rupees: Long, source: SourceType = SourceType.SMS, at: Instant = t0, last4: String = "1234", counterparty: String? = null, fp: String) =
        Detection(
            source = source, fingerprint = fp, occurredAt = at, amount = Money(rupees * 100),
            direction = kind.direction ?: Direction.DEBIT, kind = kind, confidence = Confidence(95),
            accountSuffix = last4, counterparty = counterparty, maskedExcerpt = "Rs.${rupees}.00 debited A/c XX1234",
        )

    @Test
    fun smsThenNotificationIsOneCategorisedTransactionWithTwoSources() = runTest {
        val created = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, 250, counterparty = "RAZORPAY*SWIGGY", fp = "sms-1")))
        val merged = process(detection(DetectionKind.PURCHASE, 250, SourceType.NOTIFICATION, t0.plus(Duration.ofMinutes(3)), counterparty = "Swiggy", fp = "notif-1"))

        assertEquals(ProcessOutcome.Merged(created.transactionId), merged)
        assertEquals(ProcessOutcome.AlreadySeen, process(detection(DetectionKind.PURCHASE, 250, counterparty = "RAZORPAY*SWIGGY", fp = "sms-1")))
        assertEquals(listOf(SourceType.SMS, SourceType.NOTIFICATION), db.transactionDao().sourcesFor(created.transactionId).map { it.type })

        val txn = transactions.get(created.transactionId)!!
        assertEquals(TransactionStatus.CONFIRMED, txn.status)
        assertEquals("Swiggy", txn.merchantName)
        assertEquals(categories.categoriesOfKind(CategoryKind.EXPENSE).first { it.systemKey == "food" }.id, txn.categoryId)
        assertEquals(CategorySource.DEFAULT_MERCHANT, txn.categorySource)
    }

    @Test
    fun transferLegsBecomeOneTransfer() = runTest {
        val out = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.TRANSFER_OUT, 5_000, fp = "out")))
        val paired = process(detection(DetectionKind.TRANSFER_IN, 5_000, at = t0.plus(Duration.ofMinutes(2)), last4 = "5555", fp = "in"))
        assertEquals(ProcessOutcome.Paired(out.transactionId), paired)
        val txn = transactions.get(out.transactionId)!!
        assertEquals(TransactionType.TRANSFER, txn.type)
        assertEquals(bankId to sbiId, txn.accountId to txn.counterAccountId)
        assertEquals(1, db.transactionDao().count())
    }

    @Test
    fun unknownMerchantIsQueuedAndUserChoiceIsLearned() = runTest {
        val first = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, 120, counterparty = "SHARMA GENERAL STORE", fp = "a")))
        val review = reviews.forTransaction(first.transactionId)!!
        assertEquals(setOf(ReviewReason.UNCATEGORISED), review.reasons)
        assertEquals("Rs.120.00 debited A/c XX1234", review.maskedExcerpt)

        val groceries = categories.categoriesOfKind(CategoryKind.EXPENSE).first { it.systemKey == "groceries" }.id
        val save = SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(merchants))
        save(transactions.get(first.transactionId)!!.copy(categoryId = groceries))
        reviews.resolve(review.id, ReviewResolution.EDITED_AND_CONFIRMED, TransactionStatus.CONFIRMED)
        assertNull(reviews.forTransaction(first.transactionId)!!.maskedExcerpt, "excerpt deleted on resolution")

        val second = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, 80, at = t0.plus(Duration.ofDays(1)), counterparty = "Sharma General Store", fp = "b")))
        save(transactions.get(second.transactionId)!!.copy(categoryId = groceries))

        val third = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, 60, at = t0.plus(Duration.ofDays(2)), counterparty = "sharma general store", fp = "c")))
        val learned = transactions.get(third.transactionId)!!
        assertEquals(groceries, learned.categoryId)
        // The user's choice for this payee is remembered and outranks a learned keyword rule.
        assertEquals(CategorySource.MERCHANT_PREFERENCE, learned.categorySource)
        assertNull(reviews.forTransaction(third.transactionId), "remembered category is certain enough")
        assertEquals(groceries, merchants.observePayeeMemories().first().single().categoryId, "stored in the real database")
    }
}
