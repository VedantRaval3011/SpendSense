package app.spendsense.core.domain.repository

import app.spendsense.core.domain.automation.Candidate
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.Merchant
import app.spendsense.core.domain.model.MerchantRule
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.ImportHistory
import app.spendsense.core.domain.model.ApprovalMode
import app.spendsense.core.domain.model.PayeeMemory
import app.spendsense.core.domain.model.Direction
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

    // --- Automation ---

    /** Whether a message with this fingerprint was already processed. */
    suspend fun sourceExists(fingerprint: String): Boolean

    /** Transactions of exactly this amount in [from, to], any status or direction, with their source kinds. */
    suspend fun candidatesNear(amountMinor: Long, currencyCode: String, from: Instant, to: Instant): List<Candidate>

    /** Records another sighting of an existing transaction (dedup or transfer pairing). */
    suspend fun addSource(transactionId: Long, source: NewSource)

    /** Expenses in [from, to], for linking refunds. */
    suspend fun expensesBetween(from: Instant, to: Instant): List<Transaction>
}

interface MerchantRepository {
    suspend fun findByKey(key: String): Merchant?
    suspend fun create(name: String, key: String): Long
    suspend fun enabledRules(): List<MerchantRule>
    fun observeRules(): Flow<List<MerchantRule>>
    suspend fun insertRule(rule: MerchantRule): Long
    suspend fun updateRule(rule: MerchantRule)
    suspend fun deleteRule(id: Long)

    suspend fun payeeMemory(merchantId: Long, direction: Direction): PayeeMemory?

    /** Inserts or replaces the memory for its merchant and direction. */
    suspend fun savePayeeMemory(memory: PayeeMemory)
    fun observePayeeMemories(): Flow<List<PayeeMemory>>
    suspend fun forgetPayee(id: Long)
}

interface ReviewRepository {
    fun observeOpen(): Flow<List<DetectionReview>>
    fun observeOpenCount(): Flow<Int>
    suspend fun forTransaction(transactionId: Long): DetectionReview?
    suspend fun byId(id: Long): DetectionReview?
    suspend fun create(review: DetectionReview): Long

    /** Reviews closed with [resolution] since [since], newest first ("approved automatically"). */
    fun observeResolvedSince(resolution: ReviewResolution, since: Instant): Flow<List<DetectionReview>>

    /** Closes the review (deleting its excerpt) and sets the transaction's status, atomically. */
    suspend fun resolve(reviewId: Long, resolution: ReviewResolution, transactionStatus: TransactionStatus)
}

/** Record of each statement import, with its counts. The statement file is never stored. */
interface ImportRepository {
    fun observeImports(): Flow<List<ImportHistory>>
    suspend fun create(history: ImportHistory): Long
    suspend fun update(history: ImportHistory)
}

/**
 * Statement layouts the user confirmed, keyed by a hash of the column names. Holds column
 * positions only, never statement content, so it lives with the settings, not the database.
 */
interface ImportLayoutRepository {
    suspend fun layout(signature: String): String?
    suspend fun saveLayout(signature: String, encoded: String)
}

data class UserPreferences(
    val currencyCode: String = "INR",
    val appLockEnabled: Boolean = false,
    /** The last account used in the Add Expense / Add Income forms (updated on each save). */
    val defaultAccountId: Long? = null,
    /** An account the user chose to always preselect; overrides [defaultAccountId] when set. */
    val pinnedAccountId: Long? = null,
    /** Read payment confirmations from allowlisted UPI apps. Off until the user turns it on. */
    val notificationCaptureEnabled: Boolean = false,
    /** Read bank SMS (full build only). Off until the user turns it on and grants permission. */
    val smsCaptureEnabled: Boolean = false,
    /** How long the app may stay in the background before it locks again. 0 = immediately. */
    val lockTimeoutSeconds: Int = 0,
    /** Block screenshots and screen recording of the app (off by default: screenshots are useful). */
    val blockScreenshots: Boolean = false,
    /** Off by default: uncertain detections wait for the user. */
    val approvalMode: ApprovalMode = ApprovalMode.OFF,
)

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setAppLockEnabled(enabled: Boolean)
    suspend fun setDefaultAccount(accountId: Long?)
    suspend fun setNotificationCaptureEnabled(enabled: Boolean)
    suspend fun setSmsCaptureEnabled(enabled: Boolean)
    suspend fun setPinnedAccount(accountId: Long?)
    suspend fun setLockTimeoutSeconds(seconds: Int)
    suspend fun setBlockScreenshots(enabled: Boolean)
    suspend fun setApprovalMode(mode: ApprovalMode)
}

/**
 * Removes every trace of the user's data from the device: the encrypted database, its key, the
 * Keystore key that protects it, and all settings. The app restarts empty afterwards.
 */
interface DataEraser {
    suspend fun eraseEverything()
}
