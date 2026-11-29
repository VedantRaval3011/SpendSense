package app.spendsense.core.domain.model

data class Category(
    val id: Long,
    val name: String,
    val kind: CategoryKind,
    val iconKey: String,
    val colorArgb: Long,
    /** Stable key for built-in categories (still renamable and archivable); null for user-created. */
    val systemKey: String? = null,
    val sortOrder: Int = 0,
    val isArchived: Boolean = false,
) {
    init {
        require(name.isNotBlank()) { "Category needs a name" }
        require(name.length <= CategoryLimits.MAX_NAME_LENGTH) { "Category name too long" }
    }
}

data class Subcategory(
    val id: Long,
    val categoryId: Long,
    val name: String,
    val iconKey: String? = null,
    val colorArgb: Long? = null,
    val systemKey: String? = null,
    val sortOrder: Int = 0,
    val isArchived: Boolean = false,
) {
    init {
        require(name.isNotBlank()) { "Subcategory needs a name" }
        require(name.length <= CategoryLimits.MAX_NAME_LENGTH) { "Subcategory name too long" }
    }
}

/** Sensible limits so lists and pickers stay usable. */
object CategoryLimits {
    const val MAX_CATEGORIES_PER_KIND = 100
    const val MAX_SUBCATEGORIES_PER_CATEGORY = 50
    const val MAX_NAME_LENGTH = 40
}
