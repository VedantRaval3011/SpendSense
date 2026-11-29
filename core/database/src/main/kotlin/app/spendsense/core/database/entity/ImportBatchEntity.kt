package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import app.spendsense.core.model.TransactionSource

/** One statement import (CSV or PDF), with its outcome counts. The file itself is never copied. */
@Entity(tableName = "import_batches")
data class ImportBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: TransactionSource,
    /** Short label shown to the user, e.g. "HDFC statement Oct 2026". */
    val label: String,
    @ColumnInfo(name = "imported_at") val importedAt: Long,
    @ColumnInfo(name = "row_count") val rowCount: Int = 0,
    @ColumnInfo(name = "added_count") val addedCount: Int = 0,
    @ColumnInfo(name = "duplicate_count") val duplicateCount: Int = 0,
    @ColumnInfo(name = "review_count") val reviewCount: Int = 0,
    @ColumnInfo(name = "failed_count") val failedCount: Int = 0,
)
