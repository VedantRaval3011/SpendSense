package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.model.CategorySource
import app.spendsense.core.model.Merchant

@Entity(
    tableName = "merchants",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["default_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["canonical_name"], unique = true),
        Index(value = ["default_category_id"]),
    ],
)
data class MerchantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "canonical_name") val canonicalName: String,
    @ColumnInfo(name = "default_category_id") val defaultCategoryId: Long?,
    @ColumnInfo(name = "category_source") val categorySource: CategorySource?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * Maps a normalised raw merchant string (for example "swiggy bangalore") to a [MerchantEntity].
 * This is how "SWIGGY*BANGALORE", "Swiggy Instamart" and "swiggy.in" all become one merchant.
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
    indices = [
        Index(value = ["alias_key"], unique = true),
        Index(value = ["merchant_id"]),
    ],
)
data class MerchantAliasEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "merchant_id") val merchantId: Long,
    @ColumnInfo(name = "alias_key") val aliasKey: String,
    /** True when the user linked this alias by hand; such links are never replaced automatically. */
    @ColumnInfo(name = "is_user_defined") val isUserDefined: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

fun MerchantEntity.asExternalModel() = Merchant(
    id = id,
    canonicalName = canonicalName,
    defaultCategoryId = defaultCategoryId,
    categorySource = categorySource,
)
