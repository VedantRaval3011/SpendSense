package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.rupees
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategoryLimits
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountAndCategoryUseCasesTest {

    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(savings, card), transactions)

    @Test
    fun accountNamesMustBeUnique() = runBlocking<Unit> {
        val save = SaveAccountUseCase(accounts)
        assertEquals(AccountSaveResult.DuplicateName, save(Account(0, " hdfc savings ", AccountType.SAVINGS)))
        assertIs<AccountSaveResult.Saved>(save(Account(0, "Wallet", AccountType.CASH)))
        assertIs<AccountSaveResult.Saved>(save(savings.copy(name = "HDFC Savings ")), "renaming to itself is fine")
    }

    @Test
    fun accountWithTransactionsIsArchivedNotDeleted() = runBlocking<Unit> {
        val remove = RemoveAccountUseCase(accounts)
        transactions.insert(txn(TransactionType.EXPENSE, 10, account = savings), app.spendsense.core.domain.repository.NewSource(app.spendsense.core.domain.model.SourceType.MANUAL, "x"))
        assertEquals(AccountRemoval.ARCHIVED, remove(savings.id))
        assertTrue(accounts.get(savings.id)!!.isArchived)

        val emptyId = accounts.insert(Account(0, "Unused", AccountType.OTHER))
        assertEquals(AccountRemoval.DELETED, remove(emptyId))
        assertNull(accounts.get(emptyId))
    }

    @Test
    fun overviewShowsBalancesDebtAndNetWorth() = runBlocking<Unit> {
        val src = app.spendsense.core.domain.repository.NewSource(app.spendsense.core.domain.model.SourceType.MANUAL, "f")
        transactions.insert(txn(TransactionType.EXPENSE, 4_000, account = card), src)
        transactions.insert(txn(TransactionType.CREDIT_CARD_PAYMENT, 1_000, account = savings, counter = card), src.copy(fingerprint = "g"))

        val overview = ObserveAccountsUseCase(accounts)().first()
        val cardRow = overview.accounts.first { it.account.id == card.id }
        assertEquals(-rupees(3_000), cardRow.balanceMinor)
        assertEquals(rupees(3_000), cardRow.amountOwedMinor)
        assertEquals(rupees(49_000), overview.assetsMinor)
        assertEquals(rupees(3_000), overview.liabilitiesMinor)
        assertEquals(rupees(46_000), overview.netWorthMinor)
    }

    // --- Categories ----------------------------------------------------------

    private val food = Category(1, "Food", CategoryKind.EXPENSE, "restaurant", 0xFF000000, systemKey = "food")
    private val categories = FakeCategoryRepository(listOf(food))

    @Test
    fun customCategoriesAreCreatedWithUniqueNamesPerKind() = runBlocking<Unit> {
        val save = SaveCategoryUseCase(categories)
        assertEquals(CategorySaveResult.DuplicateName, save(Category(0, "food", CategoryKind.EXPENSE, "x", 0)))
        assertIs<CategorySaveResult.Saved>(save(Category(0, "Food", CategoryKind.INCOME, "x", 0)), "same name, other kind")
        val pets = assertIs<CategorySaveResult.Saved>(save(Category(0, " Pets ", CategoryKind.EXPENSE, "pets", 0xFF00FF00, systemKey = "spoofed")))
        val stored = categories.getCategory(pets.id)!!
        assertEquals("Pets", stored.name)
        assertNull(stored.systemKey, "users can't create built-in keys")
    }

    @Test
    fun builtInCategoriesCanBeRenamedButKeepTheirKeyAndKind() = runBlocking<Unit> {
        val save = SaveCategoryUseCase(categories)
        assertIs<CategorySaveResult.Saved>(save(food.copy(name = "Eating out", colorArgb = 0xFF123456, systemKey = null)))
        val stored = categories.getCategory(food.id)!!
        assertEquals("Eating out", stored.name)
        assertEquals("food", stored.systemKey)
        assertEquals(CategorySaveResult.KindCannotChange, save(food.copy(kind = CategoryKind.INCOME)))
    }

    @Test
    fun archivedNamesCanBeReused() = runBlocking<Unit> {
        val save = SaveCategoryUseCase(categories)
        save(food.copy(isArchived = true))
        assertIs<CategorySaveResult.Saved>(save(Category(0, "Food", CategoryKind.EXPENSE, "x", 0)))
    }

    @Test
    fun categoryLimitIsEnforced() = runBlocking<Unit> {
        val save = SaveCategoryUseCase(categories)
        repeat(CategoryLimits.MAX_CATEGORIES_PER_KIND - 1) { save(Category(0, "C$it", CategoryKind.EXPENSE, "x", 0)) }
        assertEquals(CategorySaveResult.LimitReached, save(Category(0, "One too many", CategoryKind.EXPENSE, "x", 0)))
    }

    @Test
    fun subcategoriesAreUniqueWithinTheirCategoryAndLimited() = runBlocking<Unit> {
        val save = SaveSubcategoryUseCase(categories)
        assertIs<CategorySaveResult.Saved>(save(Subcategory(0, food.id, "Delivery")))
        assertEquals(CategorySaveResult.DuplicateName, save(Subcategory(0, food.id, "delivery")))
        assertEquals(CategorySaveResult.NotFound, save(Subcategory(0, 999, "Orphan")))
        repeat(CategoryLimits.MAX_SUBCATEGORIES_PER_CATEGORY - 1) { save(Subcategory(0, food.id, "S$it")) }
        assertEquals(CategorySaveResult.LimitReached, save(Subcategory(0, food.id, "Too many")))
    }
}
