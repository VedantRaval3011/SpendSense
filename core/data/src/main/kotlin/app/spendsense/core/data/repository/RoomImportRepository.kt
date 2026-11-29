package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.PlanningDao
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.domain.model.ImportHistory
import app.spendsense.core.domain.repository.ImportRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

internal class RoomImportRepository @Inject constructor(private val dao: PlanningDao) : ImportRepository {
    override fun observeImports(): Flow<List<ImportHistory>> = dao.observeImports().map { rows -> rows.map { it.asExternalModel() } }
    override suspend fun create(history: ImportHistory): Long = dao.insertImport(history.copy(id = 0).asEntity())
    override suspend fun update(history: ImportHistory) = dao.updateImport(history.asEntity())
}
