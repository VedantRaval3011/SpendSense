package app.spendsense.core.domain.repository

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.Instant

interface AccountRepository {
    fun observeAccounts(includeArchived: Boolean = false): Flow<List<Account>>

    /** Calculated balance per account id, in minor units (see Ledger for the rules). */
    fun observeBalances(): Flow<Map<Long, Long>>
    suspend fun get(id: Long): Account?
    suspend fun insert(account: Account): Long
    suspend fun update(account: Account)
    suspend fun setArchived(id: Long, archived: Boolean)
    suspend fun transactionCount(id: Long): Int
    suspend fun delete(id: Long)
}

interface CategoryRepository {
    fun observeCategories(kind: CategoryKind, includeArchived: Boolean = false): Flow<List<Category>>
    fun observeAllCategories(): Flow<List<Category>>
    fun observeSubcategories(categoryId: Long, includeArchived: Boolean = false): Flow<List<Subcategory>>
    fun observeAllSubcategories(): Flow<List<Subcategory>>
    suspend fun getCategory(id: Long): Category?
    suspend fun getSubcategory(id: Long): Subcategory?
    suspend fun categoriesOfKind(kind: CategoryKind): List<Category>
    suspend fun subcategoriesOf(categoryId: Long): List<Subcategory>
    suspend fun nextSortOrder(kind: CategoryKind): Int
    suspend fun insertCategory(category: Category): Long
    suspend fun updateCategory(category: Category)
    suspend fun insertSubcategory(subcategory: Subcategory): Long
    suspend fun updateSubcategory(subcategory: Subcategory)
}

/** Where a new transaction came from; stored as its first source record. */
data class NewSource(
    val type: SourceType,
    val fingerprint: String,
    val origin: String? = null,
    val confidence: Confidence = Confidence.CERTAIN,
    val parserVersion: Int? = null,
    val importId: Long? = null,
)

interface TransactionRepository {
    fun observe(id: Long): Flow<Transaction?>
    fun observeRecent(limit: Int): Flow<List<Transaction>>

    /** Visible transactions (all but rejected) with occurredAt in [from, to). */
    fun observeBetween(from: Instant, to: Instant): Flow<List<Transaction>>

    /** Every confirmed transaction, for calculations that need full history (balances, refunds). */
    fun observeAllConfirmed(): Flow<List<Transaction>>
    fun search(query: String, limit: Int = 200): Flow<List<Transaction>>
    suspend fun get(id: Long): Transaction?
    suspend fun refundsOf(expenseId: Long): List<Transaction>
    suspend fun insert(transaction: Transaction, source: NewSource): Long

    /** Saves edits; the original creation time and sources are kept. */
    suspend fun update(transaction: Transaction)
    suspend fun delete(id: Long)
}

data class UserPreferences(
    val currencyCode: String = "INR",
    val appLockEnabled: Boolean = false,
    /** Account preselected in the Add Expense / Add Income forms. */
    val defaultAccountId: Long? = null,
)

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setAppLockEnabled(enabled: Boolean)
    suspend fun setDefaultAccount(accountId: Long?)
}
