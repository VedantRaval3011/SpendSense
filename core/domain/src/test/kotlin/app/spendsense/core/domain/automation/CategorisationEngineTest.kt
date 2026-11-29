package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.MerchantRule
import app.spendsense.core.domain.model.MerchantRuleOrigin
import app.spendsense.core.domain.model.RuleMatchType
import app.spendsense.core.domain.model.Subcategory
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CategorisationEngineTest {

    private val food = Category(1, "Food", CategoryKind.EXPENSE, "restaurant", 0, systemKey = "food")
    private val groceries = Category(2, "Groceries", CategoryKind.EXPENSE, "x", 0, systemKey = "groceries")
    private val transport = Category(3, "Transport", CategoryKind.EXPENSE, "x", 0, systemKey = "transport")
    private val salary = Category(4, "Salary", CategoryKind.INCOME, "x", 0, systemKey = "salary")
    private val treats = Category(5, "Treats", CategoryKind.EXPENSE, "x", 0) // user's own
    private val archived = Category(6, "Old", CategoryKind.EXPENSE, "x", 0, isArchived = true)
    private val delivery = Subcategory(10, 1, "Food delivery", systemKey = "food.delivery")
    private val fuel = Subcategory(11, 3, "Fuel", systemKey = "transport.fuel")
    private val index = CategoryIndex(listOf(food, groceries, transport, salary, treats, archived), listOf(delivery, fuel))

    private fun rule(origin: MerchantRuleOrigin, pattern: String, categoryId: Long, type: RuleMatchType = RuleMatchType.MERCHANT_EQUALS, confirmations: Int = 0, id: Long = 0) =
        MerchantRule(id, type, pattern, categoryId, origin = origin, confirmations = confirmations)

    private fun engine(vararg rules: MerchantRule) = CategorisationEngine(rules.toList(), index)

    @Test
    fun builtInMerchantMappingWithSubcategory() {
        val decision = engine().categorise("swiggy", null, CategoryKind.EXPENSE)!!
        assertEquals(1L, decision.categoryId)
        assertEquals(10L, decision.subcategoryId)
        assertEquals(CategorySource.DEFAULT_MERCHANT, decision.source)
    }

    @Test
    fun keywordIsTheLastAutomaticTier() {
        val decision = engine().categorise("highway fuel point", null, CategoryKind.EXPENSE)!!
        assertEquals(3L, decision.categoryId)
        assertEquals(11L, decision.subcategoryId)
        assertEquals(CategorySource.KEYWORD, decision.source)
        assertTrue(decision.confidence < CategorisationEngine.CERTAIN_ENOUGH, "keywords alone are not certain")
    }

    @Test
    fun unknownMerchantIsLeftUncategorised() {
        assertNull(engine().categorise("sharma general", null, CategoryKind.EXPENSE))
    }

    @Test
    fun priorityOrderFollowsTheSpec() {
        val all = arrayOf(
            rule(MerchantRuleOrigin.DEFAULT_MERCHANT, "swiggy", 2),
            rule(MerchantRuleOrigin.LEARNED, "swiggy", 3, confirmations = 2),
            rule(MerchantRuleOrigin.MERCHANT_PREFERENCE, "swiggy", 2),
            rule(MerchantRuleOrigin.USER_EXPLICIT, "swiggy", 5, type = RuleMatchType.CONTAINS_KEYWORD),
        )
        assertEquals(CategorySource.USER_RULE, engine(*all).categorise("swiggy", null, CategoryKind.EXPENSE)!!.source)
        assertEquals(CategorySource.MERCHANT_PREFERENCE, engine(*all.drop(0).take(3).toTypedArray()).categorise("swiggy", null, CategoryKind.EXPENSE)!!.source)
        assertEquals(3L, engine(all[0], all[1]).categorise("swiggy", null, CategoryKind.EXPENSE)!!.categoryId, "learned beats default")
        assertEquals(2L, engine(all[0]).categorise("swiggy", null, CategoryKind.EXPENSE)!!.categoryId, "stored default beats built-in table")
    }

    @Test
    fun learnedRulesNeedRepeatedConfirmation() {
        assertEquals(CategorySource.DEFAULT_MERCHANT, engine(rule(MerchantRuleOrigin.LEARNED, "swiggy", 5, confirmations = 1)).categorise("swiggy", null, CategoryKind.EXPENSE)!!.source)
        assertEquals(5L, engine(rule(MerchantRuleOrigin.LEARNED, "swiggy", 5, confirmations = 2)).categorise("swiggy", null, CategoryKind.EXPENSE)!!.categoryId)
    }

    @Test
    fun onlyCategoriesOfTheRightKindAndNotArchived() {
        assertEquals(4L, engine().categorise("acme corp", "SALARY NOV 2026", CategoryKind.INCOME)!!.categoryId)
        assertNull(engine().categorise("acme corp", "SALARY NOV 2026", CategoryKind.EXPENSE), "salary keyword can't pick an expense category")
        assertEquals(CategorySource.DEFAULT_MERCHANT, engine(rule(MerchantRuleOrigin.USER_EXPLICIT, "swiggy", 6)).categorise("swiggy", null, CategoryKind.EXPENSE)!!.source, "archived target is skipped")
    }

    @Test
    fun userChoicesAreNeverReplaced() {
        assertFalse(CategorisationEngine.mayReplace(CategorySource.USER, CategorySource.USER_RULE))
        assertTrue(CategorisationEngine.mayReplace(CategorySource.KEYWORD, CategorySource.LEARNED))
        assertFalse(CategorisationEngine.mayReplace(CategorySource.LEARNED, CategorySource.KEYWORD))
        assertTrue(CategorisationEngine.mayReplace(CategorySource.NONE, CategorySource.KEYWORD))
    }

    @Test
    fun learningCountsRepeatsAndLetsTheLatestHabitWin() {
        val first = LearningPolicy.onUserCategorised("swiggy", 5, null, emptyList())
        val created = (first.single() as RuleChange.Create).rule
        assertEquals(1, created.confirmations)

        val second = LearningPolicy.onUserCategorised("swiggy", 5, null, listOf(created.copy(id = 1)))
        assertEquals(2, (second.single() as RuleChange.Update).rule.confirmations)

        val switched = LearningPolicy.onUserCategorised("swiggy", 2, null, listOf(created.copy(id = 1, confirmations = 4))).single()
        val moved = (switched as RuleChange.Update).rule
        assertEquals(1L to 2L, moved.id to moved.categoryId, "the one learned rule moves to the new category")
        assertEquals(1, moved.confirmations, "and its count restarts")

        assertEquals(emptyList(), LearningPolicy.onUserCategorised("swiggy", 2, null, listOf(rule(MerchantRuleOrigin.MERCHANT_PREFERENCE, "swiggy", 5))))
        assertEquals(emptyList(), LearningPolicy.onUserCategorised(null, 2, null, emptyList()))
    }
}
