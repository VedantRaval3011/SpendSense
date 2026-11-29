package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import app.spendsense.core.database.entity.TransactionEntity
import app.spendsense.core.database.entity.TransactionSourceEntity
import app.spendsense.core.database.entity.TransactionSplitEntity
import app.spendsense.core.database.entity.TransactionWithSplits
import app.spendsense.core.domain.model.SourceType
import kotlinx.coroutines.flow.Flow

/** Which kinds of source have seen a transaction. */
data class SourceTypeRow(val transactionId: Long, val type: SourceType)

@Dao
abstract class TransactionDao {

    @Insert
    abstract suspend fun insert(transaction: TransactionEntity): Long

    @Update
    abstract suspend fun update(transaction: TransactionEntity)

    @Insert
    abstract suspend fun insertSplits(splits: List<TransactionSplitEntity>)

    @Query("DELETE FROM transaction_splits WHERE transaction_id = :transactionId")
    abstract suspend fun deleteSplits(transactionId: Long)

    /** Fails (rolling back the surrounding transaction) if the fingerprint was already recorded. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertSource(source: TransactionSourceEntity): Long

    /**
     * Saves a new transaction with its splits and the source that produced it, atomically.
     * A repeated source fingerprint aborts everything, so no half-saved transaction remains.
     */
    @Transaction
    open suspend fun insertWithDetails(
        transaction: TransactionEntity,
        splits: List<TransactionSplitEntity>,
        source: TransactionSourceEntity,
    ): Long {
        val id = insert(transaction)
        if (splits.isNotEmpty()) insertSplits(splits.map { it.copy(transactionId = id) })
        insertSource(source.copy(transactionId = id))
        return id
    }

    /** Edits a transaction and replaces its split parts in one step. */
    @Transaction
    open suspend fun updateWithSplits(transaction: TransactionEntity, splits: List<TransactionSplitEntity>) {
        update(transaction)
        deleteSplits(transaction.id)
        if (splits.isNotEmpty()) insertSplits(splits.map { it.copy(id = 0, transactionId = transaction.id) })
    }

    @Query("SELECT EXISTS(SELECT 1 FROM transaction_sources WHERE fingerprint = :fingerprint)")
    abstract suspend fun sourceExists(fingerprint: String): Boolean

    @Query("SELECT * FROM transaction_sources WHERE transaction_id = :transactionId ORDER BY captured_at")
    abstract suspend fun sourcesFor(transactionId: Long): List<TransactionSourceEntity>

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    abstract suspend fun getById(id: Long): TransactionWithSplits?

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    abstract fun observeById(id: Long): Flow<TransactionWithSplits?>

    /** Everything the user sees in history: all but rejected, newest first, in [fromMillis, toMillis). */
    @Transaction
    @Query(
        "SELECT * FROM transactions WHERE status != 'REJECTED' AND occurred_at >= :fromMillis AND occurred_at < :toMillis " +
            "ORDER BY occurred_at DESC, id DESC",
    )
    abstract fun observeBetween(fromMillis: Long, toMillis: Long): Flow<List<TransactionWithSplits>>

    @Transaction
    @Query("SELECT * FROM transactions WHERE status != 'REJECTED' ORDER BY occurred_at DESC, id DESC LIMIT :limit")
    abstract fun observeRecent(limit: Int): Flow<List<TransactionWithSplits>>

    /** Confirmed transactions only, for calculations. */
    @Transaction
    @Query("SELECT * FROM transactions WHERE status = 'CONFIRMED'")
    abstract fun observeAllConfirmed(): Flow<List<TransactionWithSplits>>

    /** Free-text search over merchant, description and note. [pattern] is a LIKE pattern, e.g. "%swiggy%". */
    @Transaction
    @Query(
        "SELECT * FROM transactions WHERE status != 'REJECTED' AND (merchant_name LIKE :pattern ESCAPE '\\' " +
            "OR description LIKE :pattern ESCAPE '\\' OR note LIKE :pattern ESCAPE '\\') " +
            "ORDER BY occurred_at DESC, id DESC LIMIT :limit",
    )
    abstract fun search(pattern: String, limit: Int): Flow<List<TransactionWithSplits>>

