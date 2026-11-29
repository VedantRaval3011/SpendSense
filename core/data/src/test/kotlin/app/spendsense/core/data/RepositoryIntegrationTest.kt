package app.spendsense.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.spendsense.core.data.repository.RoomAccountRepository
import app.spendsense.core.data.repository.RoomCategoryRepository
import app.spendsense.core.data.repository.RoomTransactionRepository
import app.spendsense.core.database.SpendSenseDatabase
import app.spendsense.core.database.applySpendSenseConfig
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.usecase.AccountRemoval
import app.spendsense.core.domain.usecase.ObserveAccountsUseCase
import app.spendsense.core.domain.usecase.ObservePeriodSummaryUseCase
import app.spendsense.core.domain.usecase.Period
import app.spendsense.core.domain.usecase.RemoveAccountUseCase
import app.spendsense.core.domain.usecase.SaveResult
import app.spendsense.core.domain.usecase.LearnFromUserCategoryUseCase
import app.spendsense.core.domain.usecase.SaveTransactionUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import app.spendsense.core.testing.FakeMerchantRepository
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Use cases running on the real Room repositories (in-memory, unencrypted). */
@RunWith(RobolectricTestRunner::class)
class RepositoryIntegrationTest {

    private lateinit var db: SpendSenseDatabase
    private val clock = Clock.fixed(Instant.parse("2026-11-20T12:00:00Z"), ZoneOffset.UTC)
    private lateinit var accounts: RoomAccountRepository
    private lateinit var categories: RoomCategoryRepository
    private lateinit var transactions: RoomTransactionRepository
    private lateinit var save: SaveTransactionUseCase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), SpendSenseDatabase::class.java)
            .applySpendSenseConfig().allowMainThreadQueries().build()
        accounts = RoomAccountRepository(db.accountDao(), clock)
        categories = RoomCategoryRepository(db.categoryDao())
        transactions = RoomTransactionRepository(db.transactionDao(), clock)
        save = SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(FakeMerchantRepository()))
    }

    @After
    fun tearDown() = db.close()

    private fun draft(type: TransactionType, rupees: Long, accountId: Long, counter: Long? = null, categoryId: Long? = null, merchant: String? = null) =
        Transaction(
            id = 0, type = type, direction = type.allowedDirections.first(), amount = Money(rupees * 100),
            occurredAt = Instant.parse("2026-11-15T10:00:00Z"), accountId = accountId, counterAccountId = counter,
            categoryId = categoryId, merchantName = merchant,
        )

    @Test
    fun cardPurchaseAndPaymentEndToEnd() = runTest {
        val bank = accounts.insert(Account(0, "HDFC Savings", AccountType.SAVINGS, openingBalanceMinor = 5_000_000))
        val card = accounts.insert(Account(0, "ICICI Card", AccountType.CREDIT_CARD))
        val food = categories.categoriesOfKind(CategoryKind.EXPENSE).first { it.systemKey == "food" }.id

        assertIs<SaveResult.Saved>(save(draft(TransactionType.EXPENSE, 4_000, card, categoryId = food, merchant = "Swiggy")))
        assertIs<SaveResult.Saved>(save(draft(TransactionType.CREDIT_CARD_PAYMENT, 4_000, bank, counter = card)))

        val overview = ObserveAccountsUseCase(accounts)().first()
        assertEquals(0L, overview.accounts.first { it.account.id == card }.balanceMinor)
        assertEquals(4_600_000L, overview.accounts.first { it.account.id == bank }.balanceMinor)

        val summary = ObservePeriodSummaryUseCase(transactions)(Period.month(YearMonth.of(2026, 11), ZoneId.of("Asia/Kolkata"))).first()
        assertEquals(400_000L, summary.totals.netSpendingMinor, "the card bill is not counted again")
    }

    @Test
    fun splitsSurviveRoundTripAndEdit() = runTest {
        val cash = accounts.observeAccounts().first().single().id
        val expense = categories.categoriesOfKind(CategoryKind.EXPENSE)
        val (groceries, shopping) = expense.first { it.systemKey == "groceries" }.id to expense.first { it.systemKey == "shopping" }.id

        val id = (save(
            draft(TransactionType.EXPENSE, 1_000, cash).copy(
                splits = listOf(TransactionSplit(amount = Money(80_000), categoryId = groceries), TransactionSplit(amount = Money(20_000), categoryId = shopping)),
            ),
        ) as SaveResult.Saved).id
        assertEquals(2, transactions.get(id)!!.splits.size)

        save(transactions.get(id)!!.copy(splits = emptyList(), categoryId = groceries))
        val edited = transactions.get(id)!!
        assertEquals(0, edited.splits.size)
        assertEquals(groceries, edited.categoryId)
    }

    @Test
    fun searchTreatsWildcardsLiterally() = runTest {
        val cash = accounts.observeAccounts().first().single().id
        save(draft(TransactionType.EXPENSE, 10, cash).copy(note = "50% off"))
        save(draft(TransactionType.EXPENSE, 10, cash).copy(note = "500 rupees"))
        assertEquals(1, transactions.search("50%").first().size)
        assertEquals(2, transactions.search("50").first().size)
    }

    @Test
    fun removingAnAccountArchivesItWhenUsed() = runTest {
        val bank = accounts.insert(Account(0, "HDFC", AccountType.SAVINGS))
        save(draft(TransactionType.INCOME, 100, bank))
        assertEquals(AccountRemoval.ARCHIVED, RemoveAccountUseCase(accounts)(bank))
        val spare = accounts.insert(Account(0, "Spare", AccountType.OTHER))
        assertEquals(AccountRemoval.DELETED, RemoveAccountUseCase(accounts)(spare))
        assertNull(accounts.get(spare))
    }

    @Test
    fun personTransfersKeepTheirDirection() = runTest {
        val cash = accounts.observeAccounts().first().single().id
        val id = (save(draft(TransactionType.PERSON_TRANSFER, 300, cash).copy(direction = Direction.CREDIT)) as SaveResult.Saved).id
        assertEquals(Direction.CREDIT, transactions.get(id)!!.direction)
    }
}
