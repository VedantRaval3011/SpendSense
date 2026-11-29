package app.spendsense.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.spendsense.core.database.entity.AccountEntity
import app.spendsense.core.database.entity.DetectionReviewEntity
import app.spendsense.core.database.entity.TransactionSourceEntity
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.database.entity.splitEntities
import app.spendsense.core.domain.accounting.Ledger
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.DefaultCategories
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Schema, seed data and SQL calculations, on an unencrypted in-memory copy of the same schema. */
@RunWith(RobolectricTestRunner::class)
class SpendSenseDatabaseTest {

    private lateinit var db: SpendSenseDatabase
    private val txns get() = db.transactionDao()
    private val now = Instant.parse("2026-11-15T10:00:00Z")
    private var fingerprint = 0

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            SpendSenseDatabase::class.java,
        ).applySpendSenseConfig().allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun account(name: String, type: AccountType, openingRupees: Long = 0): Long =
        db.accountDao().insert(
            AccountEntity(
                name = name, type = type, institution = null, lastFour = null,
                openingBalanceMinor = openingRupees * 100, currency = "INR", iconKey = null, colorArgb = null,
                sortOrder = 1, isArchived = false, createdAt = 0, updatedAt = 0,
            ),
        )

    private fun txn(
        type: TransactionType,
        rupees: Long,
        accountId: Long?,
        counterAccountId: Long? = null,
        direction: Direction = type.allowedDirections.first(),
        status: TransactionStatus = TransactionStatus.CONFIRMED,
        categoryId: Long? = null,
        merchant: String? = null,
        note: String? = null,
        splits: List<TransactionSplit> = emptyList(),
        linkedTo: Long? = null,
    ) = Transaction(
        id = 0, type = type, direction = direction, amount = Money(rupees * 100), occurredAt = now,
        accountId = accountId, counterAccountId = counterAccountId, categoryId = categoryId,
        merchantName = merchant, note = note, status = status, splits = splits, linkedTransactionId = linkedTo,
    )

    private suspend fun save(txn: Transaction, fp: String = "fp-${fingerprint++}"): Long =
        txns.insertWithDetails(
            transaction = txn.asEntity(createdAt = 0, updatedAt = 0),
            splits = txn.splitEntities(0),
            source = TransactionSourceEntity(
                transactionId = 0, type = SourceType.MANUAL, origin = null, capturedAt = 0,
                fingerprint = fp, confidence = 100, parserVersion = null, importId = null,
            ),
        )

    // --- Seed data -----------------------------------------------------------

    @Test
    fun seedsDefaultCategoriesSubcategoriesAndCash() = runTest {
        val expense = db.categoryDao().observeByKind(CategoryKind.EXPENSE.name, includeArchived = false).first()
        val income = db.categoryDao().observeByKind(CategoryKind.INCOME.name, includeArchived = false).first()
        assertEquals(DefaultCategories.expense.size, expense.size)
        assertEquals(DefaultCategories.income.size, income.size)

        val food = db.categoryDao().getBySystemKey("food")!!
        val foodSubs = db.categoryDao().observeSubcategories(food.id, includeArchived = false).first()
        assertEquals(listOf("Restaurants", "Food delivery", "Cafés & snacks"), foodSubs.map { it.name })

        val accounts = db.accountDao().observeActive().first()
        assertEquals(listOf("Cash"), accounts.map { it.name })
    }

    @Test
    fun archivedCategoriesAreHiddenButKept() = runTest {
        val travel = db.categoryDao().getBySystemKey("travel")!!
        db.categoryDao().setArchived(travel.id, true)
        val active = db.categoryDao().observeByKind(CategoryKind.EXPENSE.name, includeArchived = false).first()
        val all = db.categoryDao().observeByKind(CategoryKind.EXPENSE.name, includeArchived = true).first()
        assertFalse(active.any { it.id == travel.id })
        assertTrue(all.any { it.id == travel.id })
    }

    // --- Saving transactions ---------------------------------------------------

    @Test
    fun savesSplitsAndSourceTogether() = runTest {
        val cash = db.accountDao().observeActive().first().single().id
        val groceries = db.categoryDao().getBySystemKey("groceries")!!.id
        val shopping = db.categoryDao().getBySystemKey("shopping")!!.id
        val id = save(
            txn(
                TransactionType.EXPENSE, 1_000, cash,
                splits = listOf(
                    TransactionSplit(amount = Money(80_000), categoryId = groceries),
                    TransactionSplit(amount = Money(20_000), categoryId = shopping),
                ),
            ),
        )

        val loaded = txns.getById(id)!!.asExternalModel()
        assertEquals(2, loaded.splits.size)
        assertEquals(100_000L, loaded.splits.sumOf { it.amount.minorUnits })
        assertEquals(SourceType.MANUAL, txns.sourcesFor(id).single().type)
    }

    @Test
    fun repeatedSourceFingerprintRollsBackEverything() = runTest {
        val cash = db.accountDao().observeActive().first().single().id
        save(txn(TransactionType.EXPENSE, 100, cash), fp = "same")
        assertFails { save(txn(TransactionType.EXPENSE, 100, cash), fp = "same") }
        assertEquals(1, txns.count(), "no half-saved transaction may remain")
    }

    @Test
    fun editingReplacesSplits() = runTest {
        val cash = db.accountDao().observeActive().first().single().id
        val food = db.categoryDao().getBySystemKey("food")!!.id
        val groceries = db.categoryDao().getBySystemKey("groceries")!!.id
        val original = txn(
            TransactionType.EXPENSE, 500, cash,
            splits = listOf(TransactionSplit(amount = Money(25_000), categoryId = food), TransactionSplit(amount = Money(25_000), categoryId = groceries)),
        )
        val id = save(original)

        val edited = original.copy(id = id, splits = emptyList(), categoryId = food, isUserEdited = true)
        txns.updateWithSplits(edited.asEntity(0, 1), edited.splitEntities(id))

        val loaded = txns.getById(id)!!.asExternalModel()
        assertTrue(loaded.splits.isEmpty())
        assertEquals(food, loaded.categoryId)
        assertTrue(loaded.isUserEdited)
    }

    @Test
    fun deletingATransactionRemovesItsSplitsSourcesAndReview() = runTest {
        val cash = db.accountDao().observeActive().first().single().id
        val food = db.categoryDao().getBySystemKey("food")!!.id
        val id = save(
            txn(
                TransactionType.EXPENSE, 300, cash, status = TransactionStatus.PENDING_REVIEW,
                splits = listOf(TransactionSplit(amount = Money(10_000), categoryId = food), TransactionSplit(amount = Money(20_000), categoryId = null)),
            ),
            fp = "to-delete",
        )
        db.reviewDao().insert(review(id))

        txns.delete(id)

        assertFalse(txns.sourceExists("to-delete"))
        assertNull(db.reviewDao().forTransaction(id))
    }

    @Test
    fun searchMatchesMerchantAndNote() = runTest {
        val cash = db.accountDao().observeActive().first().single().id
        save(txn(TransactionType.EXPENSE, 250, cash, merchant = "Swiggy"))
        save(txn(TransactionType.EXPENSE, 90, cash, note = "Chai with swiggy delivery guy"))
        save(txn(TransactionType.EXPENSE, 40, cash, merchant = "Metro"))
        assertEquals(2, txns.search("%swiggy%", 50).first().size)
    }

    // --- Accounts and accounting --------------------------------------------

    @Test
    fun accountWithTransactionsCannotBeDeleted() = runTest {
        val bank = account("HDFC", AccountType.SAVINGS)
        save(txn(TransactionType.EXPENSE, 10, bank))
        assertFails { db.accountDao().delete(bank) }
        db.accountDao().setArchived(bank, true, nowMillis = 1)
        assertTrue(db.accountDao().getById(bank)!!.isArchived)
    }

    @Test
    fun sqlBalancesAndSpendingMatchTheLedger() = runTest {
        val bank = account("HDFC", AccountType.SAVINGS, openingRupees = 50_000)
        val card = account("ICICI Card", AccountType.CREDIT_CARD)
        val loan = account("Car loan", AccountType.LOAN, openingRupees = -200_000)
        val cash = db.accountDao().observeActive().first().first { it.name == "Cash" }.id

        val purchase = save(txn(TransactionType.EXPENSE, 4_000, card))
        listOf(
            txn(TransactionType.INCOME, 80_000, bank),
            txn(TransactionType.EXPENSE, 1_200, bank),
            txn(TransactionType.REFUND, 1_000, card, linkedTo = purchase),
            txn(TransactionType.CREDIT_CARD_PAYMENT, 3_000, bank, counterAccountId = card),
            txn(TransactionType.TRANSFER, 2_000, bank, counterAccountId = cash),
            txn(TransactionType.LOAN_REPAYMENT, 15_000, bank, counterAccountId = loan),
            txn(TransactionType.PERSON_TRANSFER, 500, bank, direction = Direction.DEBIT),
            txn(TransactionType.EXPENSE, 9_999, bank, status = TransactionStatus.PENDING_REVIEW),
            txn(TransactionType.EXPENSE, 7_777, bank, status = TransactionStatus.REJECTED),
        ).forEach { save(it) }

        val all = txns.observeRecent(1_000).first().map { it.asExternalModel() } +
            txns.getById(purchase)!!.asExternalModel()
        val accounts = db.accountDao().observeAll().first().map { it.asExternalModel() }
        val expected = Ledger.balances(accounts, all.distinctBy { it.id })
        val actual = db.accountDao().observeBalances().first().associate { it.accountId to it.balanceMinor }

        assertEquals(expected, actual)
        assertEquals(0L, actual[card], "4,000 bought, 1,000 refunded, 3,000 paid")
        assertEquals(-18_500_000L, actual[loan])

        val dayStart = now.toEpochMilli() - 86_400_000
        val dayEnd = now.toEpochMilli() + 86_400_000
        assertEquals(
            Ledger.totals(all.distinctBy { it.id }).netSpendingMinor,
            txns.observeNetSpending("INR", dayStart, dayEnd).first(),
        )
        assertEquals(420_000L, txns.observeNetSpending("INR", dayStart, dayEnd).first())
        assertEquals(8_000_000L, txns.observeIncome("INR", dayStart, dayEnd).first())
    }

    // --- Review queue --------------------------------------------------------

    private fun review(transactionId: Long) = DetectionReviewEntity(
        transactionId = transactionId,
        reasons = setOf(ReviewReason.UNKNOWN_TYPE),
        confidence = 40,
        maskedExcerpt = "Rs 123.00 debited from A/c XX**",
        createdAt = 0,
        resolution = null,
        resolvedAt = null,
    )

    @Test
    fun resolvingAReviewDeletesTheExcerptAndUpdatesTheTransaction() = runTest {
        val cash = db.accountDao().observeActive().first().single().id
        val id = save(txn(TransactionType.EXPENSE, 123, cash, status = TransactionStatus.PENDING_REVIEW))
        db.reviewDao().insert(review(id))
        assertEquals(1, db.reviewDao().observeOpenCount().first())

        val open = db.reviewDao().forTransaction(id)!!
        db.reviewDao().resolve(open, ReviewResolution.CONFIRMED.name, TransactionStatus.CONFIRMED.name, nowMillis = 5)

        val resolved = db.reviewDao().forTransaction(id)!!
        assertNull(resolved.maskedExcerpt)
        assertEquals(ReviewResolution.CONFIRMED, resolved.resolution)
        assertNotNull(resolved.resolvedAt)
        assertEquals(0, db.reviewDao().observeOpenCount().first())
        assertEquals(TransactionStatus.CONFIRMED, txns.getById(id)!!.transaction.status)
        // Mapping enforces the same rule.
        assertNull(resolved.asExternalModel().maskedExcerpt)
    }
}
