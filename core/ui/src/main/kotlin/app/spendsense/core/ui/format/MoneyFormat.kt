package app.spendsense.core.ui.format

import java.util.Locale
import kotlin.math.abs

/**
 * Formats amounts the way Indian users expect: lakh/crore digit grouping (₹1,23,45,678.90).
 * Implemented by hand so the output is identical on every device and in tests.
 */
object MoneyFormat {

    private const val MINUS = "−"

    /**
     * @param minorUnits signed amount in paise.
     * @param showPlus prefix positive amounts with "+", for credits in lists.
     * @param showPaise always show two decimals; when false, ".00" is dropped for whole amounts.
     */
    fun format(minorUnits: Long, currencyCode: String = "INR", showPlus: Boolean = false, showPaise: Boolean = true): String {
        val negative = minorUnits < 0
        val absolute = if (minorUnits == Long.MIN_VALUE) Long.MAX_VALUE else abs(minorUnits)
        val rupees = absolute / 100
        val paise = (absolute % 100).toInt()
        val grouped = if (currencyCode == "INR") groupIndian(rupees) else groupWestern(rupees)
        val decimals = if (showPaise || paise != 0) ".%02d".format(Locale.ROOT, paise) else ""
        val sign = when {
            negative -> MINUS
            showPlus && minorUnits > 0 -> "+"
            else -> ""
        }
        return "$sign${symbol(currencyCode)}$grouped$decimals"
    }

    /** Amount for an input field: no symbol, no grouping, e.g. "1234.50". Empty for zero. */
    fun forInput(minorUnits: Long): String {
        if (minorUnits == 0L) return ""
        val absolute = abs(minorUnits)
        val paise = absolute % 100
        return if (paise == 0L) "${absolute / 100}" else "${absolute / 100}.%02d".format(Locale.ROOT, paise)
    }

    fun symbol(currencyCode: String): String = when (currencyCode) {
        "INR" -> "₹"
        "USD" -> "$"
        "EUR" -> "€"
        "GBP" -> "£"
        else -> "$currencyCode "
    }

    internal fun groupIndian(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val restGrouped = rest.reversed().chunked(2).joinToString(",").reversed()
        return "$restGrouped,$lastThree"
    }

    internal fun groupWestern(value: Long): String =
        value.toString().reversed().chunked(3).joinToString(",").reversed()
}
