package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory

@Entity(
    tableName = "categories",
    indices = [Index(value = ["system_key"], unique = true), Index(value = ["kind"])],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    @ColumnInfo(name = "icon_key") val iconKey: String,
    @ColumnInfo(name = "color_argb") val colorArgb: Long,
    /** Stable key for built-in categories; null for categories the user creates. */
    @ColumnInfo(name = "system_key") val systemKey: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
)

@Entity(
    tableName = "subcategories",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["category_id"]), Index(value = ["system_key"], unique = true)],
)
data class SubcategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    val name: String,
    @ColumnInfo(name = "icon_key") val iconKey: String?,
    @ColumnInfo(name = "color_argb") val colorArgb: Long?,
    @ColumnInfo(name = "system_key") val systemKey: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
)

fun CategoryEntity.asExternalModel() = Category(
    id = id,
    name = name,
    kind = kind,
    iconKey = iconKey,
    colorArgb = colorArgb,
    systemKey = systemKey,
    sortOrder = sortOrder,
    isArchived = isArchived,
)

fun Category.asEntity() = CategoryEntity(
    id = id,
    name = name,
    kind = kind,
    iconKey = iconKey,
    colorArgb = colorArgb,
    systemKey = systemKey,
    sortOrder = sortOrder,
    isArchived = isArchived,
)

fun SubcategoryEntity.asExternalModel() = Subcategory(
    id = id,
    categoryId = categoryId,
    name = name,
    iconKey = iconKey,
    colorArgb = colorArgb,
    systemKey = systemKey,
    sortOrder = sortOrder,
    isArchived = isArchived,
)

fun Subcategory.asEntity() = SubcategoryEntity(
    id = id,
    categoryId = categoryId,
    name = name,
    iconKey = iconKey,
    colorArgb = colorArgb,
    systemKey = systemKey,
    sortOrder = sortOrder,
    isArchived = isArchived,
)
