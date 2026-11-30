package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.spendsense.core.database.entity.DetectionReviewEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ReviewDao {
    @Insert
    abstract suspend fun insert(review: DetectionReviewEntity): Long

    @Query("SELECT * FROM detection_reviews WHERE resolution IS NULL ORDER BY created_at DESC")
    abstract fun observeOpen(): Flow<List<DetectionReviewEntity>>

    @Query("SELECT COUNT(*) FROM detection_reviews WHERE resolution IS NULL")
    abstract fun observeOpenCount(): Flow<Int>

    @Query("SELECT * FROM detection_reviews WHERE resolution = :resolutionName AND resolved_at >= :sinceMillis ORDER BY resolved_at DESC")
    abstract fun observeResolvedSince(resolutionName: String, sinceMillis: Long): Flow<List<DetectionReviewEntity>>

    @Query("SELECT * FROM detection_reviews WHERE id = :id")
    abstract suspend fun byId(id: Long): DetectionReviewEntity?

    @Query("SELECT * FROM detection_reviews WHERE transaction_id = :transactionId")
    abstract suspend fun forTransaction(transactionId: Long): DetectionReviewEntity?

    @Query(
        "UPDATE detection_reviews SET resolution = :resolutionName, resolved_at = :nowMillis, masked_excerpt = NULL " +
            "WHERE id = :reviewId",
    )
    abstract suspend fun markResolved(reviewId: Long, resolutionName: String, nowMillis: Long)

    @Query("UPDATE transactions SET status = :statusName, updated_at = :nowMillis WHERE id = :transactionId")
    abstract suspend fun setTransactionStatus(transactionId: Long, statusName: String, nowMillis: Long)

    /** Resolves a review and sets its transaction's status together. The excerpt is always deleted. */
    @Transaction
    open suspend fun resolve(review: DetectionReviewEntity, resolutionName: String, transactionStatusName: String, nowMillis: Long) {
        markResolved(review.id, resolutionName, nowMillis)
        setTransactionStatus(review.transactionId, transactionStatusName, nowMillis)
    }
}
