package app.spendsense.core.domain.accounting

import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import org.junit.Test
import kotlin.test.assertEquals

class CategoryBreakdownTest {

    private val food = Category(1, "Food", CategoryKind.EXPENSE, "restaurant", 0xFFE5734B)
    private val travel = Category(2, "Travel", CategoryKind.EXPENSE, "flight", 0xFF29B6F6)
    private val shopping = Category(3, "Shopping", CategoryKind.EXPENSE, "shopping_bag", 0xFFAB47BC)
    private val delivery = Subcategory(10, 1, "Food delivery")
    private val restaurants = Subcategory(11, 1, "Restaurants")

    @Test
    fun sortsBySizeWithSharesAndSubcategories() {
        val breakdown = CategoryBreakdown.from(
            mapOf(
                CategoryKey(1, 10) to 3_000L,
                CategoryKey(1, 11) to 2_000L,
                CategoryKey(1, null) to 1_000L,
                CategoryKey(2, null) to 2_000L,
                CategoryKey.UNCATEGORISED to 2_000L,
            ),
            listOf(food, travel, shopping),
            listOf(delivery, restaurants),
        )
        assertEquals(10_000L, breakdown.totalMinor)
        assertEquals(listOf("Food", "Travel", "Uncategorised"), breakdown.shares.map { it.name })
        assertEquals(listOf(6_000L, 2_000L, 2_000L), breakdown.shares.map { it.shareBasisPoints })
        assertEquals(listOf("Food delivery", "Restaurants", "General"), breakdown.shares[0].subcategories.map { it.name })
        assertEquals(emptyList(), breakdown.shares[1].subcategories, "a single unsplit line is not repeated")
    }

    @Test
    fun netRefundsAreReportedSeparately() {
        val breakdown = CategoryBreakdown.from(
            mapOf(CategoryKey(1, null) to 5_000L, CategoryKey(3, null) to -1_500L),
            listOf(food, shopping),
            emptyList(),
        )
        assertEquals(listOf("Food"), breakdown.shares.map { it.name })
        assertEquals(5_000L, breakdown.totalMinor)
        assertEquals(1_500L, breakdown.netRefundsMinor)
    }

    @Test
    fun emptyInputGivesEmptyBreakdown() {
        val breakdown = CategoryBreakdown.from(emptyMap(), emptyList(), emptyList())
        assertEquals(0L, breakdown.totalMinor)
        assertEquals(emptyList(), breakdown.shares)
    }
}
