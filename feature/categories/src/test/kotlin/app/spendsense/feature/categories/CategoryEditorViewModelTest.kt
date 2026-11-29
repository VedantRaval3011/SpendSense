package app.spendsense.feature.categories

import androidx.lifecycle.SavedStateHandle
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.usecase.CategorySaveResult
import app.spendsense.core.domain.usecase.SaveCategoryUseCase
import app.spendsense.core.domain.usecase.SaveSubcategoryUseCase
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CategoryEditorViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val food = Category(1, "Food & dining", CategoryKind.EXPENSE, "restaurant", 0xFFE5734B, systemKey = "food")
    private val salary = Category(2, "Salary", CategoryKind.INCOME, "payments", 0xFF2E7D32, systemKey = "salary")
    private val repo = FakeCategoryRepository(listOf(food, salary), listOf(Subcategory(10, 1, "Restaurants")))

    private fun editor(vararg args: Pair<String, Any>) =
        CategoryEditorViewModel(SavedStateHandle(mapOf(*args)), repo, SaveCategoryUseCase(repo), SaveSubcategoryUseCase(repo))

    @Test
    fun createsACustomIncomeCategoryWithIconAndColour() = runTest(UnconfinedTestDispatcher()) {
        val vm = editor(CategoryArgs.KIND to "INCOME")
        backgroundScope.launch { vm.uiState.collect {} }
        vm.onNameChange("Tutoring")
        vm.onIconChange("create")
        vm.onColorChange(0xFF5C6BC0)
        vm.save()

        assertTrue(vm.uiState.value.finished)
        val created = repo.categories.value.values.first { it.name == "Tutoring" }
        assertEquals(CategoryKind.INCOME, created.kind)
        assertEquals("create", created.iconKey)
        assertEquals(0xFF5C6BC0, created.colorArgb)
    }

    @Test
    fun renamingABuiltInKeepsItsKey() = runTest(UnconfinedTestDispatcher()) {
        val vm = editor(CategoryArgs.CATEGORY_ID to 1L)
        backgroundScope.launch { vm.uiState.collect {} }
        val loaded = vm.uiState.filter { it.loaded }.first()
        assertTrue(loaded.isBuiltIn)
        assertEquals("favorite", loaded.iconKey, "seeded icon names map onto the picker")

        vm.onKindChange(CategoryKind.INCOME)
        assertEquals(CategoryKind.EXPENSE, vm.uiState.value.kind, "kind is fixed after creation")

        vm.onNameChange("Eating out")
        vm.save()
        assertEquals("food", repo.categories.value[1]!!.systemKey)
        assertEquals("Eating out", repo.categories.value[1]!!.name)
    }

    @Test
    fun duplicateNameIsReported() = runTest(UnconfinedTestDispatcher()) {
        val vm = editor()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.onNameChange("food & dining")
        vm.save()
        assertEquals(CategorySaveResult.DuplicateName, vm.uiState.value.error)
    }

    @Test
    fun subcategoriesCanBeAddedRenamedAndArchived() = runTest(UnconfinedTestDispatcher()) {
        val vm = editor(CategoryArgs.CATEGORY_ID to 1L)
        backgroundScope.launch { vm.uiState.collect {} }
        vm.uiState.filter { it.loaded }.first()

        vm.saveSubcategory("Food delivery")
        assertEquals(listOf("Food delivery", "Restaurants"), vm.uiState.value.subcategories.map { it.name }.sorted())

        vm.saveSubcategory("restaurants")
        assertEquals(CategorySaveResult.DuplicateName, vm.uiState.value.subcategoryError)
        vm.clearSubcategoryError()

        val restaurants = vm.uiState.value.subcategories.first { it.name == "Restaurants" }
        vm.saveSubcategory("Dining out", restaurants)
        vm.setSubcategoryArchived(vm.uiState.value.subcategories.first { it.name == "Dining out" }, true)
        val archived = repo.subcategories.value[10]!!
        assertEquals("Dining out", archived.name)
        assertTrue(archived.isArchived)
    }

    @Test
    fun listShowsTheChosenKindWithCounts() = runTest(UnconfinedTestDispatcher()) {
        val vm = CategoriesViewModel(repo)
        backgroundScope.launch { vm.uiState.collect {} }
        val expense = vm.uiState.filter { !it.isLoading }.first()
        assertEquals(listOf("Food & dining" to 1), expense.active.map { it.category.name to it.subcategoryCount })
        vm.onKindChange(CategoryKind.INCOME)
        assertEquals(listOf("Salary"), vm.uiState.value.active.map { it.category.name })
    }
}
