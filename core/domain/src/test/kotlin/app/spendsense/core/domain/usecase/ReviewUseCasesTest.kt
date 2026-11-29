package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.Fixtures.FOOD
import app.spendsense.core.domain.Fixtures.SALARY
import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.cash
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewUseCasesTest {

    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(savings, cash, card), transactions)
    private val categories = FakeCategoryRepository(
        listOf(
            Category(FOOD, "Food", CategoryKind.EXPENSE, "restaurant", 0xFF000000),
            Category(SALARY, "Salary", CategoryKind.INCOME, "payments", 0xFF000000),
        ),
    )
    private val reviews = FakeReviewRepository(transactions)
    private val save = SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(FakeMerchantRepository()))
    private val resolve = ResolveReviewUseCase(reviews, transactions, save)
    private val queue = ObserveReviewQueueUseCase(reviews, transactions)

    private var next = 0

    /** A detected transaction waiting in the queue, as the pipeline would leave it. */
    private suspend fun pending(draft: Transaction, vararg reasons: ReviewReason = arrayOf(ReviewReason.LOW_CONFIDENCE)): Pair<Long, Long> {
        val id = transactions.insert(draft.copy(id = 0, status = TransactionStatus.PENDING_REVIEW, primarySource = SourceType.SMS), NewSource(type = SourceType.SMS, fingerprint = "sms:${next++}"))
        val reviewId = reviews.create(DetectionReview(0, id, reasons.toSet(), Confidence(80), "Rs.120.00 Dr. from A/C ••••", Instant.EPOCH))
        return reviewId to id
    }

    @Test
    fun confirmCountsTheTransactionAndDeletesTheExcerpt() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.EXPENSE, 120, categoryId = FOOD))

        assertEquals(ReviewActionResult.Done, resolve.confirm(reviewId))

        assertEquals(TransactionStatus.CONFIRMED, transactions.get(id)!!.status)
        val review = reviews.byId(reviewId)!!
        assertEquals(ReviewResolution.CONFIRMED, review.resolution)
        assertNull(review.maskedExcerpt)
        assertTrue(queue().first().isEmpty())
    }

    @Test
    fun unknownTypeCannotBeConfirmedAsIs() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.UNKNOWN, 120, direction = Direction.DEBIT, status = TransactionStatus.PENDING_REVIEW), ReviewReason.UNKNOWN_TYPE)

        assertEquals(ReviewActionResult.Blocked(ReviewBlock.CHOOSE_TYPE), resolve.confirm(reviewId))
        assertEquals(TransactionStatus.PENDING_REVIEW, transactions.get(id)!!.status)
        assertEquals(1, queue().first().size)
    }

    @Test
    fun missingAccountBlocksConfirmation() = runBlocking<Unit> {
        val (reviewId, _) = pending(txn(TransactionType.EXPENSE, 120, account = null), ReviewReason.UNKNOWN_ACCOUNT)
        assertEquals(ReviewActionResult.Blocked(ReviewBlock.CHOOSE_ACCOUNT), resolve.confirm(reviewId))
    }

    @Test
    fun ambiguousUpiDebitConfirmedAsSentToAPerson() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.UNKNOWN, 120, direction = Direction.DEBIT, status = TransactionStatus.PENDING_REVIEW), ReviewReason.UNKNOWN_TYPE)

        assertEquals(ReviewActionResult.Done, resolve.confirmAs(reviewId, TransactionType.PERSON_TRANSFER))

        val saved = transactions.get(id)!!
        assertEquals(TransactionType.PERSON_TRANSFER, saved.type)
        assertEquals(Direction.DEBIT, saved.direction)
        assertEquals(TransactionStatus.CONFIRMED, saved.status)
        assertTrue(saved.isUserEdited)
        assertEquals(ReviewResolution.EDITED_AND_CONFIRMED, reviews.byId(reviewId)!!.resolution)
    }

    @Test
    fun switchingKindDropsACategoryOfTheWrongKind() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.INCOME, 500, categoryId = SALARY))

        assertEquals(ReviewActionResult.Done, resolve.confirmAs(reviewId, TransactionType.REFUND))

        val saved = transactions.get(id)!!
        assertEquals(TransactionType.REFUND, saved.type)
        assertNull(saved.categoryId, "A salary category cannot stay on a refund")
    }

    @Test
    fun quickChoicesMatchTheDirection() = runBlocking<Unit> {
        val (reviewId, _) = pending(txn(TransactionType.EXPENSE, 120))
        assertFailsWith<IllegalArgumentException> { resolve.confirmAs(reviewId, TransactionType.INCOME) }
        assertEquals(listOf(TransactionType.EXPENSE, TransactionType.PERSON_TRANSFER), ResolveReviewUseCase.quickChoices(Direction.DEBIT))
    }

    @Test
    fun typeIsKeptEvenWhenTheAccountIsStillMissing() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.UNKNOWN, 120, account = null, direction = Direction.DEBIT, status = TransactionStatus.PENDING_REVIEW), ReviewReason.UNKNOWN_ACCOUNT, ReviewReason.UNKNOWN_TYPE)

        assertEquals(ReviewActionResult.Blocked(ReviewBlock.CHOOSE_ACCOUNT), resolve.confirmAs(reviewId, TransactionType.EXPENSE))

        val saved = transactions.get(id)!!
        assertEquals(TransactionType.EXPENSE, saved.type)
        assertEquals(TransactionStatus.PENDING_REVIEW, saved.status)
        assertTrue(reviews.byId(reviewId)!!.isOpen)
    }

    @Test
    fun rejectHidesButRemembersTheMessage() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.EXPENSE, 120))

        resolve.reject(reviewId)

        assertEquals(TransactionStatus.REJECTED, transactions.get(id)!!.status)
        assertEquals(ReviewResolution.REJECTED, reviews.byId(reviewId)!!.resolution)
        val fingerprint = transactions.sources[id]!!.single().fingerprint
        assertTrue(transactions.sourceExists(fingerprint), "The fingerprint is kept so the SMS is not imported again")
    }

    @Test
    fun duplicateIsHidden() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.EXPENSE, 120), ReviewReason.POSSIBLE_DUPLICATE)
        resolve.markDuplicate(reviewId)
        assertEquals(TransactionStatus.REJECTED, transactions.get(id)!!.status)
        assertEquals(ReviewResolution.MERGED_AS_DUPLICATE, reviews.byId(reviewId)!!.resolution)
    }

    @Test
    fun editingInTheFullEditorThenConfirming() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.UNKNOWN, 120, account = null, direction = Direction.DEBIT, status = TransactionStatus.PENDING_REVIEW), ReviewReason.UNKNOWN_ACCOUNT, ReviewReason.UNKNOWN_TYPE)
        save(transactions.get(id)!!.copy(type = TransactionType.EXPENSE, accountId = savings.id, categoryId = FOOD))

        assertEquals(ReviewActionResult.Done, resolve.confirmAfterEdit(id))

        assertEquals(TransactionStatus.CONFIRMED, transactions.get(id)!!.status)
        assertEquals(ReviewResolution.EDITED_AND_CONFIRMED, reviews.byId(reviewId)!!.resolution)
    }

    @Test
    fun resolvedReviewsCannotBeResolvedAgain() = runBlocking<Unit> {
        val (reviewId, id) = pending(txn(TransactionType.EXPENSE, 120))
        resolve.reject(reviewId)
        assertEquals(ReviewActionResult.Blocked(ReviewBlock.NOT_FOUND), resolve.confirm(reviewId))
        assertEquals(TransactionStatus.REJECTED, transactions.get(id)!!.status)
    }

    @Test
    fun queueIsNewestFirst() = runBlocking<Unit> {
        pending(txn(TransactionType.EXPENSE, 100).copy(occurredAt = Instant.parse("2026-11-10T10:00:00Z")))
        pending(txn(TransactionType.EXPENSE, 200).copy(occurredAt = Instant.parse("2026-11-12T10:00:00Z")))
        assertEquals(listOf(20_000L, 10_000L), queue().first().map { it.transaction.amount.minorUnits })
    }
}
