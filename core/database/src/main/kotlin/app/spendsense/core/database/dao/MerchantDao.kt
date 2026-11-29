package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.spendsense.core.database.entity.MerchantAliasEntity
import app.spendsense.core.database.entity.MerchantEntity
import app.spendsense.core.database.entity.MerchantRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantDao {
    @Insert
    suspend fun insert(merchant: MerchantEntity): Long

    @Query("SELECT * FROM merchants WHERE normalized_key = :key")
    suspend fun getByKey(key: String): MerchantEntity?

    @Query("SELECT m.* FROM merchants m JOIN merchant_aliases a ON a.merchant_id = m.id WHERE a.alias_key = :aliasKey")
    suspend fun findByAlias(aliasKey: String): MerchantEntity?

    /** Returns -1 if the alias already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlias(alias: MerchantAliasEntity): Long

    @Query("SELECT * FROM merchants ORDER BY name")
    fun observeAll(): Flow<List<MerchantEntity>>

    @Insert
    suspend fun insertRule(rule: MerchantRuleEntity): Long

    @Update
    suspend fun updateRule(rule: MerchantRuleEntity)

    @Query("SELECT * FROM merchant_rules WHERE id = :id")
    suspend fun getRule(id: Long): MerchantRuleEntity?

    @Query("DELETE FROM merchant_rules WHERE id = :id")
    suspend fun deleteRule(id: Long)

    @Query("SELECT * FROM merchant_rules WHERE is_enabled = 1")
    suspend fun enabledRules(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules ORDER BY origin, pattern")
    fun observeRules(): Flow<List<MerchantRuleEntity>>
}
