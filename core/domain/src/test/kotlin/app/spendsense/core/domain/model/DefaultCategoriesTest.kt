package app.spendsense.core.domain.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DefaultCategoriesTest {

    @Test
    fun keysAreUniqueAcrossCategoriesAndSubcategories() {
        val keys = DefaultCategories.all.flatMap { c -> listOf(c.key) + c.subcategories.map { it.key } }
        assertEquals(keys.size, keys.toSet().size, "duplicate key")
        assertTrue(keys.all { it.matches(Regex("[a-z_.]+")) })
    }

    @Test
    fun specIncomeTypesArePresent() {
        listOf("salary", "freelance", "business", "rental", "investment", "interest", "gifts_received", "other_income")
            .forEach { assertNotNull(DefaultCategories.byKey(it), it) }
        assertTrue(DefaultCategories.income.all { it.kind == CategoryKind.INCOME })
    }

    @Test
    fun withinLimits() {
        assertTrue(DefaultCategories.expense.size <= CategoryLimits.MAX_CATEGORIES_PER_KIND)
        assertTrue(DefaultCategories.all.all { it.subcategories.size <= CategoryLimits.MAX_SUBCATEGORIES_PER_CATEGORY })
        assertTrue(DefaultCategories.all.all { it.name.length <= CategoryLimits.MAX_NAME_LENGTH })
    }
}
