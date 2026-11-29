package app.spendsense.core.domain.model

data class Account(
    val id: Long,
    val name: String,
    val type: AccountType,
    val institution: String? = null,
    /** Last four digits only. Full account or card numbers are never stored. */
    val lastFourDigits: String? = null,
    /**
     * Balance when the user started tracking, in minor units. Signed: an amount owed on a credit
     * card or loan is negative.
     */
    val openingBalanceMinor: Long = 0,
    val currencyCode: String = Money.DEFAULT_CURRENCY,
    val iconKey: String? = null,
    val colorArgb: Long? = null,
    val isArchived: Boolean = false,
) {
    init {
        require(name.isNotBlank()) { "Account needs a name" }
        require(lastFourDigits == null || lastFourDigits.matches(Regex("""\d{4}"""))) {
            "Only the last four digits may be stored"
        }
    }
}
