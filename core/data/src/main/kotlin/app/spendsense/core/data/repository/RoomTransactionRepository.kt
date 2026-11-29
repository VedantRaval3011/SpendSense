package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.TransactionDao
import app.spendsense.core.database.entity.TransactionSourceEntity
import app.spendsense.core.database.entity.TransactionWithSplits
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.database.entity.splitEntities
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

internal class RoomTransactionRepository @Inject constructor(
    private val dao: TransactionDao,
    private val clock: Clock,
) : TransactionRepository {

    override fun observe(id: Long): Flow<Transaction?> = dao.observeById(id).map { it?.asExternalModel() }

    override fun observeRecent(limit: Int): Flow<List<Transaction>> = dao.observeRecent(limit).map(::toModels)

    override fun observeBetween(from: Instant, to: Instant): Flow<List<Transaction>> =
        dao.observeBetween(from.toEpochMilli(), to.toEpochMilli()).map(::toModels)

    override fun observeAllConfirmed(): Flow<List<Transaction>> = dao.observeAllConfirmed().map(::toModels)

    override fun search(query: String, limit: Int): Flow<List<Transaction>> =
        dao.search(likePattern(query), limit).map(::toModels)

    override suspend fun get(id: Long): Transaction? = dao.getById(id)?.asExternalModel()

    override suspend fun refundsOf(expenseId: Long): List<Transaction> = toModels(dao.refundsOf(expenseId))

    override suspend fun insert(transaction: Transaction, source: NewSource): Long {
        val now = clock.millis()
        return dao.insertWithDetails(
            transaction = transaction.copy(id = 0).asEntity(createdAt = now, updatedAt = now),
            splits = transaction.splitEntities(transactionId = 0),
            source = TransactionSourceEntity(
                transactionId = 0,
                type = source.type,
                origin = source.origin,
                capturedAt = now,
                fingerprint = source.fingerprint,
                confidence = source.confidence.value,
                parserVersion = source.parserVersion,
                importId = source.importId,
            ),
        )
    }

    override suspend fun update(transaction: Transaction) {
        val existing = requireNotNull(dao.getById(transaction.id)) { "Transaction ${transaction.id} not found" }
        dao.updateWithSplits(
            transaction.asEntity(createdAt = existing.transaction.createdAt, updatedAt = clock.millis()),
            transaction.splitEntities(transaction.id),
        )
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    private fun toModels(rows: List<TransactionWithSplits>): List<Transaction> = rows.map { it.asExternalModel() }

    internal companion object {
        /** Wraps user text in a LIKE pattern, escaping LIKE wildcards so "50%" matches literally. */
        fun likePattern(query: String): String {
            val escaped = query.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
            return "%$escaped%"
        }
    }
}
