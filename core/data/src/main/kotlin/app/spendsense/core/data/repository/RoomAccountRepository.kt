package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.AccountDao
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.repository.AccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject

internal class RoomAccountRepository @Inject constructor(
    private val dao: AccountDao,
    private val clock: Clock,
) : AccountRepository {

    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> =
        (if (includeArchived) dao.observeAll() else dao.observeActive())
            .map { list -> list.map { it.asExternalModel() } }

    override fun observeBalances(): Flow<Map<Long, Long>> =
        dao.observeBalances().map { rows -> rows.associate { it.accountId to it.balanceMinor } }

    override suspend fun get(id: Long): Account? = dao.getById(id)?.asExternalModel()

    override suspend fun insert(account: Account): Long {
        val now = clock.millis()
        return dao.insert(account.copy(id = 0).asEntity(sortOrder = Int.MAX_VALUE, createdAt = now, updatedAt = now))
    }

    override suspend fun update(account: Account) {
        val existing = requireNotNull(dao.getById(account.id)) { "Account ${account.id} not found" }
        dao.update(account.asEntity(sortOrder = existing.sortOrder, createdAt = existing.createdAt, updatedAt = clock.millis()))
    }

    override suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived, clock.millis())

    override suspend fun transactionCount(id: Long): Int = dao.transactionCount(id)

    override suspend fun delete(id: Long) = dao.delete(id)
}
