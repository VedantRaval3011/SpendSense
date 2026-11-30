package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.MerchantDao
import app.spendsense.core.database.entity.MerchantEntity
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Merchant
import app.spendsense.core.domain.model.PayeeMemory
import app.spendsense.core.domain.model.MerchantRule
import app.spendsense.core.domain.repository.MerchantRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject

internal class RoomMerchantRepository @Inject constructor(
    private val dao: MerchantDao,
    private val clock: Clock,
) : MerchantRepository {

    override suspend fun findByKey(key: String): Merchant? =
        (dao.getByKey(key) ?: dao.findByAlias(key))?.asExternalModel()

    override suspend fun create(name: String, key: String): Long =
        dao.insert(MerchantEntity(name = name, normalizedKey = key, createdAt = clock.millis()))

    override suspend fun enabledRules(): List<MerchantRule> = dao.enabledRules().map { it.asExternalModel() }

    override fun observeRules(): Flow<List<MerchantRule>> = dao.observeRules().map { rows -> rows.map { it.asExternalModel() } }

    override suspend fun insertRule(rule: MerchantRule): Long {
        val now = clock.millis()
        return dao.insertRule(rule.copy(id = 0).asEntity(createdAt = now, updatedAt = now))
    }

    override suspend fun updateRule(rule: MerchantRule) {
        val existing = requireNotNull(dao.getRule(rule.id)) { "Rule ${rule.id} not found" }
        dao.updateRule(rule.asEntity(createdAt = existing.createdAt, updatedAt = clock.millis()))
    }

    override suspend fun deleteRule(id: Long) = dao.deleteRule(id)

    override suspend fun payeeMemory(merchantId: Long, direction: Direction): PayeeMemory? =
        dao.payeeMemory(merchantId, direction.name)?.asExternalModel()

    override suspend fun savePayeeMemory(memory: PayeeMemory) {
        val existing = dao.payeeMemory(memory.merchantId, memory.direction.name)
        dao.upsertPayeeMemory(memory.copy(id = existing?.id ?: 0).asEntity())
    }

    override fun observePayeeMemories(): Flow<List<PayeeMemory>> = dao.observePayeeMemories().map { rows -> rows.map { it.asExternalModel() } }

    override suspend fun forgetPayee(id: Long) = dao.deletePayeeMemory(id)
}
