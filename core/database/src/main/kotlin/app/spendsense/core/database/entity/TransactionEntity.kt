package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import java.time.Instant

@Entity(
    tableName = "transactions",
    foreignKeys = [
        // Accounts with transactions can't be deleted (archive them instead): deleting would
        // silently change other accounts' balances through transfers.
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["counter_account_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = MerchantEntity::class, parentColumns = ["id"], childColumns = ["merchant_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategory_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["linked_transaction_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = RecurringRuleEntity::class, parentColumns = ["id"], childColumns = ["recurring_rule_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["occurred_at"]),
        Index(value = ["amount_minor", "occurred_at"]),
        Index(value = ["reference_number"]),
        Index(value = ["status"]),
        Index(value = ["account_id"]),
        Index(value = ["counter_account_id"]),
        Index(value = ["merchant_id"]),
        Index(value = ["category_id"]),
        Index(value = ["subcategory_id"]),
        Index(value = ["linked_transaction_id"]),
        Index(value = ["recurring_rule_id"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TransactionType,
    val direction: Direction,
    /** Absolute amount in paise; never negative. */
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    /** Epoch milliseconds, UTC. */
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "account_id") val accountId: Long?,
    @ColumnInfo(name = "counter_account_id") val counterAccountId: Long?,
    @ColumnInfo(name = "merchant_id") val merchantId: Long?,
    @ColumnInfo(name = "merchant_name") val merchantName: String?,
    val description: String?,
    val note: String?,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "subcategory_id") val subcategoryId: Long?,
    @ColumnInfo(name = "category_source") val categorySource: CategorySource,
    @ColumnInfo(name = "category_confidence") val categoryConfidence: Int,
    @ColumnInfo(name = "payment_method") val paymentMethod: PaymentMethod?,
    @ColumnInfo(name = "reference_number") val referenceNumber: String?,
    @ColumnInfo(name = "linked_transaction_id") val linkedTransactionId: Long?,
    @ColumnInfo(name = "recurring_rule_id") val recurringRuleId: Long?,
    val status: TransactionStatus,
    @ColumnInfo(name = "primary_source") val primarySource: SourceType,
    @ColumnInfo(name = "is_user_edited") val isUserEdited: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "transaction_splits",
    foreignKeys = [
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transaction_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategory_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index(value = ["transaction_id"]), Index(value = ["category_id"]), Index(value = ["subcategory_id"])],
)
data class TransactionSplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "transaction_id") val transactionId: Long,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "subcategory_id") val subcategoryId: Long?,
    val note: String?,
)

/** A transaction with its split parts, loaded in one query. */
data class TransactionWithSplits(
    @Embedded val transaction: TransactionEntity,
    @Relation(parentColumn = "id", entityColumn = "transaction_id")
    val splits: List<TransactionSplitEntity>,
)

fun TransactionWithSplits.asExternalModel(): Transaction = with(transaction) {
    Transaction(
        id = id,
        type = type,
        direction = direction,
        amount = Money(amountMinor, currency),
        occurredAt = Instant.ofEpochMilli(occurredAt),
        accountId = accountId,
        counterAccountId = counterAccountId,
        merchantId = merchantId,
        merchantName = merchantName,
        description = description,
        note = note,
        categoryId = categoryId,
        subcategoryId = subcategoryId,
        categorySource = categorySource,
        categoryConfidence = Confidence(categoryConfidence),
        paymentMethod = paymentMethod,
        referenceNumber = referenceNumber,
        linkedTransactionId = linkedTransactionId,
        recurringRuleId = recurringRuleId,
        status = status,
        primarySource = primarySource,
        splits = splits.map {
            TransactionSplit(id = it.id, amount = Money(it.amountMinor, currency), categoryId = it.categoryId, subcategoryId = it.subcategoryId, note = it.note)
        },
        isUserEdited = isUserEdited,
    )
}

fun Transaction.asEntity(createdAt: Long, updatedAt: Long) = TransactionEntity(
    id = id,
    type = type,
    direction = direction,
    amountMinor = amount.minorUnits,
    currency = amount.currencyCode,
    occurredAt = occurredAt.toEpochMilli(),
    accountId = accountId,
    counterAccountId = counterAccountId,
    merchantId = merchantId,
    merchantName = merchantName,
    description = description,
    note = note,
    categoryId = categoryId,
    subcategoryId = subcategoryId,
    categorySource = categorySource,
    categoryConfidence = categoryConfidence.value,
    paymentMethod = paymentMethod,
    referenceNumber = referenceNumber,
    linkedTransactionId = linkedTransactionId,
    recurringRuleId = recurringRuleId,
    status = status,
    primarySource = primarySource,
    isUserEdited = isUserEdited,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun Transaction.splitEntities(transactionId: Long) = splits.map {
    TransactionSplitEntity(
        transactionId = transactionId,
        amountMinor = it.amount.minorUnits,
        categoryId = it.categoryId,
        subcategoryId = it.subcategoryId,
        note = it.note,
    )
}
