package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.domain.model.Merchant
import app.spendsense.core.domain.model.MerchantRule
import app.spendsense.core.domain.model.MerchantRuleOrigin
import app.spendsense.core.domain.model.RuleMatchType

@Entity(tableName = "merchants", indices = [Index(value = ["normalized_key"], unique = true)])
data class MerchantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "normalized_key") val normalizedKey: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * Maps another normalised spelling (for example "swiggy instamart bangalore") to a merchant,
 * so different raw strings resolve to one merchant.
 */
@Entity(
    tableName = "merchant_aliases",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchant_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["alias_key"], unique = true), Index(value = ["merchant_id"])],
)
data class MerchantAliasEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "merchant_id") val merchantId: Long,
    @ColumnInfo(name = "alias_key") val aliasKey: String,
    /** Linked by the user; never replaced automatically. */
    @ColumnInfo(name = "is_user_defined") val isUserDefined: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "merchant_rules",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SubcategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["subcategory_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["pattern"]),
        Index(value = ["category_id"]),
        Index(value = ["subcategory_id"]),
        Index(value = ["match_type", "pattern", "origin"], unique = true),
    ],
)
data class MerchantRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "match_type") val matchType: RuleMatchType,
    val pattern: String,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    @ColumnInfo(name = "subcategory_id") val subcategoryId: Long?,
    val origin: MerchantRuleOrigin,
    val confirmations: Int,
    @ColumnInfo(name = "is_enabled") val isEnabled: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

fun MerchantEntity.asExternalModel() = Merchant(id = id, name = name, normalizedKey = normalizedKey)

fun MerchantRuleEntity.asExternalModel() = MerchantRule(
    id = id,
    matchType = matchType,
    pattern = pattern,
    categoryId = categoryId,
    subcategoryId = subcategoryId,
    origin = origin,
    confirmations = confirmations,
    isEnabled = isEnabled,
)

fun MerchantRule.asEntity(createdAt: Long, updatedAt: Long) = MerchantRuleEntity(
    id = id,
    matchType = matchType,
    pattern = pattern,
    categoryId = categoryId,
    subcategoryId = subcategoryId,
    origin = origin,
    confirmations = confirmations,
    isEnabled = isEnabled,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

/** What the user decided for a payee in one direction (added in schema v2). */
@Entity(
    tableName = "payee_memory",
    foreignKeys = [
        ForeignKey(entity = MerchantEntity::class, parentColumns = ["id"], childColumns = ["merchant_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategory_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["merchant_id", "direction"], unique = true),
        Index(value = ["category_id"]),
        Index(value = ["subcategory_id"]),
    ],
)
data class PayeeMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "merchant_id") val merchantId: Long,
    val direction: app.spendsense.core.domain.model.Direction,
    @ColumnInfo(name = "transaction_type") val type: app.spendsense.core.domain.model.TransactionType,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "subcategory_id") val subcategoryId: Long?,
    @ColumnInfo(name = "display_name") val displayName: String?,
    @ColumnInfo(name = "times_confirmed") val timesConfirmed: Int,
    @ColumnInfo(name = "last_confirmed_at") val lastConfirmedAt: Long,
)

fun PayeeMemoryEntity.asExternalModel() = app.spendsense.core.domain.model.PayeeMemory(
    id = id, merchantId = merchantId, direction = direction, type = type, categoryId = categoryId,
    subcategoryId = subcategoryId, displayName = displayName, timesConfirmed = timesConfirmed,
    lastConfirmedAt = java.time.Instant.ofEpochMilli(lastConfirmedAt),
)

fun app.spendsense.core.domain.model.PayeeMemory.asEntity() = PayeeMemoryEntity(
    id = id, merchantId = merchantId, direction = direction, type = type, categoryId = categoryId,
    subcategoryId = subcategoryId, displayName = displayName, timesConfirmed = timesConfirmed,
    lastConfirmedAt = lastConfirmedAt.toEpochMilli(),
)
