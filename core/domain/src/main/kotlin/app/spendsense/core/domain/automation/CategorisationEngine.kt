package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.MerchantRule
import app.spendsense.core.domain.model.MerchantRuleOrigin
import app.spendsense.core.domain.model.RuleMatchType
import app.spendsense.core.domain.model.Subcategory

data class CategoryDecision(
    val categoryId: Long,
    val subcategoryId: Long?,
    val source: CategorySource,
    val confidence: Confidence,
)

/** Lookup of the user's categories, including built-in keys, skipping archived ones. */
class CategoryIndex(categories: List<Category>, subcategories: List<Subcategory>) {
    private val active = categories.filterNot { it.isArchived }
    private val byId = active.associateBy { it.id }
    private val byKey = active.filter { it.systemKey != null }.associateBy { it.systemKey!! }
    private val subById = subcategories.filterNot { it.isArchived }.associateBy { it.id }
    private val subByKey = subcategories.filterNot { it.isArchived }.filter { it.systemKey != null }.associateBy { it.systemKey!! }

    fun category(id: Long): Category? = byId[id]
    fun categoryForKey(key: String): Category? = byKey[key]
    fun subcategoryFor(categoryId: Long, id: Long?): Subcategory? = id?.let(subById::get)?.takeIf { it.categoryId == categoryId }
    fun subcategoryForKey(categoryId: Long, key: String?): Subcategory? = key?.let(subByKey::get)?.takeIf { it.categoryId == categoryId }
}

/**
 * Picks a category for an automatically detected transaction, deterministically, in the order
 * the product spec requires:
 *
 * 1. explicit user rules, 2. merchant preferences the user set, 3. preferences learned from
 * repeated user choices, 4. built-in merchant mappings, 5. built-in keywords, 6. none (the
 * transaction goes to the review queue as uncategorised).
 *
 * Only categories of [kind] (expense or income) are ever chosen, and archived ones are skipped.
 */
class CategorisationEngine(
    private val rules: List<MerchantRule>,
    private val index: CategoryIndex,
) {

    fun categorise(merchantKey: String?, text: String?, kind: CategoryKind): CategoryDecision? {
        val key = merchantKey.orEmpty()
        val haystack = listOfNotNull(merchantKey, text?.let(MerchantNormalizer::key)).joinToString(" ")

        val enabled = rules.filter { it.isEnabled }
        fun ruleMatches(rule: MerchantRule): Boolean = when (rule.matchType) {
            RuleMatchType.MERCHANT_EQUALS -> key.isNotEmpty() && key == rule.pattern
            RuleMatchType.CONTAINS_KEYWORD -> MerchantNormalizer.containsPhrase(haystack, rule.pattern)
        }
        fun decisionFrom(rule: MerchantRule): CategoryDecision? {
            val category = index.category(rule.categoryId)?.takeIf { it.kind == kind } ?: return null
            return CategoryDecision(
                categoryId = category.id,
                subcategoryId = index.subcategoryFor(category.id, rule.subcategoryId)?.id,
                source = rule.origin.categorySource,
                confidence = confidenceFor(rule.origin),
            )
        }

        val tiers = listOf(
            MerchantRuleOrigin.USER_EXPLICIT,
            MerchantRuleOrigin.MERCHANT_PREFERENCE,
            MerchantRuleOrigin.LEARNED,
            MerchantRuleOrigin.DEFAULT_MERCHANT,
            MerchantRuleOrigin.DEFAULT_KEYWORD,
        )
        for (tier in tiers) {
            val candidates = enabled.filter { it.origin == tier && ruleMatches(it) }
                .filter { tier != MerchantRuleOrigin.LEARNED || it.confirmations >= LearningPolicy.LEARN_AFTER }
                // Most specific first: exact merchant before keyword, longer phrases before shorter,
                // then the most confirmed, then the newest.
                .sortedWith(
                    compareBy<MerchantRule> { it.matchType != RuleMatchType.MERCHANT_EQUALS }
                        .thenByDescending { it.pattern.length }
                        .thenByDescending { it.confirmations }
                        .thenByDescending { it.id },
                )
            candidates.firstNotNullOfOrNull(::decisionFrom)?.let { return it }

            // Built-in tables fill tiers 4 and 5 when no stored rule of that tier matched.
            if (tier == MerchantRuleOrigin.DEFAULT_MERCHANT) {
                DefaultMerchants.match(key)?.let { known -> builtIn(known.categoryKey, known.subcategoryKey, kind, CategorySource.DEFAULT_MERCHANT)?.let { return it } }
            }
            if (tier == MerchantRuleOrigin.DEFAULT_KEYWORD) {
                DefaultKeywords.all.firstOrNull { MerchantNormalizer.containsPhrase(haystack, it.phrase) && index.categoryForKey(it.categoryKey)?.kind == kind }
                    ?.let { mapping -> builtIn(mapping.categoryKey, mapping.subcategoryKey, kind, CategorySource.KEYWORD)?.let { return it } }
            }
        }
        return null
    }

    private fun builtIn(categoryKey: String, subcategoryKey: String?, kind: CategoryKind, source: CategorySource): CategoryDecision? {
        val category = index.categoryForKey(categoryKey)?.takeIf { it.kind == kind } ?: return null
        return CategoryDecision(
            categoryId = category.id,
            subcategoryId = index.subcategoryForKey(category.id, subcategoryKey)?.id,
            source = source,
            confidence = if (source == CategorySource.KEYWORD) KEYWORD_CONFIDENCE else DEFAULT_MERCHANT_CONFIDENCE,
        )
    }

    companion object {
        val DEFAULT_MERCHANT_CONFIDENCE = Confidence(80)
        val KEYWORD_CONFIDENCE = Confidence(60)

        /** Below this a category is only a suggestion and the transaction is sent to review. */
        val CERTAIN_ENOUGH = Confidence(75)

        fun confidenceFor(origin: MerchantRuleOrigin): Confidence = when (origin) {
            MerchantRuleOrigin.USER_EXPLICIT -> Confidence(100)
            MerchantRuleOrigin.MERCHANT_PREFERENCE -> Confidence(95)
            MerchantRuleOrigin.LEARNED -> Confidence(90)
            MerchantRuleOrigin.DEFAULT_MERCHANT -> DEFAULT_MERCHANT_CONFIDENCE
            MerchantRuleOrigin.DEFAULT_KEYWORD -> KEYWORD_CONFIDENCE
        }

        /** Automatic processing may replace a category only with a stronger one, and never the user's own choice. */
        fun mayReplace(current: CategorySource, proposed: CategorySource): Boolean =
            current != CategorySource.USER && proposed.priority > current.priority
    }
}

