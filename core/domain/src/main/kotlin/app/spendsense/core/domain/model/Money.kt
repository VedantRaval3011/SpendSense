package app.spendsense.core.domain.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * An absolute amount of money in minor units (paise for INR).
 *
 * Amounts are never negative. Whether money left or entered an account is carried by
 * [Direction], and what kind of movement it was by [TransactionType]. Keeping the sign
 * out of the amount stops refunds, income and transfers from being netted by accident.
 */
data class Money(
    val minorUnits: Long,
    val currencyCode: String = DEFAULT_CURRENCY,
) : Comparable<Money> {

    init {
        require(minorUnits >= 0) { "Money is absolute; got $minorUnits. Use Direction for sign." }
        require(currencyCode.length == 3 && currencyCode.all { it in 'A'..'Z' }) {
            "Currency must be an ISO 4217 code, got '$currencyCode'"
        }
    }

    /** Amount in major units, e.g. 1234.50 for 123450 paise. */
    fun toMajor(): BigDecimal = BigDecimal.valueOf(minorUnits, MINOR_DIGITS)

    override fun compareTo(other: Money): Int {
        require(currencyCode == other.currencyCode) { "Cannot compare $currencyCode with ${other.currencyCode}" }
        return minorUnits.compareTo(other.minorUnits)
    }

    companion object {
        const val DEFAULT_CURRENCY = "INR"
        private const val MINOR_DIGITS = 2

        private val currencyNoise = Regex("""(?i)(rs\.?|inr|₹)""")

        /**
         * Parses a human or bank-formatted amount such as "1,23,456.78", "Rs. 500", "INR 99.5" or "₹1,200".
         * Returns null for anything that is not a single non-negative amount with at most two decimals.
         */
        fun parseMajor(text: String, currencyCode: String = DEFAULT_CURRENCY): Money? {
            val cleaned = text.replace(currencyNoise, "").replace(",", "").trim()
            if (cleaned.isEmpty() || !cleaned.matches(Regex("""\d+(\.\d{1,2})?"""))) return null
            val minor = BigDecimal(cleaned).setScale(MINOR_DIGITS, RoundingMode.UNNECESSARY)
                .movePointRight(MINOR_DIGITS)
            return runCatching { Money(minor.longValueExact(), currencyCode) }.getOrNull()
        }

        fun ofMinor(minorUnits: Long, currencyCode: String = DEFAULT_CURRENCY) = Money(minorUnits, currencyCode)
    }
}
