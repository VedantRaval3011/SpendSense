package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.DetectionReview
import app.spendsense.core.domain.model.ImportHistory
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionSourceRecord
import java.time.Instant

/** Each sighting of a transaction by a source. Holds no message text, only a one-way fingerprint. */
@Entity(
    tableName = "transaction_sources",
    foreignKeys = [
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transaction_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ImportHistoryEntity::class, parentColumns = ["id"], childColumns = ["import_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index(value = ["fingerprint"], unique = true), Index(value = ["transaction_id"]), Index(value = ["import_id"])],
)
data class TransactionSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "transaction_id") val transactionId: Long,
    val type: SourceType,
    /** SMS sender ID, notifying app package, or import label. */
    val origin: String?,
    @ColumnInfo(name = "captured_at") val capturedAt: Long,
    val fingerprint: String,
    val confidence: Int,
    @ColumnInfo(name = "parser_version") val parserVersion: Int?,
    @ColumnInfo(name = "import_id") val importId: Long?,
)

@Entity(tableName = "import_history")
data class ImportHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "source_type") val sourceType: SourceType,
    val label: String,
    @ColumnInfo(name = "imported_at") val importedAt: Long,
    @ColumnInfo(name = "row_count") val rowCount: Int,
    @ColumnInfo(name = "added_count") val addedCount: Int,
    @ColumnInfo(name = "duplicate_count") val duplicateCount: Int,
    @ColumnInfo(name = "review_count") val reviewCount: Int,
    @ColumnInfo(name = "failed_count") val failedCount: Int,
)

@Entity(
    tableName = "detection_reviews",
    foreignKeys = [
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transaction_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["transaction_id"], unique = true), Index(value = ["resolution"])],
)
data class DetectionReviewEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "transaction_id") val transactionId: Long,
    val reasons: Set<ReviewReason>,
    val confidence: Int,
    /** Masked excerpt; deleted when the review is resolved. */
    @ColumnInfo(name = "masked_excerpt") val maskedExcerpt: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val resolution: ReviewResolution?,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long?,
)

fun TransactionSourceEntity.asExternalModel() = TransactionSourceRecord(
    id = id,
    transactionId = transactionId,
    type = type,
    origin = origin,
    capturedAt = Instant.ofEpochMilli(capturedAt),
    fingerprint = fingerprint,
    confidence = Confidence(confidence),
    parserVersion = parserVersion,
    importId = importId,
)

fun DetectionReviewEntity.asExternalModel() = DetectionReview(
    id = id,
    transactionId = transactionId,
    reasons = reasons,
    confidence = Confidence(confidence),
    maskedExcerpt = maskedExcerpt,
    createdAt = Instant.ofEpochMilli(createdAt),
    resolution = resolution,
    resolvedAt = resolvedAt?.let(Instant::ofEpochMilli),
)

fun ImportHistoryEntity.asExternalModel() = ImportHistory(
    id = id,
    sourceType = sourceType,
    label = label,
    importedAt = Instant.ofEpochMilli(importedAt),
    rowCount = rowCount,
    addedCount = addedCount,
    duplicateCount = duplicateCount,
    reviewCount = reviewCount,
    failedCount = failedCount,
)

fun DetectionReview.asEntity() = DetectionReviewEntity(
    id = id,
    transactionId = transactionId,
    reasons = reasons,
    confidence = confidence.value,
    maskedExcerpt = maskedExcerpt,
    createdAt = createdAt.toEpochMilli(),
    resolution = resolution,
    resolvedAt = resolvedAt?.toEpochMilli(),
)

fun ImportHistory.asEntity() = ImportHistoryEntity(
    id = id,
    sourceType = sourceType,
    label = label,
    importedAt = importedAt.toEpochMilli(),
    rowCount = rowCount,
    addedCount = addedCount,
    duplicateCount = duplicateCount,
    reviewCount = reviewCount,
    failedCount = failedCount,
)