/** A change to store when the user picks a category for a merchant. */
sealed interface RuleChange {
    data class Create(val rule: MerchantRule) : RuleChange
    data class Update(val rule: MerchantRule) : RuleChange
}

/**
 * Learns from the user: each merchant has at most one LEARNED rule. Putting the merchant in the
 * same category again adds a confirmation; the rule starts deciding after [LEARN_AFTER]. Choosing
 * a different category moves the rule there and restarts the count, so the user's latest repeated
 * choice wins rather than an old habit.
 */
object LearningPolicy {
    const val LEARN_AFTER = 2

    fun onUserCategorised(merchantKey: String?, categoryId: Long, subcategoryId: Long?, existing: List<MerchantRule>): List<RuleChange> {
        if (merchantKey.isNullOrBlank()) return emptyList()
        val forMerchant = existing.filter { it.pattern == merchantKey && it.matchType == RuleMatchType.MERCHANT_EQUALS }
        // An explicit rule or preference for this merchant already decides; nothing to learn.
        if (forMerchant.any { it.isEnabled && it.origin in setOf(MerchantRuleOrigin.USER_EXPLICIT, MerchantRuleOrigin.MERCHANT_PREFERENCE) }) {
            return emptyList()
        }
        val learned = forMerchant.firstOrNull { it.origin == MerchantRuleOrigin.LEARNED }
        val change = when {
            learned == null -> RuleChange.Create(
                MerchantRule(
                    id = 0,
                    matchType = RuleMatchType.MERCHANT_EQUALS,
                    pattern = merchantKey,
                    categoryId = categoryId,
                    subcategoryId = subcategoryId,
                    origin = MerchantRuleOrigin.LEARNED,
                    confirmations = 1,
                ),
            )
            learned.categoryId == categoryId && learned.subcategoryId == subcategoryId ->
                RuleChange.Update(learned.copy(confirmations = learned.confirmations + 1, isEnabled = true))
            else -> RuleChange.Update(learned.copy(categoryId = categoryId, subcategoryId = subcategoryId, confirmations = 1, isEnabled = true))
        }
        return listOf(change)
    }
}