    @Query("SELECT COUNT(*) FROM transactions WHERE status != 'REJECTED'")
    abstract fun observeVisibleCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions")
    abstract suspend fun count(): Int

    /** Refunds already recorded against an expense. */
    @Transaction
    @Query("SELECT * FROM transactions WHERE linked_transaction_id = :expenseId AND type = 'REFUND'")
    abstract suspend fun refundsOf(expenseId: Long): List<TransactionWithSplits>

    /**
     * Possible duplicates: same amount, currency and direction within a time window, in any
     * status (a rejected duplicate must still block re-imports). The dedup engine decides.
     */
    @Transaction
    @Query(
        "SELECT * FROM transactions WHERE amount_minor = :amountMinor AND currency = :currency " +
            "AND direction = :directionName AND occurred_at BETWEEN :fromMillis AND :toMillis",
    )
    abstract suspend fun findDedupCandidates(
        amountMinor: Long,
        currency: String,
        directionName: String,
        fromMillis: Long,
        toMillis: Long,
    ): List<TransactionWithSplits>

    /** Same amount in a time range, any direction or status: candidates for dedup and transfer pairing. */
    @Transaction
    @Query(
        "SELECT * FROM transactions WHERE amount_minor = :amountMinor AND currency = :currency " +
            "AND occurred_at BETWEEN :fromMillis AND :toMillis",
    )
    abstract suspend fun findByAmountBetween(amountMinor: Long, currency: String, fromMillis: Long, toMillis: Long): List<TransactionWithSplits>

    @Query("SELECT transaction_id AS transactionId, type FROM transaction_sources WHERE transaction_id IN (:ids)")
    abstract suspend fun sourceTypesFor(ids: List<Long>): List<SourceTypeRow>

    @Transaction
    @Query("SELECT * FROM transactions WHERE type = 'EXPENSE' AND occurred_at BETWEEN :fromMillis AND :toMillis")
    abstract suspend fun expensesBetween(fromMillis: Long, toMillis: Long): List<TransactionWithSplits>

    @Transaction
    @Query("SELECT * FROM transactions WHERE reference_number = :referenceNumber")
    abstract suspend fun findByReference(referenceNumber: String): List<TransactionWithSplits>

    @Query("UPDATE transactions SET status = :statusName, updated_at = :nowMillis WHERE id = :id")
    abstract suspend fun updateStatus(id: Long, statusName: String, nowMillis: Long)

    /**
     * Net spending (expenses − refunds) of confirmed transactions in [fromMillis, toMillis).
     * Must match [app.spendsense.core.domain.accounting.Ledger.totals]; a test checks both.
     */
    @Query(
        "SELECT COALESCE(SUM(CASE type WHEN 'EXPENSE' THEN amount_minor WHEN 'REFUND' THEN -amount_minor ELSE 0 END), 0) " +
            "FROM transactions WHERE status = 'CONFIRMED' AND currency = :currency " +
            "AND occurred_at >= :fromMillis AND occurred_at < :toMillis",
    )
    abstract fun observeNetSpending(currency: String, fromMillis: Long, toMillis: Long): Flow<Long>

    @Query(
        "SELECT COALESCE(SUM(amount_minor), 0) FROM transactions WHERE type = 'INCOME' AND status = 'CONFIRMED' " +
            "AND currency = :currency AND occurred_at >= :fromMillis AND occurred_at < :toMillis",
    )
    abstract fun observeIncome(currency: String, fromMillis: Long, toMillis: Long): Flow<Long>

    /** Deletes the transaction; its splits, sources and review are removed with it. */
    @Query("DELETE FROM transactions WHERE id = :id")
    abstract suspend fun delete(id: Long)
}
