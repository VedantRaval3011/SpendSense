package app.spendsense.core.domain.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class MoneyTest {

    @Test
    fun parsesIndianDigitGrouping() {
        assertEquals(12_345_678L, Money.parseMajor("1,23,456.78")?.minorUnits)
    }

    @Test
    fun parsesCurrencyPrefixes() {
        assertEquals(50_000L, Money.parseMajor("Rs. 500")?.minorUnits)
        assertEquals(50_000L, Money.parseMajor("Rs.500")?.minorUnits)
        assertEquals(9_950L, Money.parseMajor("INR 99.5")?.minorUnits)
        assertEquals(120_000L, Money.parseMajor("₹1,200")?.minorUnits)
        assertEquals(120_000L, Money.parseMajor("₹ 1,200.00")?.minorUnits)
    }

    @Test
    fun rejectsMalformedAmounts() {
        assertNull(Money.parseMajor(""))
        assertNull(Money.parseMajor("abc"))
        assertNull(Money.parseMajor("12.345"))
        assertNull(Money.parseMajor("-50"))
        assertNull(Money.parseMajor("1.2.3"))
        assertNull(Money.parseMajor("99999999999999999999"))
    }

    @Test
    fun amountsAreNeverNegative() {
        assertFailsWith<IllegalArgumentException> { Money(-1) }
    }

    @Test
    fun rejectsInvalidCurrencyCodes() {
        assertFailsWith<IllegalArgumentException> { Money(100, "rupees") }
        assertFailsWith<IllegalArgumentException> { Money(100, "inr") }
    }

    @Test
    fun convertsToMajorUnits() {
        assertEquals("1234.50", Money(123_450).toMajor().toPlainString())
    }

    @Test
    fun refusesToCompareDifferentCurrencies() {
        assertFailsWith<IllegalArgumentException> { Money(1, "INR").compareTo(Money(1, "USD")) }
    }
}
