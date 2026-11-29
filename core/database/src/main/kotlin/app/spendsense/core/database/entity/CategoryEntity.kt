package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.model.Category
import app.spendsense.core.model.CategoryKind

@Entity(
    tableName = "categories",
    indices = [Index(value = ["system_key"], unique = true)],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable key for built-in categories; null for categories the user creates. */
    @ColumnInfo(name = "system_key") val systemKey: String?,
    val name: String,
    val kind: CategoryKind,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "is_archived", defaultValue = "0") val isArchived: Boolean = false,
)

fun CategoryEntity.asExternalModel() = Category(id = id, systemKey = systemKey, name = name, kind = kind)
