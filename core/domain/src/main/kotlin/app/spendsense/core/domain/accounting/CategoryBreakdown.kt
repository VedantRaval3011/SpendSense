package app.spendsense.core.domain.accounting

import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.Subcategory

/** One category's share of a total, with its subcategories. */
data class CategoryShare(
    /** Null for uncategorised money. */
    val categoryId: Long?,
    val name: String,
    val colorArgb: Long?,
    val iconKey: String?,
    val amountMinor: Long,
    /** Share of [CategoryBreakdown.totalMinor] in basis points (10000 = 100%). */
    val shareBasisPoints: Long,
    val subcategories: List<SubcategoryShare>,
)

data class SubcategoryShare(val subcategoryId: Long?, val name: String, val amountMinor: Long)

/**
 * Turns per-category amounts from the [Ledger] into a sorted breakdown for charts and lists.
 *
 * A category whose net is zero or negative (refunds larger than spending in the period) can't be
 * drawn as a share, so it is excluded from [shares] and counted in [netRefundsMinor] instead.
 */
data class CategoryBreakdown(
    val shares: List<CategoryShare>,
    val totalMinor: Long,
    val netRefundsMinor: Long,
) {
    companion object {
        const val UNCATEGORISED = "Uncategorised"
        const val GENERAL = "General"

        fun from(
            amounts: Map<CategoryKey, Long>,
            categories: List<Category>,
            subcategories: List<Subcategory>,
        ): CategoryBreakdown {
            val categoryById = categories.associateBy { it.id }
            val subcategoryById = subcategories.associateBy { it.id }

            val perCategory = amounts.entries.groupBy { it.key.categoryId }
            val nets = perCategory.mapValues { (_, entries) -> entries.sumOf { it.value } }
            val positive = nets.filterValues { it > 0 }
            val total = positive.values.sum()
            val negative = -nets.values.filter { it < 0 }.sum()

            val shares = positive.map { (categoryId, amount) ->
                val category = categoryId?.let(categoryById::get)
                val subs = perCategory.getValue(categoryId)
                    .groupBy { it.key.subcategoryId }
                    .map { (subId, entries) ->
                        SubcategoryShare(
                            subcategoryId = subId,
                            name = subId?.let(subcategoryById::get)?.name ?: GENERAL,
                            amountMinor = entries.sumOf { it.value },
                        )
                    }
                    .filter { it.amountMinor > 0 }
                    .sortedByDescending { it.amountMinor }
                CategoryShare(
                    categoryId = categoryId,
                    name = category?.name ?: UNCATEGORISED,
                    colorArgb = category?.colorArgb,
                    iconKey = category?.iconKey,
                    amountMinor = amount,
                    shareBasisPoints = if (total == 0L) 0 else amount * 10_000 / total,
                    // A single "General" line adds nothing; only show real subcategory splits.
                    subcategories = if (subs.size == 1 && subs.single().subcategoryId == null) emptyList() else subs,
                )
            }.sortedWith(compareByDescending<CategoryShare> { it.amountMinor }.thenBy { it.name })

            return CategoryBreakdown(shares, total, negative)
        }
    }
}
