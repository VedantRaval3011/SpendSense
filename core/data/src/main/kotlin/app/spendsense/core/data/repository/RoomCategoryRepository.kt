package app.spendsense.core.data.repository

import app.spendsense.core.database.dao.CategoryDao
import app.spendsense.core.database.entity.asEntity
import app.spendsense.core.database.entity.asExternalModel
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.repository.CategoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

internal class RoomCategoryRepository @Inject constructor(
    private val dao: CategoryDao,
) : CategoryRepository {

    override fun observeCategories(kind: CategoryKind, includeArchived: Boolean): Flow<List<Category>> =
        dao.observeByKind(kind.name, includeArchived).map { list -> list.map { it.asExternalModel() } }

    override fun observeAllCategories(): Flow<List<Category>> =
        dao.observeAll().map { list -> list.map { it.asExternalModel() } }

    override fun observeSubcategories(categoryId: Long, includeArchived: Boolean): Flow<List<Subcategory>> =
        dao.observeSubcategories(categoryId, includeArchived).map { list -> list.map { it.asExternalModel() } }

    override fun observeAllSubcategories(): Flow<List<Subcategory>> =
        dao.observeAllSubcategories().map { list -> list.map { it.asExternalModel() } }

    override suspend fun getCategory(id: Long): Category? = dao.getById(id)?.asExternalModel()

    override suspend fun getSubcategory(id: Long): Subcategory? = dao.getSubcategory(id)?.asExternalModel()

    override suspend fun categoriesOfKind(kind: CategoryKind): List<Category> =
        dao.observeByKind(kind.name, includeArchived = true).first().map { it.asExternalModel() }

    override suspend fun subcategoriesOf(categoryId: Long): List<Subcategory> =
        dao.observeSubcategories(categoryId, includeArchived = true).first().map { it.asExternalModel() }

    override suspend fun nextSortOrder(kind: CategoryKind): Int = dao.nextSortOrder(kind.name)

    override suspend fun insertCategory(category: Category): Long = dao.insert(category.copy(id = 0).asEntity())

    override suspend fun updateCategory(category: Category) = dao.update(category.asEntity())

    override suspend fun insertSubcategory(subcategory: Subcategory): Long =
        dao.insertSubcategory(subcategory.copy(id = 0).asEntity())

    override suspend fun updateSubcategory(subcategory: Subcategory) = dao.updateSubcategory(subcategory.asEntity())
}
