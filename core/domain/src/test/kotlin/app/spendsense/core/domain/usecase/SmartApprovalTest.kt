package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.automation.AutomationFixtures
import app.spendsense.core.domain.automation.AutomationFixtures.T0
import app.spendsense.core.domain.automation.AutomationFixtures.bank
import app.spendsense.core.domain.automation.AutomationFixtures.detection
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.ApprovalMode
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.UserPreferences
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The app remembers what the user decided for each payee and applies it next time. */
class SmartApprovalTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(T0, ist)
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(AutomationFixtures.accounts, transactions)
    private val categories = FakeCategoryRepository(
        listOf(
            Category(1, "Food", CategoryKind.EXPENSE, "restaurant", 0, systemKey = "food"),
            Category(3, "Salary", CategoryKind.INCOME, "x", 0, systemKey = "salary"),
            Category(5, "Gifts received", CategoryKind.INCOME, "x", 0),
        ),
    )
    private val merchants = FakeMerchantRepository()
    private val reviews = FakeReviewRepository(transactions)
    private val prefs = FakeUserPreferencesRepository(UserPreferences(approvalMode = ApprovalMode.OFF))
    private val process = ProcessDetectionUseCase(transactions, accounts, categories, merchants, reviews, clock, ist, prefs)
    private val save = SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(merchants, clock))
    private val resolve = ResolveReviewUseCase(reviews, transactions, save)

    private var n = 0
    private fun from(person: String, rupees: Long = 1, minutes: Long = 0) = detection(
        DetectionKind.TRANSFER_IN, rupees = rupees, counterparty = person, confidence = 80,
        at = T0.plus(Duration.ofDays(minutes)), fingerprint = "in-${n++}",
    )
    private fun paying(payee: String, rupees: Long = 20, days: Long = 0) = detection(
        DetectionKind.TRANSFER_OUT, rupees = rupees, counterparty = payee, confidence = 80,
        at = T0.plus(Duration.ofDays(days)), fingerprint = "out-${n++}",
    )

    private suspend fun created(d: app.spendsense.core.domain.automation.Detection) = assertIs<ProcessOutcome.Created>(process(d))

    @Test
    fun theFirstTimeAsksTheSecondTimeIsFilledInAndApproved() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.REMEMBERED)
        val first = created(from("Tinakaka"))
        assertEquals(TransactionStatus.PENDING_REVIEW, first.status, "Never seen before: the user decides")
        resolve.confirmAs(reviews.forTransaction(first.transactionId)!!.id, TransactionType.PERSON_TRANSFER)

        val second = created(from("Tinakaka", rupees = 500, minutes = 3))
        assertEquals(TransactionStatus.CONFIRMED, second.status)
        val txn = transactions.get(second.transactionId)!!
        assertEquals(TransactionType.PERSON_TRANSFER, txn.type)
        assertEquals(Direction.CREDIT, txn.direction)
        val review = reviews.forTransaction(txn.id)!!
        assertEquals(ReviewResolution.AUTO_APPROVED, review.resolution, "Listed as approved automatically")
        assertNull(review.maskedExcerpt)
    }

    @Test
    fun withApprovalOffTheRememberedChoiceIsStillFilledIn() = runBlocking<Unit> {
        val first = created(from("Tinakaka"))
        resolve.confirmAs(reviews.forTransaction(first.transactionId)!!.id, TransactionType.INCOME)

        val second = created(from("Tinakaka", minutes = 3))
        assertEquals(TransactionStatus.PENDING_REVIEW, second.status, "Off means the user still taps")
        assertEquals(TransactionType.INCOME, transactions.get(second.transactionId)!!.type, "but it's ready for one tap")
    }

    @Test
    fun categoryAndANewNameAreRemembered() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.REMEMBERED)
        val first = created(paying("98123456@axl"))
        val txn = transactions.get(first.transactionId)!!
        save(txn.copy(type = TransactionType.EXPENSE, categoryId = 1, merchantName = "Raju tea stall"))
        resolve.confirmAfterEdit(txn.id)

        val next = transactions.get(created(paying("98123456@axl", rupees = 15, days = 1)).transactionId)!!
        assertEquals(TransactionStatus.CONFIRMED, next.status)
        assertEquals(TransactionType.EXPENSE, next.type)
        assertEquals("Raju tea stall", next.merchantName)
        assertEquals(1L, next.categoryId)
        assertEquals(CategorySource.MERCHANT_PREFERENCE, next.categorySource)
    }

    @Test
    fun aDifferentDecisionReplacesTheOldOne() = runBlocking<Unit> {
        val first = created(from("Tinakaka"))
        resolve.confirmAs(reviews.forTransaction(first.transactionId)!!.id, TransactionType.PERSON_TRANSFER)
        val again = created(from("Tinakaka", minutes = 2))
        resolve.confirmAs(reviews.forTransaction(again.transactionId)!!.id, TransactionType.INCOME)

        val memory = merchants.memories.value.values.single()
        assertEquals(TransactionType.INCOME, memory.type)
        assertEquals(1, memory.timesConfirmed, "Count starts again after a change of mind")
    }

    @Test
    fun confirmingTheSameChoiceAgainCountsUp() = runBlocking<Unit> {
        val first = created(from("Tinakaka"))
        resolve.confirmAs(reviews.forTransaction(first.transactionId)!!.id, TransactionType.PERSON_TRANSFER)
        val again = created(from("Tinakaka", minutes = 2))
        resolve.confirm(reviews.forTransaction(again.transactionId)!!.id)
        assertEquals(2, merchants.memories.value.values.single().timesConfirmed)
    }

    @Test
    fun directionsAreRememberedSeparately() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.REMEMBERED)
        val received = created(from("Ravi"))
        resolve.confirmAs(reviews.forTransaction(received.transactionId)!!.id, TransactionType.PERSON_TRANSFER)
        // Paying Ravi is a different question from being paid by him.
        assertEquals(TransactionStatus.PENDING_REVIEW, created(paying("Ravi", days = 1)).status)
    }

    @Test
    fun everythingSafeApprovesNewPayeesButNeverPossibleDuplicates() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.EVERYTHING_SAFE)
        val unknown = created(paying("Someone New"))
        assertEquals(TransactionStatus.CONFIRMED, unknown.status)
        assertEquals(ReviewResolution.AUTO_APPROVED, reviews.forTransaction(unknown.transactionId)!!.resolution)

        // Same amount, account and direction from the same source minutes later, no reference to tell
        // them apart: it may be the same payment seen twice, so the user decides.
        val maybeSame = created(
            detection(DetectionKind.TRANSFER_OUT, rupees = 20, counterparty = "Someone New", confidence = 80, at = T0.plus(Duration.ofMinutes(5)), fingerprint = "dup"),
        )
        assertEquals(TransactionStatus.PENDING_REVIEW, maybeSame.status)
        assertTrue(ReviewReason.POSSIBLE_DUPLICATE in maybeSame.reasons)
    }

    @Test
    fun anUnknownAccountIsNeverApprovedAutomatically() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.EVERYTHING_SAFE)
        val noAccount = created(detection(DetectionKind.PURCHASE, counterparty = "Swiggy", last4 = "0000", fingerprint = "na"))
        assertEquals(TransactionStatus.PENDING_REVIEW, noAccount.status)
    }

    @Test
    fun turningItOnCanApproveWhatsAlreadyWaiting() = runBlocking<Unit> {
        val first = created(from("Tinakaka"))
        resolve.confirmAs(reviews.forTransaction(first.transactionId)!!.id, TransactionType.PERSON_TRANSFER)
        val waiting = created(from("Tinakaka", minutes = 2))      // remembered, waiting (mode off)
        val stranger = created(paying("Someone New"))                   // not remembered
        val approveWaiting = ApproveWaitingUseCase(reviews, transactions, merchants)

        assertEquals(1, approveWaiting.count(ApprovalMode.REMEMBERED))
        assertEquals(2, approveWaiting.count(ApprovalMode.EVERYTHING_SAFE))
        assertEquals(1, approveWaiting(ApprovalMode.REMEMBERED))
        assertEquals(TransactionStatus.CONFIRMED, transactions.get(waiting.transactionId)!!.status)
        assertEquals(TransactionStatus.PENDING_REVIEW, transactions.get(stranger.transactionId)!!.status)
    }

    @Test
    fun autoApprovedTransactionsAreListedAndCanBeTakenBack() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.EVERYTHING_SAFE)
        val approved = created(paying("Someone New"))
        val list = ObserveAutoApprovedUseCase(reviews, transactions, clock)
        assertEquals(listOf(approved.transactionId), list().first().map { it.transaction.id })

        resolve.rejectApproved(approved.transactionId)
        assertEquals(TransactionStatus.REJECTED, transactions.get(approved.transactionId)!!.status)
        assertTrue(list().first().isEmpty())
    }

    @Test
    fun ownAccountTransfersAreNeverOverriddenByMemory() = runBlocking<Unit> {
        prefs.setApprovalMode(ApprovalMode.REMEMBERED)
        val first = created(paying("SBI"))
        resolve.confirmAs(reviews.forTransaction(first.transactionId)!!.id, TransactionType.EXPENSE)
        // The message names the other account: a move between own accounts, whatever was remembered.
        val transfer = transactions.get(created(detection(DetectionKind.TRANSFER_OUT, counterparty = "SBI", counterLast4 = "5555", fingerprint = "own", at = T0.plus(Duration.ofDays(1)))).transactionId)!!
        assertEquals(TransactionType.TRANSFER, transfer.type)
        assertEquals(bank.id, transfer.accountId)
    }
}
