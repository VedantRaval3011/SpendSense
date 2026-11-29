package app.spendsense.core.testing

import app.spendsense.core.domain.accounting.Ledger
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.domain.repository.UserPreferences
import app.spendsense.core.domain.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant

class FakeTransactionRepository : TransactionRepository {
    val items = MutableStateFlow<Map<Long, Transaction>>(emptyMap())
    val sources = mutableMapOf<Long, MutableList<NewSource>>()
    private var nextId = 1L

    override fun observe(id: Long) = items.map { it[id] }
    override fun observeRecent(limit: Int) = items.map { visible(it.values).take(limit) }
    override fun observeBetween(from: Instant, to: Instant) =
        items.map { all -> visible(all.values).filter { it.occurredAt >= from && it.occurredAt < to } }
    override fun observeAllConfirmed() = items.map { all -> all.values.filter { it.isCounted } }
    override fun search(query: String, limit: Int) = items.map { all ->
        visible(all.values).filter { listOfNotNull(it.merchantName, it.description, it.note).any { f -> f.contains(query, true) } }
    }
    override suspend fun get(id: Long) = items.value[id]
    override suspend fun refundsOf(expenseId: Long) = items.value.values.filter { it.linkedTransactionId == expenseId }
    override suspend fun insert(transaction: Transaction, source: NewSource): Long {
        val id = nextId++
        items.value = items.value + (id to transaction.copy(id = id))
        sources.getOrPut(id) { mutableListOf() }.add(source)
        return id
    }
    override suspend fun update(transaction: Transaction) {
        check(transaction.id in items.value) { "no such transaction" }
        items.value = items.value + (transaction.id to transaction)
    }
    override suspend fun delete(id: Long) {
        items.value = (items.value - id).mapValues { (_, t) -> if (t.linkedTransactionId == id) t.copy(linkedTransactionId = null) else t }
    }

    private fun visible(all: Collection<Transaction>) =
        all.filter { it.status != TransactionStatus.REJECTED }.sortedByDescending { it.occurredAt }
}

class FakeAccountRepository(
    initial: List<Account> = emptyList(),
    private val transactions: FakeTransactionRepository? = null,
) : AccountRepository {
    val items = MutableStateFlow(initial.associateBy { it.id })
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1

    override fun observeAccounts(includeArchived: Boolean) =
        items.map { all -> all.values.filter { includeArchived || !it.isArchived }.sortedBy { it.name } }
    override fun observeBalances(): Flow<Map<Long, Long>> {
        val txns = transactions?.items ?: MutableStateFlow(emptyMap())
        return combine(items, txns) { accounts, t -> Ledger.balances(accounts.values, t.values) }
    }
    override suspend fun get(id: Long) = items.value[id]
    override suspend fun insert(account: Account): Long {
        val id = nextId++
        items.value = items.value + (id to account.copy(id = id))
        return id
    }
    override suspend fun update(account: Account) {
        items.value = items.value + (account.id to account)
    }
    override suspend fun setArchived(id: Long, archived: Boolean) {
        items.value[id]?.let { update(it.copy(isArchived = archived)) }
    }
    override suspend fun transactionCount(id: Long) =
        transactions?.items?.value?.values?.count { it.accountId == id || it.counterAccountId == id } ?: 0
    override suspend fun delete(id: Long) {
        check(transactionCount(id) == 0) { "account has transactions" }
        items.value = items.value - id
    }
}

class FakeCategoryRepository(
    categories: List<Category> = emptyList(),
    subcategories: List<Subcategory> = emptyList(),
) : CategoryRepository {
    val categories = MutableStateFlow(categories.associateBy { it.id })
    val subcategories = MutableStateFlow(subcategories.associateBy { it.id })
    private var nextId = 1_000L

    override fun observeCategories(kind: CategoryKind, includeArchived: Boolean) =
        categories.map { all -> all.values.filter { it.kind == kind && (includeArchived || !it.isArchived) } }
    override fun observeAllCategories() = categories.map { it.values.toList() }
    override fun observeSubcategories(categoryId: Long, includeArchived: Boolean) =
        subcategories.map { all -> all.values.filter { it.categoryId == categoryId && (includeArchived || !it.isArchived) } }
    override fun observeAllSubcategories() = subcategories.map { it.values.toList() }
    override suspend fun getCategory(id: Long) = categories.value[id]
    override suspend fun getSubcategory(id: Long) = subcategories.value[id]
    override suspend fun categoriesOfKind(kind: CategoryKind) = categories.value.values.filter { it.kind == kind }
    override suspend fun subcategoriesOf(categoryId: Long) = subcategories.value.values.filter { it.categoryId == categoryId }
    override suspend fun nextSortOrder(kind: CategoryKind) = (categoriesOfKind(kind).maxOfOrNull { it.sortOrder } ?: -1) + 1
    override suspend fun insertCategory(category: Category): Long {
        val id = nextId++
        categories.value = categories.value + (id to category.copy(id = id))
        return id
    }
    override suspend fun updateCategory(category: Category) {
        categories.value = categories.value + (category.id to category)
    }
    override suspend fun insertSubcategory(subcategory: Subcategory): Long {
        val id = nextId++
        subcategories.value = subcategories.value + (id to subcategory.copy(id = id))
        return id
    }
    override suspend fun updateSubcategory(subcategory: Subcategory) {
        subcategories.value = subcategories.value + (subcategory.id to subcategory)
    }
}

class FakeUserPreferencesRepository(initial: UserPreferences = UserPreferences()) : UserPreferencesRepository {
    private val state = MutableStateFlow(initial)
    override val preferences: Flow<UserPreferences> = state
    override suspend fun setAppLockEnabled(enabled: Boolean) {
        state.value = state.value.copy(appLockEnabled = enabled)
    }
    override suspend fun setDefaultAccount(accountId: Long?) {
        state.value = state.value.copy(defaultAccountId = accountId)
    }
}
