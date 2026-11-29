package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.spendsense.core.database.entity.CategoryEntity
import app.spendsense.core.database.entity.SubcategoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: Long): CategoryEntity?

    @Query("SELECT * FROM categories WHERE system_key = :key")
    suspend fun getBySystemKey(key: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE kind = :kindName AND (is_archived = 0 OR :includeArchived) ORDER BY sort_order, name")
    fun observeByKind(kindName: String, includeArchived: Boolean): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY kind, sort_order, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT COUNT(*) FROM categories WHERE kind = :kindName")
    suspend fun countByKind(kindName: String): Int

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM categories WHERE kind = :kindName")
    suspend fun nextSortOrder(kindName: String): Int

    @Query("UPDATE categories SET is_archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Insert
    suspend fun insertSubcategory(subcategory: SubcategoryEntity): Long

    @Update
    suspend fun updateSubcategory(subcategory: SubcategoryEntity)

    @Query("SELECT * FROM subcategories WHERE id = :id")
    suspend fun getSubcategory(id: Long): SubcategoryEntity?

    @Query("SELECT * FROM subcategories WHERE category_id = :categoryId AND (is_archived = 0 OR :includeArchived) ORDER BY sort_order, name")
    fun observeSubcategories(categoryId: Long, includeArchived: Boolean): Flow<List<SubcategoryEntity>>

    @Query("SELECT * FROM subcategories ORDER BY category_id, sort_order, name")
    fun observeAllSubcategories(): Flow<List<SubcategoryEntity>>

    @Query("SELECT COUNT(*) FROM subcategories WHERE category_id = :categoryId")
    suspend fun countSubcategories(categoryId: Long): Int

    @Query("UPDATE subcategories SET is_archived = :archived WHERE id = :id")
    suspend fun setSubcategoryArchived(id: Long, archived: Boolean)
}
