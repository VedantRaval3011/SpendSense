package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A record of the user re-categorising a transaction. Used to learn merchant rules and to
 * show the user what changed. Ids are kept loose (SET NULL) so history survives deletions.
 */
@Entity(
    tableName = "category_corrections",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchant_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["from_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["to_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["transaction_id"]),
        Index(value = ["merchant_id"]),
        Index(value = ["from_category_id"]),
        Index(value = ["to_category_id"]),
    ],
)
data class CategoryCorrectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "transaction_id") val transactionId: Long?,
    @ColumnInfo(name = "merchant_id") val merchantId: Long?,
    @ColumnInfo(name = "from_category_id") val fromCategoryId: Long?,
    @ColumnInfo(name = "to_category_id") val toCategoryId: Long?,
    /** True when the user chose "apply to all transactions from this merchant". */
    @ColumnInfo(name = "applied_to_merchant") val appliedToMerchant: Boolean,
    @ColumnInfo(name = "corrected_at") val correctedAt: Long,
)
