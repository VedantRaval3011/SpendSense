package app.spendsense.core.domain.model

data class Merchant(
    val id: Long,
    /** Clean display name, e.g. "Swiggy". */
    val name: String,
    /** Normalised key used for matching, e.g. "swiggy". */
    val normalizedKey: String,
)

/** A categorisation rule. Rules are applied in [CategorySource] priority order. */
data class MerchantRule(
    val id: Long,
    val matchType: RuleMatchType,
    /** Normalised merchant key or keyword. */
    val pattern: String,
    val categoryId: Long,
    val subcategoryId: Long? = null,
    val origin: MerchantRuleOrigin,
    /** How many times the user confirmed this mapping (drives LEARNED rules). */
    val confirmations: Int = 0,
    val isEnabled: Boolean = true,
) {
    init {
        require(pattern.isNotBlank()) { "Rule needs a pattern" }
    }
}
