package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import app.spendsense.core.database.entity.CategoryCorrectionEntity

@Dao
interface CategoryCorrectionDao {
    @Insert
    suspend fun insert(correction: CategoryCorrectionEntity): Long

    @Query("SELECT * FROM category_corrections WHERE merchant_id = :merchantId ORDER BY corrected_at DESC")
    suspend fun forMerchant(merchantId: Long): List<CategoryCorrectionEntity>
}
