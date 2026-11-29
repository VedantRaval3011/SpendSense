package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.spendsense.core.database.entity.MerchantAliasEntity
import app.spendsense.core.database.entity.MerchantEntity

@Dao
interface MerchantDao {
    @Insert
    suspend fun insert(merchant: MerchantEntity): Long

    /** Returns -1 if the alias already points at a merchant. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlias(alias: MerchantAliasEntity): Long

    @Query("SELECT * FROM merchants WHERE id = :id")
    suspend fun getById(id: Long): MerchantEntity?

    @Query("SELECT * FROM merchants WHERE canonical_name = :name COLLATE NOCASE")
    suspend fun getByCanonicalName(name: String): MerchantEntity?

    @Query(
        "SELECT m.* FROM merchants m JOIN merchant_aliases a ON a.merchant_id = m.id " +
            "WHERE a.alias_key = :aliasKey",
    )
    suspend fun findByAlias(aliasKey: String): MerchantEntity?

    @Query(
        "UPDATE merchants SET default_category_id = :categoryId, category_source = :categorySourceName " +
            "WHERE id = :merchantId",
    )
    suspend fun updateDefaultCategory(merchantId: Long, categoryId: Long?, categorySourceName: String?)
}
