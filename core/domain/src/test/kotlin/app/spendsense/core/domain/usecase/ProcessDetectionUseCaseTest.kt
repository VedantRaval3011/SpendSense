package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.automation.AutomationFixtures
import app.spendsense.core.domain.automation.AutomationFixtures.T0
import app.spendsense.core.domain.automation.AutomationFixtures.bank
import app.spendsense.core.domain.automation.AutomationFixtures.card
import app.spendsense.core.domain.automation.AutomationFixtures.detection
import app.spendsense.core.domain.automation.AutomationFixtures.sbi
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProcessDetectionUseCaseTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(AutomationFixtures.accounts, transactions)
    private val categories = FakeCategoryRepository(
        listOf(
            Category(1, "Food", CategoryKind.EXPENSE, "restaurant", 0, systemKey = "food"),
            Category(2, "Shopping", CategoryKind.EXPENSE, "x", 0, systemKey = "shopping"),
            Category(3, "Salary", CategoryKind.INCOME, "x", 0, systemKey = "salary"),
            Category(4, "Treats", CategoryKind.EXPENSE, "x", 0),
        ),
        listOf(Subcategory(10, 1, "Food delivery", systemKey = "food.delivery")),
    )
    private val merchants = FakeMerchantRepository()
    private val reviews = FakeReviewRepository(transactions)
    private val process = ProcessDetectionUseCase(transactions, accounts, categories, merchants, reviews, Clock.fixed(T0, ist), ist, FakeUserPreferencesRepository())

    @Test
    fun knownMerchantPurchaseIsConfirmedAndCategorised() = runBlocking<Unit> {
        val outcome = process(detection(DetectionKind.PURCHASE, counterparty = "RAZORPAY*SWIGGY", ref = "432112345678"))

        val created = assertIs<ProcessOutcome.Created>(outcome)
        assertEquals(TransactionStatus.CONFIRMED, created.status)
        val txn = transactions.get(created.transactionId)!!
        assertEquals(TransactionType.EXPENSE, txn.type)
        assertEquals(bank.id, txn.accountId)
        assertEquals("Swiggy", txn.merchantName)
        assertEquals(1L to 10L, txn.categoryId to txn.subcategoryId)
        assertEquals(CategorySource.DEFAULT_MERCHANT, txn.categorySource)
        assertEquals(SourceType.SMS, txn.primarySource)
        assertNull(reviews.forTransaction(txn.id), "nothing to review")
    }

    @Test
    fun sameMessageTwiceIsSkipped() = runBlocking<Unit> {
        val d = detection(DetectionKind.PURCHASE, counterparty = "Swiggy")
        process(d)
        assertEquals(ProcessOutcome.AlreadySeen, process(d))
        assertEquals(1, transactions.items.value.size)
    }

    @Test
    fun notificationForTheSamePaymentIsMergedAndKeepsBothSources() = runBlocking<Unit> {
        val sms = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE)))
        val merged = process(detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION, counterparty = "Zomato", at = T0.plus(Duration.ofMinutes(3)), ref = "998877665544"))

        assertEquals(ProcessOutcome.Merged(sms.transactionId), merged)
        assertEquals(1, transactions.items.value.size)
        assertEquals(setOf(SourceType.SMS, SourceType.NOTIFICATION), transactions.sources[sms.transactionId]!!.map { it.type }.toSet())
        val txn = transactions.get(sms.transactionId)!!
        assertEquals("Zomato", txn.merchantName, "the second source filled in the merchant")
        assertEquals("998877665544", txn.referenceNumber)
        assertEquals(1L, txn.categoryId, "and allowed categorising")
    }

    @Test
    fun unknownMerchantIsCountedButQueuedAsUncategorised() = runBlocking<Unit> {
        val created = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, counterparty = "Sharma General Store")))
        assertEquals(TransactionStatus.CONFIRMED, created.status)
        assertEquals(setOf(ReviewReason.UNCATEGORISED), created.reasons)
        assertEquals(setOf(ReviewReason.UNCATEGORISED), reviews.forTransaction(created.transactionId)!!.reasons)
    }

    @Test
    fun uncertainDetectionsArePending() = runBlocking<Unit> {
        val lowConfidence = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, counterparty = "Swiggy", confidence = 60)))
        assertEquals(TransactionStatus.PENDING_REVIEW, lowConfidence.status)

        val noAccount = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, rupees = 99, counterparty = "Swiggy", last4 = "0000")))
        assertEquals(TransactionStatus.PENDING_REVIEW, noAccount.status)
        assertTrue(ReviewReason.UNKNOWN_ACCOUNT in noAccount.reasons)
    }

    @Test
    fun learnedPreferenceBeatsTheDefaultMapping() = runBlocking<Unit> {
        val learn = LearnFromUserCategoryUseCase(merchants)
        learn("Swiggy", 4, null)
        val once = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, counterparty = "Swiggy")))
        assertEquals(1L, transactions.get(once.transactionId)!!.categoryId, "one choice is not yet a habit")

        learn("SWIGGY", 4, null)
        val twice = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, rupees = 300, counterparty = "Swiggy")))
        val txn = transactions.get(twice.transactionId)!!
        assertEquals(4L, txn.categoryId)
        assertEquals(CategorySource.LEARNED, txn.categorySource)
    }

    @Test
    fun twoLegsOfATransferBecomeOneRecord() = runBlocking<Unit> {
        val out = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.TRANSFER_OUT, rupees = 5_000)))
        assertEquals(TransactionType.PERSON_TRANSFER, transactions.get(out.transactionId)!!.type)

        val paired = process(detection(DetectionKind.TRANSFER_IN, rupees = 5_000, last4 = "5555", at = T0.plus(Duration.ofMinutes(2))))

        assertEquals(ProcessOutcome.Paired(out.transactionId), paired)
        val txn = transactions.get(out.transactionId)!!
        assertEquals(TransactionType.TRANSFER, txn.type)
        assertEquals(bank.id to sbi.id, txn.accountId to txn.counterAccountId)
        assertEquals(Direction.DEBIT, txn.direction)
        assertEquals(1, transactions.items.value.size, "never an expense plus an income")
    }

    @Test
    fun cardBillDebitAndCardCreditPairAndConfirm() = runBlocking<Unit> {
        // The bank SMS doesn't say which card; the user has two... here only one, but no last4 given → resolved.
        val bill = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.CARD_BILL_PAYMENT, rupees = 8_000)))
        val first = transactions.get(bill.transactionId)!!
        assertEquals(TransactionType.CREDIT_CARD_PAYMENT, first.type)
        assertEquals(card.id, first.counterAccountId)

        val onCard = process(detection(DetectionKind.CARD_PAYMENT_RECEIVED, rupees = 8_000, last4 = "9876", at = T0.plus(Duration.ofMinutes(5))))
        assertEquals(ProcessOutcome.Paired(bill.transactionId), onCard)
        assertEquals(TransactionStatus.CONFIRMED, transactions.get(bill.transactionId)!!.status)
    }

    @Test
    fun refundIsLinkedToItsPurchaseAndIsNotIncome() = runBlocking<Unit> {
        val purchase = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, rupees = 1_200, counterparty = "Amazon", at = T0.minus(Duration.ofDays(5)))))
        val refund = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.REFUND, rupees = 1_200, counterparty = "AMAZON PAY INDIA PVT LTD")))
        val txn = transactions.get(refund.transactionId)!!
        assertEquals(TransactionType.REFUND, txn.type)
        // "amazon pay" isn't the same key as "amazon", so no risky link is made.
        assertNull(txn.linkedTransactionId)

        val exact = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.REFUND, rupees = 1_200, counterparty = "Amazon", at = T0.plus(Duration.ofHours(1)))))
        assertEquals(purchase.transactionId, transactions.get(exact.transactionId)!!.linkedTransactionId)
    }

    @Test
    fun manualEntryMatchIsAPossibleDuplicateForReview() = runBlocking<Unit> {
        val manual = app.spendsense.core.domain.automation.AutomationFixtures.existing(0, TransactionType.EXPENSE, at = T0.minus(Duration.ofHours(1)))
        val manualId = transactions.insert(manual, app.spendsense.core.domain.repository.NewSource(SourceType.MANUAL, "manual:1"))
        val created = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.PURCHASE, counterparty = "Swiggy")))
        assertEquals(TransactionStatus.PENDING_REVIEW, created.status)
        assertTrue(ReviewReason.POSSIBLE_DUPLICATE in created.reasons)
        assertTrue(manualId != created.transactionId)
    }

    @Test
    fun salaryIsIncomeWithItsCategory() = runBlocking<Unit> {
        val created = assertIs<ProcessOutcome.Created>(process(detection(DetectionKind.SALARY, rupees = 80_000, counterparty = "ACME CORP", ).copy(description = "SALARY NOV 2026")))
        val txn = transactions.get(created.transactionId)!!
        assertEquals(TransactionType.INCOME, txn.type)
        assertEquals(3L, txn.categoryId)
    }
}
