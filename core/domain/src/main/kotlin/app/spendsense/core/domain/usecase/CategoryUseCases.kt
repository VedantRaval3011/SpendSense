package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryLimits
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.repository.CategoryRepository
import javax.inject.Inject

sealed interface CategorySaveResult {
    data class Saved(val id: Long) : CategorySaveResult
    data object NameRequired : CategorySaveResult
    data object NameTooLong : CategorySaveResult
    data object DuplicateName : CategorySaveResult
    data object LimitReached : CategorySaveResult
    data object KindCannotChange : CategorySaveResult
    data object NotFound : CategorySaveResult
}

/**
 * Creates, renames, recolours or archives a category. Built-in categories are edited the same
 * way. The kind (expense/income) is fixed once created, because existing transactions depend on it.
 */
class SaveCategoryUseCase @Inject constructor(private val categories: CategoryRepository) {

    suspend operator fun invoke(category: Category): CategorySaveResult {
        val name = category.name.trim()
        if (name.isEmpty()) return CategorySaveResult.NameRequired
        if (name.length > CategoryLimits.MAX_NAME_LENGTH) return CategorySaveResult.NameTooLong

        val sameKind = categories.categoriesOfKind(category.kind)
        val clash = sameKind.any { it.id != category.id && !it.isArchived && it.name.trim().equals(name, ignoreCase = true) }
        if (clash) return CategorySaveResult.DuplicateName

        return if (category.id == 0L) {
            if (sameKind.size >= CategoryLimits.MAX_CATEGORIES_PER_KIND) return CategorySaveResult.LimitReached
            val id = categories.insertCategory(
                category.copy(name = name, systemKey = null, sortOrder = categories.nextSortOrder(category.kind)),
            )
            CategorySaveResult.Saved(id)
        } else {
            val existing = categories.getCategory(category.id) ?: return CategorySaveResult.NotFound
            if (existing.kind != category.kind) return CategorySaveResult.KindCannotChange
            categories.updateCategory(category.copy(name = name, systemKey = existing.systemKey))
            CategorySaveResult.Saved(category.id)
        }
    }
}

class SaveSubcategoryUseCase @Inject constructor(private val categories: CategoryRepository) {

    suspend operator fun invoke(subcategory: Subcategory): CategorySaveResult {
        val name = subcategory.name.trim()
        if (name.isEmpty()) return CategorySaveResult.NameRequired
        if (name.length > CategoryLimits.MAX_NAME_LENGTH) return CategorySaveResult.NameTooLong
        categories.getCategory(subcategory.categoryId) ?: return CategorySaveResult.NotFound

        val siblings = categories.subcategoriesOf(subcategory.categoryId)
        val clash = siblings.any { it.id != subcategory.id && !it.isArchived && it.name.trim().equals(name, ignoreCase = true) }
        if (clash) return CategorySaveResult.DuplicateName

        return if (subcategory.id == 0L) {
            if (siblings.size >= CategoryLimits.MAX_SUBCATEGORIES_PER_CATEGORY) return CategorySaveResult.LimitReached
            val nextOrder = (siblings.maxOfOrNull { it.sortOrder } ?: -1) + 1
            CategorySaveResult.Saved(categories.insertSubcategory(subcategory.copy(name = name, systemKey = null, sortOrder = nextOrder)))
        } else {
            val existing = categories.getSubcategory(subcategory.id) ?: return CategorySaveResult.NotFound
            if (existing.categoryId != subcategory.categoryId) return CategorySaveResult.KindCannotChange
            categories.updateSubcategory(subcategory.copy(name = name, systemKey = existing.systemKey))
            CategorySaveResult.Saved(subcategory.id)
        }
    }
}
