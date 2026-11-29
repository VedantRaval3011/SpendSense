package app.spendsense.core.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DefaultCategoriesTest {

    @Test
    fun keysAreUniqueAndStable() {
        val keys = DefaultCategories.all.map { it.key }
        assertEquals(keys.size, keys.toSet().size, "duplicate category key")
        assertTrue(keys.all { it.matches(Regex("[a-z_]+")) })
    }

    @Test
    fun everyKindHasAFallback() {
        assertNotNull(DefaultCategories.byKey("other_expense"))
        assertNotNull(DefaultCategories.byKey("other_income"))
        assertNotNull(DefaultCategories.byKey("transfers"))
    }
}
