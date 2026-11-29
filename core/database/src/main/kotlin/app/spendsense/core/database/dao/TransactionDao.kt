package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import app.spendsense.core.database.entity.TransactionEntity
import app.spendsense.core.database.entity.TransactionObservationEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class TransactionDao {

    @Insert
    abstract suspend fun insert(transaction: TransactionEntity): Long

    @Update
    abstract suspend fun update(transaction: TransactionEntity)

    /** Fails (and rolls back the surrounding transaction) if the fingerprint was already recorded. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertObservation(observation: TransactionObservationEntity): Long

    /**
     * Saves a new transaction together with the observation that produced it, atomically.
     * Callers must check [observationExists] first; a repeated fingerprint aborts both inserts.
     */
    @Transaction
    open suspend fun insertWithObservation(
        transaction: TransactionEntity,
        observation: TransactionObservationEntity,
    ): Long {
        val id = insert(transaction)
        insertObservation(observation.copy(transactionId = id))
        return id
    }

    @Query("SELECT EXISTS(SELECT 1 FROM transaction_observations WHERE fingerprint = :fingerprint)")
    abstract suspend fun observationExists(fingerprint: String): Boolean

    @Query("SELECT * FROM transaction_observations WHERE transaction_id = :transactionId ORDER BY observed_at")
    abstract suspend fun observationsFor(transactionId: Long): List<TransactionObservationEntity>

    @Query("SELECT * FROM transactions WHERE id = :id")
    abstract suspend fun getById(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE id = :id")
    abstract fun observeById(id: Long): Flow<TransactionEntity?>

    @Query(
        "SELECT * FROM transactions WHERE review_status != 'REJECTED' " +
            "ORDER BY occurred_at DESC, id DESC LIMIT :limit",
    )
    abstract fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE review_status = 'NEEDS_REVIEW' ORDER BY occurred_at DESC, id DESC")
    abstract fun observeReviewQueue(): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE review_status = 'NEEDS_REVIEW'")
    abstract fun observeReviewCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions")
    abstract suspend fun count(): Int

    /** Transactions the user can see (everything except rejected ones). */
    @Query("SELECT COUNT(*) FROM transactions WHERE review_status != 'REJECTED'")
    abstract fun observeVisibleCount(): Flow<Int>

    /**
     * Possible duplicates: same amount, currency and direction within a time window, in any
     * review state (a rejected duplicate must still block re-imports). The dedup engine decides.
     */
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
    ): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE reference_number = :referenceNumber")
    abstract suspend fun findByReference(referenceNumber: String): List<TransactionEntity>

    /** Resolving a review always clears the masked snippet and the reasons. */
    @Query(
        "UPDATE transactions SET review_status = :statusName, review_reasons = '', review_snippet = NULL, " +
            "updated_at = :nowMillis WHERE id = :id",
    )
    abstract suspend fun resolveReview(id: Long, statusName: String, nowMillis: Long)

    @Query(
        "UPDATE transactions SET category_id = :categoryId, category_source = :categorySourceName, " +
            "updated_at = :nowMillis WHERE id = :id",
    )
    abstract suspend fun updateCategory(id: Long, categoryId: Long?, categorySourceName: String, nowMillis: Long)

    /**
     * Net spending for confirmed transactions in [fromMillis, toMillis): expenses minus refunds.
     * Income, transfers, self transfers, cash withdrawals and unknown types are excluded.
     */
    @Query(
        "SELECT COALESCE(SUM(CASE type WHEN 'EXPENSE' THEN amount_minor WHEN 'REFUND' THEN -amount_minor " +
            "ELSE 0 END), 0) FROM transactions WHERE review_status = 'CONFIRMED' AND currency = :currency " +
            "AND occurred_at >= :fromMillis AND occurred_at < :toMillis",
    )
    abstract fun observeNetSpending(currency: String, fromMillis: Long, toMillis: Long): Flow<Long>

    @Query(
        "SELECT COALESCE(SUM(amount_minor), 0) FROM transactions WHERE type = 'INCOME' " +
            "AND review_status = 'CONFIRMED' AND currency = :currency " +
            "AND occurred_at >= :fromMillis AND occurred_at < :toMillis",
    )
    abstract fun observeIncome(currency: String, fromMillis: Long, toMillis: Long): Flow<Long>

    @Query("DELETE FROM transactions WHERE id = :id")
    abstract suspend fun delete(id: Long)
}
