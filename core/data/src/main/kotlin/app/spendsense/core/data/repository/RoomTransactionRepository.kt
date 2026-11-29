package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.TransactionDao
import app.spendsense.core.database.entity.TransactionSourceEntity
import app.spendsense.core.database.entity.TransactionWithSplits
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.database.entity.splitEntities
import app.spendsense.core.domain.automation.Candidate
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
            source = source.asEntity(transactionId = 0, capturedAt = now),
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

    override suspend fun sourceExists(fingerprint: String): Boolean = dao.sourceExists(fingerprint)

    override suspend fun candidatesNear(amountMinor: Long, currencyCode: String, from: Instant, to: Instant): List<Candidate> {
        val rows = dao.findByAmountBetween(amountMinor, currencyCode, from.toEpochMilli(), to.toEpochMilli())
        if (rows.isEmpty()) return emptyList()
        val types = dao.sourceTypesFor(rows.map { it.transaction.id }).groupBy({ it.transactionId }, { it.type })
        return rows.map { Candidate(it.asExternalModel(), types[it.transaction.id].orEmpty().toSet()) }
    }

    override suspend fun addSource(transactionId: Long, source: NewSource) {
        dao.insertSource(source.asEntity(transactionId, clock.millis()))
    }

    override suspend fun expensesBetween(from: Instant, to: Instant): List<Transaction> =
        toModels(dao.expensesBetween(from.toEpochMilli(), to.toEpochMilli()))

    private fun toModels(rows: List<TransactionWithSplits>): List<Transaction> = rows.map { it.asExternalModel() }

    private fun NewSource.asEntity(transactionId: Long, capturedAt: Long) = TransactionSourceEntity(
        transactionId = transactionId,
        type = type,
        origin = origin,
        capturedAt = capturedAt,
        fingerprint = fingerprint,
        confidence = confidence.value,
        parserVersion = parserVersion,
        importId = importId,
    )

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
