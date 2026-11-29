package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.model.Confidence
import app.spendsense.core.model.TransactionObservation
import app.spendsense.core.model.TransactionSource
import java.time.Instant

/**
 * One sighting of a transaction by one source (SMS, notification, statement row, manual entry).
 * Holds no message text: [fingerprint] is a one-way hash used to skip messages already processed.
 */
@Entity(
    tableName = "transaction_observations",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ImportBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["import_batch_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["transaction_id"]),
        Index(value = ["import_batch_id"]),
    ],
)
data class TransactionObservationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "transaction_id") val transactionId: Long,
    val source: TransactionSource,
    /** SMS sender ID, notifying app package, or import label. */
    val origin: String?,
    @ColumnInfo(name = "observed_at") val observedAt: Long,
    val fingerprint: String,
    val confidence: Int,
    @ColumnInfo(name = "parser_version") val parserVersion: Int?,
    @ColumnInfo(name = "import_batch_id") val importBatchId: Long?,
)

fun TransactionObservationEntity.asExternalModel() = TransactionObservation(
    id = id,
    transactionId = transactionId,
    source = source,
    origin = origin,
    observedAt = Instant.ofEpochMilli(observedAt),
    fingerprint = fingerprint,
    confidence = Confidence(confidence),
    parserVersion = parserVersion,
    importBatchId = importBatchId,
)
