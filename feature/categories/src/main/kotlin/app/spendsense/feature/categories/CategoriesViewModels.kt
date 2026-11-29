package app.spendsense.feature.categories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategoryLimits
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.usecase.CategorySaveResult
import app.spendsense.core.domain.usecase.SaveCategoryUseCase
import app.spendsense.core.domain.usecase.SaveSubcategoryUseCase
import app.spendsense.core.ui.component.CategoryIcons
import app.spendsense.core.ui.component.SpendSensePalette
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CategoryRow(val category: Category, val subcategoryCount: Int)

data class CategoriesUiState(
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val active: List<CategoryRow> = emptyList(),
    val archived: List<CategoryRow> = emptyList(),
    val isLoading: Boolean = true,
)

@HiltViewModel
class CategoriesViewModel @Inject constructor(categories: CategoryRepository) : ViewModel() {
    private val kind = MutableStateFlow(CategoryKind.EXPENSE)

    val uiState: StateFlow<CategoriesUiState> = combine(
        kind,
        categories.observeAllCategories(),
        categories.observeAllSubcategories(),
    ) { selected, all, subs ->
        val counts = subs.filterNot { it.isArchived }.groupingBy { it.categoryId }.eachCount()
        val rows = all.filter { it.kind == selected }.sortedWith(compareBy({ it.sortOrder }, { it.name }))
            .map { CategoryRow(it, counts[it.id] ?: 0) }
        CategoriesUiState(selected, rows.filterNot { it.category.isArchived }, rows.filter { it.category.isArchived }, isLoading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    fun onKindChange(newKind: CategoryKind) {
        kind.value = newKind
    }
}

object CategoryArgs {
    const val CATEGORY_ID = "categoryId"
    const val KIND = "kind"
}

data class CategoryEditorUiState(
    val id: Long = 0,
    val name: String = "",
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val iconKey: String? = null,
    val colorArgb: Long = SpendSensePalette.colors.first(),
    val isArchived: Boolean = false,
    val isBuiltIn: Boolean = false,
    val subcategories: List<Subcategory> = emptyList(),
    val error: CategorySaveResult? = null,
    val subcategoryError: CategorySaveResult? = null,
    val loaded: Boolean = false,
    val finished: Boolean = false,
    val notFound: Boolean = false,
) {
    val isNew: Boolean get() = id == 0L
    val canAddSubcategory: Boolean get() = !isNew && subcategories.size < CategoryLimits.MAX_SUBCATEGORIES_PER_CATEGORY
}

@HiltViewModel
class CategoryEditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val categories: CategoryRepository,
    private val saveCategory: SaveCategoryUseCase,
    private val saveSubcategory: SaveSubcategoryUseCase,
) : ViewModel() {

    private val categoryId = MutableStateFlow(savedState.get<Long>(CategoryArgs.CATEGORY_ID) ?: 0L)
    private val initialKind = savedState.get<String>(CategoryArgs.KIND)?.let { k -> CategoryKind.entries.firstOrNull { it.name == k } } ?: CategoryKind.EXPENSE
    private val fields = MutableStateFlow(CategoryEditorUiState(kind = initialKind))

    val uiState: StateFlow<CategoryEditorUiState> = combine(
        fields,
        categoryId.flatMapLatest { id -> if (id == 0L) flowOf(emptyList()) else categories.observeSubcategories(id, includeArchived = true) },
    ) { state, subs -> state.copy(subcategories = subs.sortedWith(compareBy({ it.isArchived }, { it.sortOrder }, { it.name }))) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), fields.value)

    init {
        viewModelScope.launch {
            val id = categoryId.value
            if (id == 0L) {
                fields.update { it.copy(loaded = true) }
                return@launch
            }
            val category = categories.getCategory(id)
            fields.update {
                if (category == null) {
                    it.copy(notFound = true, loaded = true)
                } else {
                    it.copy(
                        id = category.id,
                        name = category.name,
                        kind = category.kind,
                        iconKey = CategoryIcons.normalise(category.iconKey),
                        colorArgb = category.colorArgb,
                        isArchived = category.isArchived,
                        isBuiltIn = category.systemKey != null,
                        loaded = true,
                    )
                }
            }
        }
    }

    fun onNameChange(text: String) = fields.update { it.copy(name = text.take(CategoryLimits.MAX_NAME_LENGTH), error = null) }
    fun onKindChange(kind: CategoryKind) = fields.update { if (it.isNew) it.copy(kind = kind) else it }
    fun onIconChange(key: String) = fields.update { it.copy(iconKey = key) }
    fun onColorChange(argb: Long) = fields.update { it.copy(colorArgb = argb) }
    fun onArchivedChange(archived: Boolean) = fields.update { it.copy(isArchived = archived) }

    fun save() {
        val s = fields.value
        if (s.name.isBlank()) {
            fields.update { it.copy(error = CategorySaveResult.NameRequired) }
            return
        }
        viewModelScope.launch {
            val existing = if (s.isNew) null else categories.getCategory(s.id)
            val category = Category(
                id = s.id,
                name = s.name.trim(),
                kind = s.kind,
                iconKey = s.iconKey ?: existing?.iconKey ?: DEFAULT_ICON,
                colorArgb = s.colorArgb,
                systemKey = existing?.systemKey,
                sortOrder = existing?.sortOrder ?: 0,
                isArchived = s.isArchived,
            )
            when (val result = saveCategory(category)) {
                is CategorySaveResult.Saved -> fields.update { it.copy(finished = true) }
                else -> fields.update { it.copy(error = result) }
            }
        }
    }

    /** Adds a subcategory, or renames one when [subcategory] is given. */
    fun saveSubcategory(name: String, subcategory: Subcategory? = null) {
        val parentId = fields.value.id
        if (parentId == 0L) return
        if (name.isBlank()) {
            fields.update { it.copy(subcategoryError = CategorySaveResult.NameRequired) }
            return
        }
        viewModelScope.launch {
            val draft = subcategory?.copy(name = name.trim()) ?: Subcategory(id = 0, categoryId = parentId, name = name.trim())
            val result = saveSubcategory(draft)
            fields.update { it.copy(subcategoryError = if (result is CategorySaveResult.Saved) null else result) }
        }
    }

    fun setSubcategoryArchived(subcategory: Subcategory, archived: Boolean) {
        viewModelScope.launch {
            val result = saveSubcategory(subcategory.copy(isArchived = archived))
            fields.update { it.copy(subcategoryError = if (result is CategorySaveResult.Saved) null else result) }
        }
    }

    fun clearSubcategoryError() = fields.update { it.copy(subcategoryError = null) }

    private companion object {
        const val DEFAULT_ICON = "star"
    }
}

fun CategorySaveResult.message(): String? = when (this) {
    is CategorySaveResult.Saved -> null
    CategorySaveResult.NameRequired -> "Enter a name"
    CategorySaveResult.NameTooLong -> "Keep it under ${CategoryLimits.MAX_NAME_LENGTH} characters"
    CategorySaveResult.DuplicateName -> "That name is already used here"
    CategorySaveResult.LimitReached -> "You've reached the limit for this list"
    CategorySaveResult.KindCannotChange -> "This can't be moved"
    CategorySaveResult.NotFound -> "It no longer exists"
}
