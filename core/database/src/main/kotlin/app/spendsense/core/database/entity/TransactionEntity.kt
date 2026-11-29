package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.model.CategorySource
import app.spendsense.core.model.Confidence
import app.spendsense.core.model.Direction
import app.spendsense.core.model.Money
import app.spendsense.core.model.PaymentChannel
import app.spendsense.core.model.ReviewReason
import app.spendsense.core.model.ReviewStatus
import app.spendsense.core.model.Transaction
import app.spendsense.core.model.TransactionSource
import app.spendsense.core.model.TransactionType
import java.time.Instant

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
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
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["occurred_at"]),
        Index(value = ["amount_minor", "occurred_at"]),
        Index(value = ["reference_number"]),
        Index(value = ["review_status"]),
        Index(value = ["account_id"]),
        Index(value = ["merchant_id"]),
        Index(value = ["category_id"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Absolute amount in minor units (paise). Never negative; see [direction] and [type]. */
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val type: TransactionType,
    val channel: PaymentChannel,
    /** Epoch milliseconds, UTC. */
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "account_id") val accountId: Long?,
    @ColumnInfo(name = "merchant_id") val merchantId: Long?,
    @ColumnInfo(name = "counterparty_label") val counterpartyLabel: String?,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "category_source") val categorySource: CategorySource,
    @ColumnInfo(name = "reference_number") val referenceNumber: String?,
    val note: String?,
    @ColumnInfo(name = "review_status") val reviewStatus: ReviewStatus,
    @ColumnInfo(name = "review_reasons") val reviewReasons: Set<ReviewReason>,
    val confidence: Int,
    @ColumnInfo(name = "primary_source") val primarySource: TransactionSource,
    /**
     * Masked excerpt shown in the review queue so the user can judge an uncertain detection.
     * Digits other than the amount are masked. Cleared as soon as the review is resolved,
     * and never set for confirmed transactions.
     */
    @ColumnInfo(name = "review_snippet") val reviewSnippet: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

fun TransactionEntity.asExternalModel() = Transaction(
    id = id,
    amount = Money(amountMinor, currency),
    direction = direction,
    type = type,
    channel = channel,
    occurredAt = Instant.ofEpochMilli(occurredAt),
    accountId = accountId,
    merchantId = merchantId,
    counterpartyLabel = counterpartyLabel,
    categoryId = categoryId,
    categorySource = categorySource,
    referenceNumber = referenceNumber,
    note = note,
    reviewStatus = reviewStatus,
    reviewReasons = reviewReasons,
    confidence = Confidence(confidence),
    primarySource = primarySource,
)
