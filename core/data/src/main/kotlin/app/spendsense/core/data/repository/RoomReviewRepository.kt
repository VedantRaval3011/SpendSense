package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.ReviewDao
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.ReviewRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject

internal class RoomReviewRepository @Inject constructor(
    private val dao: ReviewDao,
    private val clock: Clock,
) : ReviewRepository {

    override fun observeOpen(): Flow<List<DetectionReview>> = dao.observeOpen().map { rows -> rows.map { it.asExternalModel() } }

    override fun observeOpenCount(): Flow<Int> = dao.observeOpenCount()

    override suspend fun forTransaction(transactionId: Long): DetectionReview? = dao.forTransaction(transactionId)?.asExternalModel()

    override suspend fun byId(id: Long): DetectionReview? = dao.byId(id)?.asExternalModel()

    override suspend fun create(review: DetectionReview): Long = dao.insert(review.copy(id = 0).asEntity())

    override suspend fun resolve(reviewId: Long, resolution: ReviewResolution, transactionStatus: TransactionStatus) {
        val review = dao.byId(reviewId) ?: return
        dao.resolve(review, resolution.name, transactionStatus.name, clock.millis())
    }
}
