package app.spendsense.core.testing

import app.spendsense.core.domain.accounting.Ledger
import app.spendsense.core.domain.automation.Candidate
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.Merchant
import app.spendsense.core.domain.model.MerchantRule
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.MerchantRepository
import app.spendsense.core.domain.repository.ImportRepository
import app.spendsense.core.domain.repository.ReviewRepository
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
        check(sources.values.flatten().none { it.fingerprint == source.fingerprint }) { "duplicate fingerprint" }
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

    override suspend fun sourceExists(fingerprint: String) = sources.values.flatten().any { it.fingerprint == fingerprint }

    override suspend fun candidatesNear(amountMinor: Long, currencyCode: String, from: Instant, to: Instant) =
        items.value.values
            .filter { it.amount.minorUnits == amountMinor && it.amount.currencyCode == currencyCode && it.occurredAt >= from && it.occurredAt <= to }
            .map { Candidate(it, sources[it.id].orEmpty().map { s -> s.type }.toSet()) }

    override suspend fun addSource(transactionId: Long, source: NewSource) {
        check(sources.values.flatten().none { it.fingerprint == source.fingerprint }) { "duplicate fingerprint" }
        sources.getOrPut(transactionId) { mutableListOf() }.add(source)
    }

    override suspend fun expensesBetween(from: Instant, to: Instant) =
        items.value.values.filter { it.type == TransactionType.EXPENSE && it.occurredAt >= from && it.occurredAt <= to }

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
    override suspend fun setNotificationCaptureEnabled(enabled: Boolean) {
        state.value = state.value.copy(notificationCaptureEnabled = enabled)
    }
    override suspend fun setSmsCaptureEnabled(enabled: Boolean) {
        state.value = state.value.copy(smsCaptureEnabled = enabled)
    }
    override suspend fun setPinnedAccount(accountId: Long?) {
        state.value = state.value.copy(pinnedAccountId = accountId)
    }
    override suspend fun setLockTimeoutSeconds(seconds: Int) {
        state.value = state.value.copy(lockTimeoutSeconds = seconds)
    }
    override suspend fun setBlockScreenshots(enabled: Boolean) {
        state.value = state.value.copy(blockScreenshots = enabled)
    }
    override suspend fun setApprovalMode(mode: app.spendsense.core.domain.model.ApprovalMode) {
        state.value = state.value.copy(approvalMode = mode)
    }
}

class FakeMerchantRepository : MerchantRepository {
    val merchants = mutableMapOf<Long, Merchant>()
    val rules = MutableStateFlow<Map<Long, MerchantRule>>(emptyMap())
    private var nextId = 1L

    override suspend fun findByKey(key: String) = merchants.values.firstOrNull { it.normalizedKey == key }
    override suspend fun create(name: String, key: String): Long {
        val id = nextId++
        merchants[id] = Merchant(id, name, key)
        return id
    }
    override suspend fun enabledRules() = rules.value.values.filter { it.isEnabled }
    override fun observeRules(): Flow<List<MerchantRule>> = rules.map { it.values.toList() }
    override suspend fun insertRule(rule: MerchantRule): Long {
        val id = nextId++
        rules.value = rules.value + (id to rule.copy(id = id))
        return id
    }
    override suspend fun updateRule(rule: MerchantRule) {
        rules.value = rules.value + (rule.id to rule)
    }
    override suspend fun deleteRule(id: Long) {
        rules.value = rules.value - id
    }

    val memories = MutableStateFlow<Map<Long, app.spendsense.core.domain.model.PayeeMemory>>(emptyMap())
    override suspend fun payeeMemory(merchantId: Long, direction: app.spendsense.core.domain.model.Direction) =
        memories.value.values.firstOrNull { it.merchantId == merchantId && it.direction == direction }
    override suspend fun savePayeeMemory(memory: app.spendsense.core.domain.model.PayeeMemory) {
        val existing = payeeMemory(memory.merchantId, memory.direction)
        val id = existing?.id ?: nextId++
        memories.value = memories.value + (id to memory.copy(id = id))
    }
    override fun observePayeeMemories(): Flow<List<app.spendsense.core.domain.model.PayeeMemory>> = memories.map { it.values.toList() }
    override suspend fun forgetPayee(id: Long) {
        memories.value = memories.value - id
    }
}

class FakeReviewRepository(private val transactions: FakeTransactionRepository) : ReviewRepository {
    val items = MutableStateFlow<Map<Long, DetectionReview>>(emptyMap())
    private var nextId = 1L

    override fun observeOpen(): Flow<List<DetectionReview>> = items.map { all -> all.values.filter { it.isOpen } }
    override fun observeOpenCount(): Flow<Int> = items.map { all -> all.values.count { it.isOpen } }
    override suspend fun forTransaction(transactionId: Long) = items.value.values.firstOrNull { it.transactionId == transactionId }
    override suspend fun byId(id: Long) = items.value[id]
    override suspend fun create(review: DetectionReview): Long {
        check(items.value.values.none { it.transactionId == review.transactionId }) { "one review per transaction" }
        val id = nextId++
        items.value = items.value + (id to review.copy(id = id))
        return id
    }
    /** The fake has no clock for reviews: every closed review counts as recent. */
    override fun observeResolvedSince(resolution: ReviewResolution, since: Instant): Flow<List<DetectionReview>> =
        items.map { all -> all.values.filter { it.resolution == resolution }.sortedByDescending { it.id } }
    override suspend fun resolve(reviewId: Long, resolution: ReviewResolution, transactionStatus: app.spendsense.core.domain.model.TransactionStatus) {
        val review = items.value.getValue(reviewId)
        items.value = items.value + (reviewId to review.copy(resolution = resolution, resolvedAt = Instant.EPOCH, maskedExcerpt = null))
        transactions.get(review.transactionId)?.let { transactions.update(it.copy(status = transactionStatus)) }
    }
}

class FakeImportRepository : ImportRepository {
    val items = MutableStateFlow<Map<Long, app.spendsense.core.domain.model.ImportHistory>>(emptyMap())
    private var nextId = 1L
    override fun observeImports(): Flow<List<app.spendsense.core.domain.model.ImportHistory>> =
        items.map { all -> all.values.sortedByDescending { it.importedAt } }
    override suspend fun create(history: app.spendsense.core.domain.model.ImportHistory): Long {
        val id = nextId++
        items.value = items.value + (id to history.copy(id = id))
        return id
    }
    override suspend fun update(history: app.spendsense.core.domain.model.ImportHistory) {
        items.value = items.value + (history.id to history)
    }
}

class FakeImportLayoutRepository : app.spendsense.core.domain.repository.ImportLayoutRepository {
    val layouts = mutableMapOf<String, String>()
    override suspend fun layout(signature: String) = layouts[signature]
    override suspend fun saveLayout(signature: String, encoded: String) { layouts[signature] = encoded }
}
